package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.audio.AudioProbeResult
import com.bitdock.app.domain.audio.AudioProcessingConfig
import com.bitdock.app.domain.audio.TargetAudioFormat
import com.bitdock.app.domain.audio.TranscodeRequest
import com.bitdock.app.domain.model.DapTrackEntry
import com.bitdock.app.domain.model.SourceRetentionPolicy
import com.bitdock.app.domain.model.SourceTrackEntry
import com.bitdock.app.domain.model.SyncLogEvent
import com.bitdock.app.domain.model.SyncLogEventType
import com.bitdock.app.domain.model.SyncPlan
import com.bitdock.app.domain.model.SyncProgress
import com.bitdock.app.domain.model.SyncRunLog
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.model.SyncSummary
import com.bitdock.app.domain.repository.SafStorageRepository
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Executes a [SyncPlan] deterministically with live Probing / Converting / Copying / Deleting
 * stages, isolated temp-cache transcoding, safe cross-extension upgrades, integrity verification,
 * source retention handling, and structured per-track [SyncRunLog] output.
 */
class SyncPlaylistsUseCase(
    private val safStorage: SafStorageRepository,
    private val audioEngine: AudioEngine,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private data class TransferItem(
        val playlistName: String,
        val source: SourceTrackEntry,
        val targetFileName: String,
        val sourceProbe: AudioProbeResult?,
        val targetFormat: TargetAudioFormat,
        val needsTranscode: Boolean,
        val replacingExisting: DapTrackEntry? = null,
        val existingProbe: AudioProbeResult? = null,
        val upgradeReason: String? = null
    )

    suspend fun execute(
        plan: SyncPlan,
        audioConfig: AudioProcessingConfig = AudioProcessingConfig(),
        sourceRetentionPolicy: SourceRetentionPolicy = SourceRetentionPolicy.KEEP_SOURCE,
        onProgress: (SyncProgress) -> Unit
    ): SyncRunLog {
        val startedAt = clock()
        var copiedCount = 0
        var upgradedCount = 0
        var convertedCount = 0
        var deletedCount = 0
        var failedCount = 0
        var bytesTransferred = 0L
        val events = mutableListOf<SyncLogEvent>()

        val totalOperations = plan.totalNewTracks + plan.totalUpgrades + plan.totalDeletedTracks
        var completedOperations = 0

        if (!plan.hasSufficientSpace) {
            val message = "Insufficient storage on DAP for planned sync."
            events.add(
                SyncLogEvent(
                    type = SyncLogEventType.ERROR,
                    playlistName = "Sync",
                    trackName = "Storage Check",
                    detail = message,
                    timestampEpochMs = clock()
                )
            )
            onProgress(
                SyncProgress(
                    status = SyncStatus.FAILED,
                    totalTracks = totalOperations,
                    totalBytesToCopy = plan.requiredBytes,
                    errorMessage = message
                )
            )
            return SyncRunLog(
                id = startedAt.toString(),
                summary = SyncSummary(
                    timestampEpochMs = clock(),
                    status = SyncStatus.FAILED,
                    copiedCount = 0,
                    skippedCount = plan.totalSkippedTracks,
                    deletedCount = 0,
                    failedCount = plan.totalNewTracks + plan.totalUpgrades,
                    bytesTransferred = 0L,
                    durationMs = (clock() - startedAt).coerceAtLeast(0L),
                    message = message
                ),
                events = events
            )
        }

        try {
            for (playlist in plan.playlists) {
                val transfers = buildList {
                    playlist.toCopy.forEach { action ->
                        add(
                            TransferItem(
                                playlistName = playlist.playlistName,
                                source = action.source,
                                targetFileName = action.targetFileName,
                                sourceProbe = action.sourceProbe,
                                targetFormat = action.targetFormat,
                                needsTranscode = action.needsTranscode
                            )
                        )
                    }
                    playlist.toUpgrade.forEach { action ->
                        add(
                            TransferItem(
                                playlistName = playlist.playlistName,
                                source = action.source,
                                targetFileName = action.targetFileName,
                                sourceProbe = action.sourceProbe,
                                targetFormat = action.targetFormat,
                                needsTranscode = action.needsTranscode,
                                replacingExisting = action.existing,
                                existingProbe = action.existingProbe,
                                upgradeReason = action.reason
                            )
                        )
                    }
                }.sortedBy { it.targetFileName.lowercase() }

                if (transfers.isEmpty()) continue

                currentCoroutineContext().ensureActive()
                if (!safStorage.isTreeAccessible(plan.dapTreeUri)) {
                    throw IOException("DAP storage was disconnected or is no longer accessible.")
                }

                val dapPlaylistUri = safStorage.ensurePlaylistFolder(
                    dapTreeUri = plan.dapTreeUri,
                    playlistName = playlist.playlistName
                )

                for (item in transfers) {
                    currentCoroutineContext().ensureActive()

                    onProgress(
                        SyncProgress(
                            status = SyncStatus.PROBING,
                            currentPlaylist = item.playlistName,
                            currentTrack = item.targetFileName,
                            stageDetail = "Probing ${item.source.originalFileName}",
                            completedTracks = completedOperations,
                            totalTracks = totalOperations,
                            bytesCopied = bytesTransferred,
                            totalBytesToCopy = plan.requiredBytes
                        )
                    )

                    val probe = item.sourceProbe ?: audioEngine.probeAudio(
                        uri = item.source.uri,
                        fileSizeBytes = item.source.sizeBytes,
                        fileName = item.source.originalFileName
                    )

                    val targetFormat = if (item.targetFormat != TargetAudioFormat.KEEP_ORIGINAL) {
                        item.targetFormat
                    } else {
                        audioEngine.resolveTargetFormat(probe, audioConfig)
                    }
                    val needsTranscode = item.needsTranscode ||
                        targetFormat != TargetAudioFormat.KEEP_ORIGINAL

                    var tempCachePath: String? = null
                    var keepCacheThisFile = false
                    var trackBytesThisCopy = 0L
                    val existingToReplace = item.replacingExisting
                    val isSameNameUpgrade = existingToReplace != null &&
                        existingToReplace.fileName.equals(item.targetFileName, ignoreCase = true)
                    // Stage same-name upgrades under a temporary name so SAF never auto-renames
                    // the new file to "Song (1).mp3" and the old copy stays intact if writing fails.
                    val writeFileName = if (isSameNameUpgrade) {
                        buildStagingFileName(item.targetFileName)
                    } else {
                        item.targetFileName
                    }

                    try {
                        val targetUri = if (needsTranscode) {
                            onProgress(
                                SyncProgress(
                                    status = SyncStatus.CONVERTING,
                                    currentPlaylist = item.playlistName,
                                    currentTrack = item.targetFileName,
                                    stageDetail = "${probe.formatSummary} → ${targetFormat.label}",
                                    completedTracks = completedOperations,
                                    totalTracks = totalOperations,
                                    bytesCopied = bytesTransferred,
                                    totalBytesToCopy = plan.requiredBytes
                                )
                            )

                            val cacheKey = buildCacheKey(item.source, targetFormat, audioConfig)
                            val result = audioEngine.transcodeToCache(
                                TranscodeRequest(
                                    sourceUri = item.source.uri,
                                    sourceFileName = item.source.originalFileName,
                                    targetFormat = targetFormat,
                                    config = audioConfig,
                                    cacheKey = cacheKey
                                )
                            )
                            if (!result.succeeded || result.outputPath.isBlank()) {
                                failedCount++
                                events.add(
                                    SyncLogEvent(
                                        type = SyncLogEventType.ERROR,
                                        playlistName = item.playlistName,
                                        trackName = item.targetFileName,
                                        detail = result.errorMessage ?: "Transcoding failed.",
                                        timestampEpochMs = clock()
                                    )
                                )
                                completedOperations++
                                continue
                            }

                            tempCachePath = result.outputPath
                            keepCacheThisFile = sourceRetentionPolicy == SourceRetentionPolicy.KEEP_CONVERTED_CACHE
                            convertedCount++
                            events.add(
                                SyncLogEvent(
                                    type = SyncLogEventType.CONVERTED,
                                    playlistName = item.playlistName,
                                    trackName = item.targetFileName,
                                    detail = "${probe.formatSummary} → ${targetFormat.label}" +
                                        if (result.reusedCache) " (reused cache)" else "",
                                    timestampEpochMs = clock()
                                )
                            )

                            onProgress(
                                SyncProgress(
                                    status = SyncStatus.COPYING,
                                    currentPlaylist = item.playlistName,
                                    currentTrack = item.targetFileName,
                                    stageDetail = "Copying converted file",
                                    completedTracks = completedOperations,
                                    totalTracks = totalOperations,
                                    bytesCopied = bytesTransferred,
                                    totalBytesToCopy = plan.requiredBytes
                                )
                            )

                            safStorage.copyLocalFile(
                                localFilePath = result.outputPath,
                                dapPlaylistFolderUri = dapPlaylistUri,
                                targetFileName = writeFileName,
                                onBytesCopied = { delta ->
                                    trackBytesThisCopy += delta
                                    onProgress(
                                        SyncProgress(
                                            status = SyncStatus.COPYING,
                                            currentPlaylist = item.playlistName,
                                            currentTrack = item.targetFileName,
                                            stageDetail = "Copying converted file",
                                            completedTracks = completedOperations,
                                            totalTracks = totalOperations,
                                            bytesCopied = bytesTransferred + trackBytesThisCopy,
                                            totalBytesToCopy = plan.requiredBytes
                                        )
                                    )
                                }
                            )
                        } else {
                            onProgress(
                                SyncProgress(
                                    status = SyncStatus.COPYING,
                                    currentPlaylist = item.playlistName,
                                    currentTrack = item.targetFileName,
                                    stageDetail = "Direct copy",
                                    completedTracks = completedOperations,
                                    totalTracks = totalOperations,
                                    bytesCopied = bytesTransferred,
                                    totalBytesToCopy = plan.requiredBytes
                                )
                            )

                            safStorage.copyTrack(
                                source = item.source,
                                dapPlaylistFolderUri = dapPlaylistUri,
                                targetFileName = writeFileName,
                                onBytesCopied = { delta ->
                                    trackBytesThisCopy += delta
                                    onProgress(
                                        SyncProgress(
                                            status = SyncStatus.COPYING,
                                            currentPlaylist = item.playlistName,
                                            currentTrack = item.targetFileName,
                                            stageDetail = "Direct copy",
                                            completedTracks = completedOperations,
                                            totalTracks = totalOperations,
                                            bytesCopied = bytesTransferred + trackBytesThisCopy,
                                            totalBytesToCopy = plan.requiredBytes
                                        )
                                    )
                                }
                            )
                        }

                        val integrity = audioEngine.validateIntegrity(
                            uri = targetUri,
                            expectedNonZeroSize = true
                        )
                        if (!integrity.isValid || trackBytesThisCopy <= 0L) {
                            safStorage.deleteTrack(targetUri)
                            failedCount++
                            events.add(
                                SyncLogEvent(
                                    type = SyncLogEventType.ERROR,
                                    playlistName = item.playlistName,
                                    trackName = item.targetFileName,
                                    detail = integrity.reason ?: "Post-write integrity check failed.",
                                    timestampEpochMs = clock()
                                )
                            )
                        } else {
                            bytesTransferred += trackBytesThisCopy
                            if (existingToReplace != null) {
                                // Only delete old file AFTER the verified replacement is safely written.
                                val oldDeleted = safStorage.deleteTrack(existingToReplace.uri)
                                if (isSameNameUpgrade && oldDeleted) {
                                    safStorage.renameTrack(targetUri, item.targetFileName)
                                }
                                upgradedCount++
                                val oldSpec = item.existingProbe?.formatSummary ?: existingToReplace.fileName
                                val newSpec = if (needsTranscode) {
                                    targetFormat.label
                                } else {
                                    probe.formatSummary
                                }
                                events.add(
                                    SyncLogEvent(
                                        type = SyncLogEventType.UPGRADED,
                                        playlistName = item.playlistName,
                                        trackName = item.targetFileName,
                                        detail = "Old: $oldSpec → New: $newSpec",
                                        timestampEpochMs = clock()
                                    )
                                )
                            } else {
                                copiedCount++
                                events.add(
                                    SyncLogEvent(
                                        type = SyncLogEventType.COPIED,
                                        playlistName = item.playlistName,
                                        trackName = item.targetFileName,
                                        detail = if (needsTranscode) targetFormat.label else probe.formatSummary,
                                        timestampEpochMs = clock()
                                    )
                                )
                            }

                            if (sourceRetentionPolicy == SourceRetentionPolicy.DELETE_SOURCE_AFTER_VERIFY) {
                                val removed = safStorage.deleteTrack(item.source.uri)
                                if (removed) {
                                    events.add(
                                        SyncLogEvent(
                                            type = SyncLogEventType.SOURCE_DELETED,
                                            playlistName = item.playlistName,
                                            trackName = item.source.originalFileName,
                                            detail = "Source deleted after verified DAP write.",
                                            timestampEpochMs = clock()
                                        )
                                    )
                                }
                            }
                        }
                    } catch (e: IOException) {
                        if (!safStorage.isTreeAccessible(plan.dapTreeUri)) {
                            throw IOException(
                                "DAP unplugged during transfer of ${item.targetFileName}.",
                                e
                            )
                        }
                        failedCount++
                        events.add(
                            SyncLogEvent(
                                type = SyncLogEventType.ERROR,
                                playlistName = item.playlistName,
                                trackName = item.targetFileName,
                                detail = e.message ?: "I/O error during transfer.",
                                timestampEpochMs = clock()
                            )
                        )
                    } finally {
                        if (!keepCacheThisFile && !tempCachePath.isNullOrBlank()) {
                            audioEngine.clearTempFile(tempCachePath)
                        }
                    }

                    completedOperations++
                }
            }

            if (plan.mirrorDeletionsEnabled) {
                for (playlist in plan.playlists) {
                    for (deleteAction in playlist.toDelete) {
                        currentCoroutineContext().ensureActive()
                        if (!safStorage.isTreeAccessible(plan.dapTreeUri)) {
                            throw IOException("DAP unplugged during mirrored deletions.")
                        }

                        onProgress(
                            SyncProgress(
                                status = SyncStatus.DELETING,
                                currentPlaylist = playlist.playlistName,
                                currentTrack = deleteAction.existing.fileName,
                                stageDetail = "Removing orphaned DAP track",
                                completedTracks = completedOperations,
                                totalTracks = totalOperations,
                                bytesCopied = bytesTransferred,
                                totalBytesToCopy = plan.requiredBytes
                            )
                        )

                        if (safStorage.deleteTrack(deleteAction.existing.uri)) {
                            deletedCount++
                            events.add(
                                SyncLogEvent(
                                    type = SyncLogEventType.DELETED,
                                    playlistName = playlist.playlistName,
                                    trackName = deleteAction.existing.fileName,
                                    detail = "Removed via Mirror Deletions.",
                                    timestampEpochMs = clock()
                                )
                            )
                        } else {
                            failedCount++
                            events.add(
                                SyncLogEvent(
                                    type = SyncLogEventType.ERROR,
                                    playlistName = playlist.playlistName,
                                    trackName = deleteAction.existing.fileName,
                                    detail = "Failed to delete orphaned DAP file.",
                                    timestampEpochMs = clock()
                                )
                            )
                        }
                        completedOperations++
                    }
                }
            }

            val totalSucceeded = copiedCount + upgradedCount + deletedCount
            val finalStatus = if (failedCount > 0 && totalSucceeded == 0 && totalOperations > 0) {
                SyncStatus.FAILED
            } else {
                SyncStatus.COMPLETED
            }
            val message = when {
                totalOperations == 0 -> "DAP is already up to date."
                failedCount > 0 -> "Completed with $failedCount error(s)."
                upgradedCount > 0 -> "Synced $copiedCount new, upgraded $upgradedCount, converted $convertedCount."
                convertedCount > 0 -> "Synced $copiedCount track(s) ($convertedCount converted)."
                else -> "Synced $copiedCount track(s) successfully."
            }

            onProgress(
                SyncProgress(
                    status = finalStatus,
                    completedTracks = totalOperations,
                    totalTracks = totalOperations,
                    bytesCopied = bytesTransferred,
                    totalBytesToCopy = plan.requiredBytes,
                    errorMessage = if (finalStatus == SyncStatus.FAILED) message else null
                )
            )

            return SyncRunLog(
                id = startedAt.toString(),
                summary = SyncSummary(
                    timestampEpochMs = clock(),
                    status = finalStatus,
                    copiedCount = copiedCount,
                    skippedCount = plan.totalSkippedTracks,
                    deletedCount = deletedCount,
                    failedCount = failedCount,
                    bytesTransferred = bytesTransferred,
                    durationMs = (clock() - startedAt).coerceAtLeast(0L),
                    message = message,
                    upgradedCount = upgradedCount,
                    convertedCount = convertedCount
                ),
                events = events
            )
        } catch (cancel: CancellationException) {
            onProgress(
                SyncProgress(
                    status = SyncStatus.CANCELLED,
                    completedTracks = completedOperations,
                    totalTracks = totalOperations,
                    bytesCopied = bytesTransferred,
                    totalBytesToCopy = plan.requiredBytes,
                    errorMessage = "Sync cancelled."
                )
            )
            return SyncRunLog(
                id = startedAt.toString(),
                summary = SyncSummary(
                    timestampEpochMs = clock(),
                    status = SyncStatus.CANCELLED,
                    copiedCount = copiedCount,
                    skippedCount = plan.totalSkippedTracks,
                    deletedCount = deletedCount,
                    failedCount = failedCount,
                    bytesTransferred = bytesTransferred,
                    durationMs = (clock() - startedAt).coerceAtLeast(0L),
                    message = "Sync cancelled by user.",
                    upgradedCount = upgradedCount,
                    convertedCount = convertedCount
                ),
                events = events
            )
        } catch (e: Exception) {
            val message = e.message ?: "Unexpected error during sync."
            events.add(
                SyncLogEvent(
                    type = SyncLogEventType.ERROR,
                    playlistName = "Sync",
                    trackName = "Pipeline",
                    detail = message,
                    timestampEpochMs = clock()
                )
            )
            onProgress(
                SyncProgress(
                    status = SyncStatus.FAILED,
                    completedTracks = completedOperations,
                    totalTracks = totalOperations,
                    bytesCopied = bytesTransferred,
                    totalBytesToCopy = plan.requiredBytes,
                    errorMessage = message
                )
            )
            return SyncRunLog(
                id = startedAt.toString(),
                summary = SyncSummary(
                    timestampEpochMs = clock(),
                    status = SyncStatus.FAILED,
                    copiedCount = copiedCount,
                    skippedCount = plan.totalSkippedTracks,
                    deletedCount = deletedCount,
                    failedCount = failedCount + 1,
                    bytesTransferred = bytesTransferred,
                    durationMs = (clock() - startedAt).coerceAtLeast(0L),
                    message = message,
                    upgradedCount = upgradedCount,
                    convertedCount = convertedCount
                ),
                events = events
            )
        }
    }

    private fun buildStagingFileName(targetFileName: String): String {
        val dot = targetFileName.lastIndexOf('.')
        val stem = if (dot > 0) targetFileName.substring(0, dot) else targetFileName
        val ext = if (dot > 0) targetFileName.substring(dot) else ""
        return "${stem}.bitdock_tmp${ext}"
    }

    private fun buildCacheKey(
        source: SourceTrackEntry,
        targetFormat: TargetAudioFormat,
        config: AudioProcessingConfig
    ): String {
        return "${source.uri}|${source.sizeBytes}|${targetFormat.name}|" +
            "id3=${config.writeId3v23Tags}|art300=${config.resizeAlbumArt300}|" +
            "strip=${config.stripAlbumArt}|ds=${config.downsampleHiResFlac}"
    }
}
