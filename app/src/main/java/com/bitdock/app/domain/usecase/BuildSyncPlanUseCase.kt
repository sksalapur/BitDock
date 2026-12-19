package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.audio.AudioProbeResult
import com.bitdock.app.domain.audio.TargetAudioFormat
import com.bitdock.app.domain.model.AppSettings
import com.bitdock.app.domain.model.DapTrackEntry
import com.bitdock.app.domain.model.PlannedTrackAction
import com.bitdock.app.domain.model.PlaylistSyncPlan
import com.bitdock.app.domain.model.SourceTrackEntry
import com.bitdock.app.domain.model.SyncPlan
import com.bitdock.app.domain.repository.MetadataReader
import com.bitdock.app.domain.repository.SafStorageRepository
import java.util.Locale

/**
 * Scans Phone Source playlist subfolders, probes pre-transcode audio quality, computes target
 * renamed filenames (with target transcoded extensions), detects duplicates across extensions
 * (or exact extension per setting), and builds a deterministic dry-run [SyncPlan].
 */
class BuildSyncPlanUseCase(
    private val safStorage: SafStorageRepository,
    private val metadataReader: MetadataReader,
    private val formatTrackNameUseCase: FormatTrackNameUseCase,
    private val audioEngine: AudioEngine,
    private val compareAudioQualityUseCase: CompareAudioQualityUseCase,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend fun execute(
        settings: AppSettings,
        mirrorDeletionsOverride: Boolean? = null
    ): SyncPlan {
        val sourceUri = requireNotNull(settings.sourceTreeUri) {
            "Select a Phone Source folder before syncing."
        }
        val dapUri = requireNotNull(settings.dapTreeUri) {
            "Select a DAP SD Card Root folder before syncing."
        }

        val mirrorDeletions = mirrorDeletionsOverride ?: settings.mirrorDeletionsEnabled
        val namingConfig = settings.namingConfig
        val audioConfig = settings.audioProcessingConfig

        val sourcePlaylists = safStorage.listPlaylistFolders(sourceUri)
            .sortedWith(String.CASE_INSENSITIVE_ORDER)

        val dapPlaylistsByKey = safStorage.listPlaylistFolders(dapUri)
            .associateBy { it.lowercase(Locale.ROOT) }

        val playlistPlans = mutableListOf<PlaylistSyncPlan>()

        for (playlistName in sourcePlaylists) {
            val sourceTracks = safStorage.listSourceTracks(sourceUri, playlistName)
                .sortedBy { it.originalFileName.lowercase(Locale.ROOT) }

            val existingPlaylistName = dapPlaylistsByKey[playlistName.lowercase(Locale.ROOT)]
            val existingTracks = if (existingPlaylistName != null) {
                safStorage.listDapTracks(dapUri, existingPlaylistName)
            } else {
                emptyList()
            }

            val existingByMatchKey = mutableMapOf<String, MutableList<DapTrackEntry>>()
            for (existing in existingTracks) {
                val key = matchKey(existing.fileName, settings.matchAcrossExtensions)
                existingByMatchKey.getOrPut(key) { mutableListOf() }.add(existing)
            }

            val usedTargetKeys = mutableSetOf<String>()
            val matchedExistingUris = mutableSetOf<String>()

            data class PreparedSource(
                val source: SourceTrackEntry,
                val targetName: String,
                val sourceProbe: AudioProbeResult,
                val targetFormat: TargetAudioFormat,
                val needsTranscode: Boolean,
                val estimatedBytes: Long
            )

            val preparedTargets = sourceTracks.map { source ->
                val metadata = metadataReader.readMetadata(
                    uri = source.uri,
                    playlistName = playlistName,
                    originalFileName = source.originalFileName,
                    extension = source.extension
                )
                // Always probe true pre-transcode source specs before deciding transcode or upgrades.
                val sourceProbe = audioEngine.probeAudio(
                    uri = source.uri,
                    fileSizeBytes = source.sizeBytes,
                    fileName = source.originalFileName
                )
                val targetFormat = audioEngine.resolveTargetFormat(sourceProbe, audioConfig)
                val needsTranscode = targetFormat != TargetAudioFormat.KEEP_ORIGINAL
                val outputExtension = audioEngine.resolveOutputExtension(
                    sourceExtension = source.extension,
                    probe = sourceProbe,
                    config = audioConfig
                )
                val formatted = formatTrackNameUseCase.format(
                    metadata = metadata.copy(extension = outputExtension),
                    config = namingConfig
                )
                val estimatedBytes = estimateOutputBytes(source, sourceProbe, targetFormat)

                PreparedSource(
                    source = source,
                    targetName = formatted,
                    sourceProbe = sourceProbe,
                    targetFormat = targetFormat,
                    needsTranscode = needsTranscode,
                    estimatedBytes = estimatedBytes
                )
            }.sortedBy { it.targetName.lowercase(Locale.ROOT) }

            val toCopy = mutableListOf<PlannedTrackAction.Copy>()
            val toUpgrade = mutableListOf<PlannedTrackAction.Upgrade>()
            val conflicts = mutableListOf<PlannedTrackAction.Conflict>()
            val toSkip = mutableListOf<PlannedTrackAction.Skip>()

            for (prepared in preparedTargets) {
                val uniqueTarget = deduplicateFileName(prepared.targetName, usedTargetKeys)
                usedTargetKeys.add(uniqueTarget.lowercase(Locale.ROOT))

                val lookupKey = matchKey(uniqueTarget, settings.matchAcrossExtensions)
                val matchingExisting = existingByMatchKey[lookupKey]?.firstOrNull()

                if (matchingExisting == null) {
                    toCopy.add(
                        PlannedTrackAction.Copy(
                            source = prepared.source,
                            targetFileName = uniqueTarget,
                            playlistName = playlistName,
                            sourceProbe = prepared.sourceProbe,
                            targetFormat = prepared.targetFormat,
                            needsTranscode = prepared.needsTranscode,
                            estimatedOutputBytes = prepared.estimatedBytes
                        )
                    )
                    continue
                }

                matchedExistingUris.add(matchingExisting.uri)
                val existingProbe = audioEngine.probeAudio(
                    uri = matchingExisting.uri,
                    fileSizeBytes = matchingExisting.sizeBytes,
                    fileName = matchingExisting.fileName
                )
                val comparison = compareAudioQualityUseCase.compare(
                    sourceProbe = prepared.sourceProbe,
                    existingProbe = existingProbe,
                    policy = settings.duplicatePolicy,
                    minBitrateImprovementKbps = settings.minBitrateImprovementKbps
                )

                when (comparison.decision) {
                    ConflictResolution.USE_SOURCE -> {
                        toUpgrade.add(
                            PlannedTrackAction.Upgrade(
                                source = prepared.source,
                                existing = matchingExisting,
                                targetFileName = uniqueTarget,
                                playlistName = playlistName,
                                sourceProbe = prepared.sourceProbe,
                                existingProbe = existingProbe,
                                targetFormat = prepared.targetFormat,
                                needsTranscode = prepared.needsTranscode,
                                reason = comparison.reason,
                                estimatedOutputBytes = prepared.estimatedBytes
                            )
                        )
                    }

                    ConflictResolution.KEEP_EXISTING -> {
                        toSkip.add(
                            PlannedTrackAction.Skip(
                                source = prepared.source,
                                existingFileName = matchingExisting.fileName,
                                playlistName = playlistName,
                                reason = comparison.reason
                            )
                        )
                    }

                    ConflictResolution.ASK_USER -> {
                        conflicts.add(
                            PlannedTrackAction.Conflict(
                                conflictKey = "$playlistName/${matchingExisting.fileName}",
                                source = prepared.source,
                                existing = matchingExisting,
                                targetFileName = uniqueTarget,
                                playlistName = playlistName,
                                sourceProbe = prepared.sourceProbe,
                                existingProbe = existingProbe,
                                targetFormat = prepared.targetFormat,
                                needsTranscode = prepared.needsTranscode,
                                recommendedReplace = comparison.sourceIsStrictlyBetter,
                                reason = comparison.reason,
                                estimatedOutputBytes = prepared.estimatedBytes
                            )
                        )
                    }
                }
            }

            val toDelete = if (mirrorDeletions) {
                existingTracks
                    .filter { it.uri !in matchedExistingUris }
                    .sortedBy { it.fileName.lowercase(Locale.ROOT) }
                    .map { existing ->
                        PlannedTrackAction.Delete(
                            existing = existing,
                            playlistName = playlistName
                        )
                    }
            } else {
                emptyList()
            }

            playlistPlans.add(
                PlaylistSyncPlan(
                    playlistName = playlistName,
                    toCopy = toCopy.sortedBy { it.targetFileName.lowercase(Locale.ROOT) },
                    toUpgrade = toUpgrade.sortedBy { it.targetFileName.lowercase(Locale.ROOT) },
                    conflicts = conflicts.sortedBy { it.targetFileName.lowercase(Locale.ROOT) },
                    toSkip = toSkip.sortedBy { it.existingFileName.lowercase(Locale.ROOT) },
                    toDelete = toDelete
                )
            )
        }

        val storageInfo = safStorage.getStorageInfo(dapUri)
        return SyncPlan(
            sourceTreeUri = sourceUri,
            dapTreeUri = dapUri,
            playlists = playlistPlans,
            totalNewTracks = playlistPlans.sumOf { it.toCopy.size },
            totalUpgrades = playlistPlans.sumOf { it.toUpgrade.size },
            totalConversions = playlistPlans.sumOf { it.conversionCount },
            totalConflicts = playlistPlans.sumOf { it.conflicts.size },
            totalSkippedTracks = playlistPlans.sumOf { it.toSkip.size },
            totalDeletedTracks = playlistPlans.sumOf { it.toDelete.size },
            requiredBytes = playlistPlans.sumOf { it.requiredBytes },
            availableBytes = storageInfo?.availableBytes,
            mirrorDeletionsEnabled = mirrorDeletions,
            generatedAtEpochMs = clock()
        )
    }

    private fun matchKey(fileName: String, acrossExtensions: Boolean): String {
        val lowered = fileName.trim().lowercase(Locale.ROOT)
        if (!acrossExtensions) return lowered
        val dotIndex = lowered.lastIndexOf('.')
        return if (dotIndex > 0) lowered.substring(0, dotIndex).trim() else lowered
    }

    private fun estimateOutputBytes(
        source: SourceTrackEntry,
        probe: AudioProbeResult,
        targetFormat: TargetAudioFormat
    ): Long {
        return when (targetFormat) {
            TargetAudioFormat.MP3_320_CBR -> {
                val durationMs = probe.durationMs
                if (durationMs != null && durationMs > 0L) {
                    // 320 kbps CBR = 40,000 bytes/sec + small overhead for ID3v2.3 & cover art.
                    (durationMs / 1000.0 * 40_000.0).toLong() + 65_536L
                } else {
                    source.sizeBytes.coerceAtLeast(0L)
                }
            }

            TargetAudioFormat.FLAC_16_44,
            TargetAudioFormat.KEEP_ORIGINAL -> source.sizeBytes.coerceAtLeast(0L)
        }
    }

    private fun deduplicateFileName(
        candidate: String,
        usedLowerKeys: Set<String>
    ): String {
        if (candidate.lowercase(Locale.ROOT) !in usedLowerKeys) {
            return candidate
        }
        val dotIndex = candidate.lastIndexOf('.')
        val stem = if (dotIndex > 0) candidate.substring(0, dotIndex) else candidate
        val ext = if (dotIndex > 0) candidate.substring(dotIndex) else ""

        var counter = 2
        while (true) {
            val numbered = "$stem ($counter)$ext"
            if (numbered.lowercase(Locale.ROOT) !in usedLowerKeys) {
                return numbered
            }
            counter++
        }
    }
}
