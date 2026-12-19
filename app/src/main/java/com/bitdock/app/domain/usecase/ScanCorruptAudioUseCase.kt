package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.model.CorruptFileIssue
import com.bitdock.app.domain.model.CorruptIssueReason
import com.bitdock.app.domain.model.CorruptScanResult
import com.bitdock.app.domain.model.SyncProgress
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.repository.SafStorageRepository
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Recursively scans playlist folders on the connected DAP for:
 * - 0-byte or suspiciously tiny (< 10 KB) audio files
 * - Incomplete download / interrupted BitDock staging remnants
 * - Unreadable headers or truncated audio streams via [AudioEngine.validateIntegrity] deep slice check
 */
class ScanCorruptAudioUseCase(
    private val safStorage: SafStorageRepository,
    private val audioEngine: AudioEngine,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    suspend fun scan(
        dapTreeUri: String,
        onProgress: (SyncProgress) -> Unit = {}
    ): CorruptScanResult {
        val issues = mutableListOf<CorruptFileIssue>()
        var playlistsScanned = 0
        var tracksScanned = 0

        try {
            if (!safStorage.isTreeAccessible(dapTreeUri)) {
                return CorruptScanResult(
                    timestampEpochMs = clock(),
                    playlistsScanned = 0,
                    tracksScanned = 0,
                    issues = emptyList(),
                    errorMessage = "DAP storage is not accessible. Reconnect via USB OTG and try again."
                )
            }

            onProgress(
                SyncProgress(
                    status = SyncStatus.SCANNING_HEALTH,
                    stageDetail = "Listing playlist folders..."
                )
            )

            val playlists = safStorage.listPlaylistFolders(dapTreeUri)
                .sortedWith(String.CASE_INSENSITIVE_ORDER)
            val allFiles = playlists.flatMap { playlist ->
                currentCoroutineContext().ensureActive()
                playlistsScanned++
                safStorage.listAllDapFilesRecursive(dapTreeUri, playlist)
            }

            val candidates = allFiles.filter { entry ->
                val ext = entry.extension.lowercase(Locale.ROOT)
                isInterruptedTemp(entry.fileName, ext) ||
                    ext in INCOMPLETE_EXTENSIONS ||
                    ext in AUDIO_EXTENSIONS
            }

            val total = candidates.size
            for ((index, file) in candidates.withIndex()) {
                currentCoroutineContext().ensureActive()
                if (!safStorage.isTreeAccessible(dapTreeUri)) {
                    throw IOException("DAP was disconnected during health scan.")
                }

                onProgress(
                    SyncProgress(
                        status = SyncStatus.SCANNING_HEALTH,
                        currentPlaylist = file.playlistName,
                        currentTrack = file.fileName,
                        stageDetail = "Scanned $index/$total • Issues: ${issues.size}",
                        completedTracks = index,
                        totalTracks = total
                    )
                )

                val ext = file.extension.lowercase(Locale.ROOT)
                when {
                    isInterruptedTemp(file.fileName, ext) -> {
                        issues.add(
                            CorruptFileIssue(
                                uri = file.uri,
                                playlistName = file.playlistName,
                                fileName = file.fileName,
                                sizeBytes = file.sizeBytes,
                                reason = CorruptIssueReason.INTERRUPTED_TEMP,
                                detail = "Leftover temporary or interrupted transfer file."
                            )
                        )
                    }

                    ext in INCOMPLETE_EXTENSIONS -> {
                        issues.add(
                            CorruptFileIssue(
                                uri = file.uri,
                                playlistName = file.playlistName,
                                fileName = file.fileName,
                                sizeBytes = file.sizeBytes,
                                reason = CorruptIssueReason.INCOMPLETE_DOWNLOAD,
                                detail = "Incomplete download remnant (.$ext)."
                            )
                        )
                    }

                    file.sizeBytes <= 0L -> {
                        tracksScanned++
                        issues.add(
                            CorruptFileIssue(
                                uri = file.uri,
                                playlistName = file.playlistName,
                                fileName = file.fileName,
                                sizeBytes = 0L,
                                reason = CorruptIssueReason.ZERO_BYTES,
                                detail = "Audio file is empty (0 bytes)."
                            )
                        )
                    }

                    file.sizeBytes < TINY_FILE_THRESHOLD_BYTES -> {
                        tracksScanned++
                        issues.add(
                            CorruptFileIssue(
                                uri = file.uri,
                                playlistName = file.playlistName,
                                fileName = file.fileName,
                                sizeBytes = file.sizeBytes,
                                reason = CorruptIssueReason.TINY_FILE,
                                detail = "Audio file is only ${file.sizeBytes} bytes (< 10 KB)."
                            )
                        )
                    }

                    else -> {
                        tracksScanned++
                        val check = audioEngine.validateIntegrity(
                            uri = file.uri,
                            expectedNonZeroSize = true,
                            fileName = file.fileName,
                            deepSliceCheck = true
                        )
                        if (!check.isValid) {
                            val detail = check.reason ?: "Audio stream failed integrity verification."
                            val reason = if (detail.contains("truncated", ignoreCase = true)) {
                                CorruptIssueReason.TRUNCATED_STREAM
                            } else {
                                CorruptIssueReason.UNREADABLE_HEADER
                            }
                            issues.add(
                                CorruptFileIssue(
                                    uri = file.uri,
                                    playlistName = file.playlistName,
                                    fileName = file.fileName,
                                    sizeBytes = file.sizeBytes,
                                    reason = reason,
                                    detail = detail
                                )
                            )
                        }
                    }
                }
            }

            onProgress(
                SyncProgress(
                    status = SyncStatus.COMPLETED,
                    completedTracks = total,
                    totalTracks = total,
                    stageDetail = "Scanned $tracksScanned track(s) • Issues: ${issues.size}"
                )
            )

            return CorruptScanResult(
                timestampEpochMs = clock(),
                playlistsScanned = playlistsScanned,
                tracksScanned = tracksScanned,
                issues = issues
            )
        } catch (_: CancellationException) {
            onProgress(
                SyncProgress(
                    status = SyncStatus.CANCELLED,
                    completedTracks = tracksScanned,
                    errorMessage = "Health scan cancelled."
                )
            )
            return CorruptScanResult(
                timestampEpochMs = clock(),
                playlistsScanned = playlistsScanned,
                tracksScanned = tracksScanned,
                issues = issues,
                cancelled = true
            )
        } catch (e: Exception) {
            val message = e.message ?: "Unexpected error during DAP health scan."
            onProgress(
                SyncProgress(
                    status = SyncStatus.FAILED,
                    completedTracks = tracksScanned,
                    errorMessage = message
                )
            )
            return CorruptScanResult(
                timestampEpochMs = clock(),
                playlistsScanned = playlistsScanned,
                tracksScanned = tracksScanned,
                issues = issues,
                errorMessage = message
            )
        }
    }

    private fun isInterruptedTemp(fileName: String, ext: String): Boolean {
        return fileName.contains(".bitdock_tmp.", ignoreCase = true) ||
            ext in TEMP_EXTENSIONS
    }

    companion object {
        const val TINY_FILE_THRESHOLD_BYTES: Long = 10L * 1024L

        private val TEMP_EXTENSIONS = setOf("part", "tmp")
        private val INCOMPLETE_EXTENSIONS = setOf("crdownload", "downloading")
        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "flac", "wav", "m4a", "aac", "ogg", "opus",
            "wma", "alac", "aiff", "aif", "ape", "dsf", "dff", "wv"
        )
    }
}
