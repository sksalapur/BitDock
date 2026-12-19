package com.bitdock.app.domain.model

import com.bitdock.app.domain.audio.AudioProbeResult
import com.bitdock.app.domain.audio.TargetAudioFormat

data class SourceTrackEntry(
    val uri: String,
    val playlistName: String,
    val originalFileName: String,
    val sizeBytes: Long,
    val extension: String,
    val mimeType: String?
)

data class DapTrackEntry(
    val uri: String,
    val playlistName: String,
    val fileName: String,
    val sizeBytes: Long
)

sealed interface PlannedTrackAction {
    val playlistName: String

    data class Copy(
        val source: SourceTrackEntry,
        val targetFileName: String,
        override val playlistName: String,
        val sourceProbe: AudioProbeResult? = null,
        val targetFormat: TargetAudioFormat = TargetAudioFormat.KEEP_ORIGINAL,
        val needsTranscode: Boolean = false,
        val estimatedOutputBytes: Long = source.sizeBytes
    ) : PlannedTrackAction

    data class Upgrade(
        val source: SourceTrackEntry,
        val existing: DapTrackEntry,
        val targetFileName: String,
        override val playlistName: String,
        val sourceProbe: AudioProbeResult,
        val existingProbe: AudioProbeResult,
        val targetFormat: TargetAudioFormat = TargetAudioFormat.KEEP_ORIGINAL,
        val needsTranscode: Boolean = false,
        val reason: String,
        val estimatedOutputBytes: Long = source.sizeBytes
    ) : PlannedTrackAction

    data class Conflict(
        val conflictKey: String,
        val source: SourceTrackEntry,
        val existing: DapTrackEntry,
        val targetFileName: String,
        override val playlistName: String,
        val sourceProbe: AudioProbeResult,
        val existingProbe: AudioProbeResult,
        val targetFormat: TargetAudioFormat = TargetAudioFormat.KEEP_ORIGINAL,
        val needsTranscode: Boolean = false,
        val recommendedReplace: Boolean,
        val reason: String,
        val estimatedOutputBytes: Long = source.sizeBytes
    ) : PlannedTrackAction

    data class Skip(
        val source: SourceTrackEntry,
        val existingFileName: String,
        override val playlistName: String,
        val reason: String = "Already present on DAP."
    ) : PlannedTrackAction

    data class Delete(
        val existing: DapTrackEntry,
        override val playlistName: String
    ) : PlannedTrackAction
}

data class PlaylistSyncPlan(
    val playlistName: String,
    val toCopy: List<PlannedTrackAction.Copy>,
    val toUpgrade: List<PlannedTrackAction.Upgrade> = emptyList(),
    val conflicts: List<PlannedTrackAction.Conflict> = emptyList(),
    val toSkip: List<PlannedTrackAction.Skip>,
    val toDelete: List<PlannedTrackAction.Delete>
) {
    val requiredBytes: Long
        get() = toCopy.sumOf { it.estimatedOutputBytes.coerceAtLeast(0L) } +
            toUpgrade.sumOf { it.estimatedOutputBytes.coerceAtLeast(0L) }

    val conversionCount: Int
        get() = toCopy.count { it.needsTranscode } + toUpgrade.count { it.needsTranscode }
}

