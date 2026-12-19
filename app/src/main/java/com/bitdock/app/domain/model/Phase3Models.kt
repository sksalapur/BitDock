package com.bitdock.app.domain.model

data class DapFileEntry(
    val uri: String,
    val playlistName: String,
    val fileName: String,
    val sizeBytes: Long,
    val extension: String
)

enum class CorruptIssueReason(val label: String) {
    ZERO_BYTES("0 bytes"),
    TINY_FILE("Suspiciously small (< 10 KB)"),
    INCOMPLETE_DOWNLOAD("Incomplete download"),
    INTERRUPTED_TEMP("Interrupted temp file"),
    UNREADABLE_HEADER("Unreadable header"),
    TRUNCATED_STREAM("Truncated stream")
}

data class CorruptFileIssue(
    val uri: String,
    val playlistName: String,
    val fileName: String,
    val sizeBytes: Long,
    val reason: CorruptIssueReason,
    val detail: String
)

data class CorruptScanResult(
    val timestampEpochMs: Long,
    val playlistsScanned: Int,
    val tracksScanned: Int,
    val issues: List<CorruptFileIssue>,
    val cancelled: Boolean = false,
    val errorMessage: String? = null
) {
    val isHealthy: Boolean
        get() = issues.isEmpty() && !cancelled && errorMessage == null

    val summaryMessage: String
        get() = when {
            errorMessage != null -> errorMessage
            cancelled -> "Scan cancelled after checking $tracksScanned track(s) across $playlistsScanned playlist(s)."
            issues.isEmpty() ->
                "Scan Complete: All $tracksScanned tracks across $playlistsScanned playlists on your DAP are healthy and playable."
            else ->
                "Found ${issues.size} corrupt or incomplete file(s) across $playlistsScanned playlist(s)."
        }
}

enum class RenameCollisionPolicy(val label: String, val description: String) {
    SKIP_COLLIDING(
        label = "Skip colliding files",
        description = "Leaves files untouched when the formatted target name already exists."
    ),
    AUTO_APPEND_NUMBER(
        label = "Auto-append (2)",
        description = "Adds a numeric suffix like (2) when two tracks format to the same filename."
    )
}

data class RenamePlanItem(
    val uri: String,
    val playlistName: String,
    val currentFileName: String,
    val targetFileName: String,
    val isCaseOnlyRename: Boolean,
    val hasCollision: Boolean,
    val collisionNote: String? = null,
    val willSkip: Boolean
)

data class BatchRenamePlan(
    val dapTreeUri: String,
    val totalFiles: Int,
    val items: List<RenamePlanItem>,
    val renameCount: Int,
    val skipCount: Int,
    val collisionCount: Int,
    val generatedAtEpochMs: Long
) {
    val hasPendingRenames: Boolean
        get() = renameCount > 0
}

data class BatchRenameProgress(
    val isActive: Boolean = false,
    val currentPlaylist: String? = null,
    val currentFile: String? = null,
    val completed: Int = 0,
    val total: Int = 0,
    val renamed: Int = 0,
    val failed: Int = 0
) {
    val fraction: Float
        get() = if (total <= 0) 0f else (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
}

data class BatchRenameResult(
    val timestampEpochMs: Long,
    val renamedCount: Int,
    val skippedCount: Int,
    val failedCount: Int,
    val cancelled: Boolean = false,
    val message: String,
    val events: List<SyncLogEvent> = emptyList()
)
