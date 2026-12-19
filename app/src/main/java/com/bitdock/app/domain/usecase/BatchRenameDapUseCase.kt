package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.model.BatchRenamePlan
import com.bitdock.app.domain.model.BatchRenameProgress
import com.bitdock.app.domain.model.BatchRenameResult
import com.bitdock.app.domain.model.NamingConfig
import com.bitdock.app.domain.model.RenameCollisionPolicy
import com.bitdock.app.domain.model.RenamePlanItem
import com.bitdock.app.domain.model.SyncLogEvent
import com.bitdock.app.domain.model.SyncLogEventType
import com.bitdock.app.domain.repository.MetadataReader
import com.bitdock.app.domain.repository.SafStorageRepository
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Two-step safe batch renamer for existing tracks on the DAP SD card.
 * Reuses [FormatTrackNameUseCase], detects FAT32 case-insensitive collisions, and performs
 * a two-step temporary rename for case-only changes so FAT32 never ignores or rejects them.
 */
class BatchRenameDapUseCase(
    private val safStorage: SafStorageRepository,
    private val metadataReader: MetadataReader,
    private val formatTrackNameUseCase: FormatTrackNameUseCase,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend fun buildPlan(
        dapTreeUri: String,
        namingConfig: NamingConfig,
        collisionPolicy: RenameCollisionPolicy = RenameCollisionPolicy.SKIP_COLLIDING
    ): BatchRenamePlan {
        if (!safStorage.isTreeAccessible(dapTreeUri)) {
            throw IOException("DAP storage is not accessible. Connect via USB OTG and select DAP Root.")
        }

        val playlists = safStorage.listPlaylistFolders(dapTreeUri)
            .sortedWith(String.CASE_INSENSITIVE_ORDER)
        val planItems = mutableListOf<RenamePlanItem>()

        for (playlistName in playlists) {
            currentCoroutineContext().ensureActive()
            val tracks = safStorage.listDapTracks(dapTreeUri, playlistName)
                .sortedBy { it.fileName.lowercase(Locale.ROOT) }

            data class Candidate(
                val uri: String,
                val currentName: String,
                val desiredName: String,
                val exactMatch: Boolean,
                val caseOnly: Boolean
            )

            val candidates = tracks.map { track ->
                currentCoroutineContext().ensureActive()
                val ext = track.fileName.substringAfterLast('.', missingDelimiterValue = "")
                val metadata = metadataReader.readMetadata(
                    uri = track.uri,
                    playlistName = playlistName,
                    originalFileName = track.fileName,
                    extension = ext
                )
                val formatted = formatTrackNameUseCase.format(metadata, namingConfig)
                val exactMatch = track.fileName == formatted
                val caseOnly = !exactMatch && track.fileName.equals(formatted, ignoreCase = true)
                Candidate(
                    uri = track.uri,
                    currentName = track.fileName,
                    desiredName = formatted,
                    exactMatch = exactMatch,
                    caseOnly = caseOnly
                )
            }

            // Keys held by files that are NOT moving away from their current slot.
            val reservedKeys = candidates
                .filter { it.exactMatch }
                .map { it.currentName.lowercase(Locale.ROOT) }
                .toMutableSet()

            // Also track all existing keys currently occupied by non-exact files so we don't collide
            // with another file's current name during sequential rename.
            val existingByLowerKey = candidates.associateBy { it.currentName.lowercase(Locale.ROOT) }

            for (candidate in candidates) {
                if (candidate.exactMatch) {
                    planItems.add(
                        RenamePlanItem(
                            uri = candidate.uri,
                            playlistName = playlistName,
                            currentFileName = candidate.currentName,
                            targetFileName = candidate.desiredName,
                            isCaseOnlyRename = false,
                            hasCollision = false,
                            willSkip = true
                        )
                    )
                    continue
                }

                val desiredKey = candidate.desiredName.lowercase(Locale.ROOT)
                val occupiedByOtherExisting = !candidate.caseOnly &&
                    existingByLowerKey[desiredKey]?.let { it.uri != candidate.uri } == true
                val collides = desiredKey in reservedKeys || occupiedByOtherExisting

                if (!collides) {
                    reservedKeys.add(desiredKey)
                    planItems.add(
                        RenamePlanItem(
                            uri = candidate.uri,
                            playlistName = playlistName,
                            currentFileName = candidate.currentName,
                            targetFileName = candidate.desiredName,
                            isCaseOnlyRename = candidate.caseOnly,
                            hasCollision = false,
                            willSkip = false
                        )
                    )
                } else {
                    when (collisionPolicy) {
                        RenameCollisionPolicy.SKIP_COLLIDING -> {
                            planItems.add(
                                RenamePlanItem(
                                    uri = candidate.uri,
                                    playlistName = playlistName,
                                    currentFileName = candidate.currentName,
                                    targetFileName = candidate.desiredName,
                                    isCaseOnlyRename = false,
                                    hasCollision = true,
                                    collisionNote = "Target name already exists in playlist.",
                                    willSkip = true
                                )
                            )
                        }

                        RenameCollisionPolicy.AUTO_APPEND_NUMBER -> {
                            val uniqueName = deduplicateName(
                                candidate = candidate.desiredName,
                                blockedKeys = reservedKeys + existingByLowerKey.keys
                            )
                            reservedKeys.add(uniqueName.lowercase(Locale.ROOT))
                            planItems.add(
                                RenamePlanItem(
                                    uri = candidate.uri,
                                    playlistName = playlistName,
                                    currentFileName = candidate.currentName,
                                    targetFileName = uniqueName,
                                    isCaseOnlyRename = false,
                                    hasCollision = true,
                                    collisionNote = "Auto-renamed to avoid collision.",
                                    willSkip = false
                                )
                            )
                        }
                    }
                }
            }
        }

        return BatchRenamePlan(
            dapTreeUri = dapTreeUri,
            totalFiles = planItems.size,
            items = planItems,
            renameCount = planItems.count { !it.willSkip },
            skipCount = planItems.count { it.willSkip },
            collisionCount = planItems.count { it.hasCollision },
            generatedAtEpochMs = clock()
        )
    }

    suspend fun applyPlan(
        plan: BatchRenamePlan,
        onProgress: (BatchRenameProgress) -> Unit = {}
    ): BatchRenameResult {
        val actionable = plan.items.filter { !it.willSkip }
        val events = mutableListOf<SyncLogEvent>()
        var renamedCount = 0
        var failedCount = 0

        try {
            if (!safStorage.isTreeAccessible(plan.dapTreeUri)) {
                throw IOException("DAP was disconnected before renaming started.")
            }

            for ((index, item) in actionable.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (!safStorage.isTreeAccessible(plan.dapTreeUri)) {
                    throw IOException("DAP was disconnected during batch rename.")
                }

                onProgress(
                    BatchRenameProgress(
                        isActive = true,
                        currentPlaylist = item.playlistName,
                        currentFile = item.targetFileName,
                        completed = index,
                        total = actionable.size,
                        renamed = renamedCount,
                        failed = failedCount
                    )
                )

                val succeeded = if (item.isCaseOnlyRename) {
                    // Two-step rename for FAT32 case-only changes (e.g. "song.mp3" -> "Song.mp3").
                    val tempName = buildTempCaseRenameName(item.currentFileName)
                    val tempUri = safStorage.renameTrack(item.uri, tempName)
                    if (tempUri == null) {
                        false
                    } else {
                        val finalUri = safStorage.renameTrack(tempUri, item.targetFileName)
                        if (finalUri == null) {
                            // Roll back to original name if the second step fails.
                            safStorage.renameTrack(tempUri, item.currentFileName)
                            false
                        } else {
                            true
                        }
                    }
                } else {
                    safStorage.renameTrack(item.uri, item.targetFileName) != null
                }

                if (succeeded) {
                    renamedCount++
                    val modeNote = if (item.isCaseOnlyRename) " (FAT32 2-step case rename)" else ""
                    events.add(
                        SyncLogEvent(
                            type = SyncLogEventType.RENAMED,
                            playlistName = item.playlistName,
                            trackName = item.targetFileName,
                            detail = "${item.currentFileName} → ${item.targetFileName}$modeNote",
                            timestampEpochMs = clock()
                        )
                    )
                } else {
                    failedCount++
                    events.add(
                        SyncLogEvent(
                            type = SyncLogEventType.ERROR,
                            playlistName = item.playlistName,
                            trackName = item.currentFileName,
                            detail = "Failed to rename to ${item.targetFileName}.",
                            timestampEpochMs = clock()
                        )
                    )
                }
            }

            onProgress(
                BatchRenameProgress(
                    isActive = false,
                    completed = actionable.size,
                    total = actionable.size,
                    renamed = renamedCount,
                    failed = failedCount
                )
            )

            val message = when {
                actionable.isEmpty() -> "All DAP tracks already match your naming pattern."
                failedCount > 0 -> "Renamed $renamedCount track(s) with $failedCount error(s)."
                else -> "Renamed $renamedCount track(s) successfully."
            }

            return BatchRenameResult(
                timestampEpochMs = clock(),
                renamedCount = renamedCount,
                skippedCount = plan.skipCount,
                failedCount = failedCount,
                message = message,
                events = events
            )
        } catch (_: CancellationException) {
            onProgress(BatchRenameProgress(isActive = false, renamed = renamedCount, failed = failedCount))
            return BatchRenameResult(
                timestampEpochMs = clock(),
                renamedCount = renamedCount,
                skippedCount = plan.skipCount,
                failedCount = failedCount,
                cancelled = true,
                message = "Batch rename cancelled after $renamedCount track(s).",
                events = events
            )
        } catch (e: Exception) {
            val message = e.message ?: "Batch rename failed unexpectedly."
            events.add(
                SyncLogEvent(
                    type = SyncLogEventType.ERROR,
                    playlistName = "Batch Renamer",
                    trackName = "DAP Library",
                    detail = message,
                    timestampEpochMs = clock()
                )
            )
            onProgress(BatchRenameProgress(isActive = false, renamed = renamedCount, failed = failedCount + 1))
            return BatchRenameResult(
                timestampEpochMs = clock(),
                renamedCount = renamedCount,
                skippedCount = plan.skipCount,
                failedCount = failedCount + 1,
                message = message,
                events = events
            )
        }
    }

    internal fun buildTempCaseRenameName(originalName: String): String {
        val dot = originalName.lastIndexOf('.')
        val stem = if (dot > 0) originalName.substring(0, dot) else originalName
        val ext = if (dot > 0) originalName.substring(dot) else ""
        return "${stem}.bitdock_tmp${ext}"
    }

    private fun deduplicateName(
        candidate: String,
        blockedKeys: Set<String>
    ): String {
        val dot = candidate.lastIndexOf('.')
        val stem = if (dot > 0) candidate.substring(0, dot) else candidate
        val ext = if (dot > 0) candidate.substring(dot) else ""
        var counter = 2
        while (true) {
            val next = "$stem ($counter)$ext"
            if (next.lowercase(Locale.ROOT) !in blockedKeys) return next
            counter++
        }
    }
}