data class SyncPlan(
    val sourceTreeUri: String,
    val dapTreeUri: String,
    val playlists: List<PlaylistSyncPlan>,
    val totalNewTracks: Int,
    val totalUpgrades: Int = 0,
    val totalConversions: Int = 0,
    val totalConflicts: Int = 0,
    val totalSkippedTracks: Int,
    val totalDeletedTracks: Int,
    val requiredBytes: Long,
    val availableBytes: Long?,
    val mirrorDeletionsEnabled: Boolean,
    val generatedAtEpochMs: Long
) {
    val hasSufficientSpace: Boolean
        get() = availableBytes == null || requiredBytes <= availableBytes

    val hasUnresolvedConflicts: Boolean
        get() = totalConflicts > 0

    val isEmptyWork: Boolean
        get() = totalNewTracks == 0 && totalUpgrades == 0 && totalDeletedTracks == 0 && totalConflicts == 0

    fun withConflictDecisions(replaceDecisions: Map<String, Boolean>): SyncPlan {
        val updatedPlaylists = playlists.map { playlist ->
            val newUpgrades = playlist.toUpgrade.toMutableList()
            val newSkips = playlist.toSkip.toMutableList()
            val remainingConflicts = mutableListOf<PlannedTrackAction.Conflict>()

            for (conflict in playlist.conflicts) {
                val decision = replaceDecisions[conflict.conflictKey]
                if (decision == null) {
                    remainingConflicts.add(conflict)
                } else if (decision) {
                    newUpgrades.add(
                        PlannedTrackAction.Upgrade(
                            source = conflict.source,
                            existing = conflict.existing,
                            targetFileName = conflict.targetFileName,
                            playlistName = conflict.playlistName,
                            sourceProbe = conflict.sourceProbe,
                            existingProbe = conflict.existingProbe,
                            targetFormat = conflict.targetFormat,
                            needsTranscode = conflict.needsTranscode,
                            reason = "User approved replacement (${conflict.reason})",
                            estimatedOutputBytes = conflict.estimatedOutputBytes
                        )
                    )
                } else {
                    newSkips.add(
                        PlannedTrackAction.Skip(
                            source = conflict.source,
                            existingFileName = conflict.existing.fileName,
                            playlistName = conflict.playlistName,
                            reason = "User kept existing DAP track."
                        )
                    )
                }
            }

            playlist.copy(
                toUpgrade = newUpgrades.sortedBy { it.targetFileName.lowercase() },
                conflicts = remainingConflicts,
                toSkip = newSkips.sortedBy { it.existingFileName.lowercase() }
            )
        }

        return copy(
            playlists = updatedPlaylists,
            totalUpgrades = updatedPlaylists.sumOf { it.toUpgrade.size },
            totalConversions = updatedPlaylists.sumOf { it.conversionCount },
            totalConflicts = updatedPlaylists.sumOf { it.conflicts.size },
            totalSkippedTracks = updatedPlaylists.sumOf { it.toSkip.size },
            requiredBytes = updatedPlaylists.sumOf { it.requiredBytes }
        )
    }
}

enum class SyncStatus {
    IDLE,
    SCANNING,
    SCANNING_HEALTH,
    PROBING,
    CONVERTING,
    COPYING,
    DELETING,
    COMPLETED,
    CANCELLED,
    FAILED
}

data class SyncProgress(
    val status: SyncStatus = SyncStatus.IDLE,
    val currentPlaylist: String? = null,
    val currentTrack: String? = null,
    val stageDetail: String? = null,
    val completedTracks: Int = 0,
    val totalTracks: Int = 0,
    val bytesCopied: Long = 0L,
    val totalBytesToCopy: Long = 0L,
    val errorMessage: String? = null
) {
    val isActive: Boolean
        get() = status == SyncStatus.SCANNING ||
            status == SyncStatus.SCANNING_HEALTH ||
            status == SyncStatus.PROBING ||
            status == SyncStatus.CONVERTING ||
            status == SyncStatus.COPYING ||
            status == SyncStatus.DELETING

    val trackFraction: Float
        get() = if (totalTracks <= 0) 0f else (completedTracks.toFloat() / totalTracks.toFloat())
            .coerceIn(0f, 1f)
}

data class SyncSummary(
    val timestampEpochMs: Long,
    val status: SyncStatus,
    val copiedCount: Int,
    val skippedCount: Int,
    val deletedCount: Int,
    val failedCount: Int,
    val bytesTransferred: Long,
    val durationMs: Long,
    val message: String? = null,
    val upgradedCount: Int = 0,
    val convertedCount: Int = 0
)

enum class SyncLogEventType {
    COPIED,
    UPGRADED,
    CONVERTED,
    SKIPPED,
    DELETED,
    SOURCE_DELETED,
    RENAMED,
    HEALTH_SCAN,
    CORRUPT_DELETED,
    ERROR
}

data class SyncLogEvent(
    val type: SyncLogEventType,
    val playlistName: String,
    val trackName: String,
    val detail: String,
    val timestampEpochMs: Long
)

data class SyncRunLog(
    val id: String,
    val summary: SyncSummary,
    val events: List<SyncLogEvent> = emptyList()
)
