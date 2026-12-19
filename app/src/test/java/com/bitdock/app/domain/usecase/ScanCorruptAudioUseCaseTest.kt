package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.audio.AudioProbeResult
import com.bitdock.app.domain.audio.AudioProcessingConfig
import com.bitdock.app.domain.audio.IntegrityCheckResult
import com.bitdock.app.domain.audio.TargetAudioFormat
import com.bitdock.app.domain.audio.TranscodeRequest
import com.bitdock.app.domain.audio.TranscodeResult
import com.bitdock.app.domain.model.CorruptIssueReason
import com.bitdock.app.domain.model.DapFileEntry
import com.bitdock.app.domain.model.DapTrackEntry
import com.bitdock.app.domain.model.SourceTrackEntry
import com.bitdock.app.domain.model.StorageInfo
import com.bitdock.app.domain.repository.SafStorageRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanCorruptAudioUseCaseTest {

    @Test
    fun detectsZeroByteTinyTempIncompleteAndTruncatedFiles() = runBlocking {
        val fakeFiles = mapOf(
            "Rock" to listOf(
                DapFileEntry("u1", "Rock", "empty.mp3", 0L, "mp3"),
                DapFileEntry("u2", "Rock", "tiny.flac", 4_096L, "flac"),
                DapFileEntry("u3", "Rock", "song.mp3.part", 500_000L, "part"),
                DapFileEntry("u4", "Rock", "track.bitdock_tmp.mp3", 500_000L, "mp3"),
                DapFileEntry("u5", "Rock", "download.crdownload", 200_000L, "crdownload"),
                DapFileEntry("u6", "Rock", "truncated.flac", 1_000_000L, "flac"),
                DapFileEntry("u7", "Rock", "bad_header.mp3", 1_000_000L, "mp3"),
                DapFileEntry("u8", "Rock", "healthy.flac", 25_000_000L, "flac"),
                DapFileEntry("u9", "Rock", "cover.jpg", 50_000L, "jpg")
            )
        )
        val fakeSaf = FakeScanSafStorage(fakeFiles)
        val fakeEngine = FakeIntegrityAudioEngine(
            mapOf(
                "u6" to IntegrityCheckResult("u6", false, "Truncated stream: decode error at end."),
                "u7" to IntegrityCheckResult("u7", false, "Unreadable header: no audio stream."),
                "u8" to IntegrityCheckResult("u8", true)
            )
        )

        val result = ScanCorruptAudioUseCase(fakeSaf, fakeEngine, clock = { 1000L })
            .scan("content://dap/root")

        assertFalse(result.isHealthy)
        assertEquals(1, result.playlistsScanned)
        assertEquals(5, result.tracksScanned) // 5 audio files (temp/incomplete excluded, jpg ignored)
        assertEquals(7, result.issues.size)

        val byName = result.issues.associateBy { it.fileName }
        assertEquals(CorruptIssueReason.ZERO_BYTES, byName["empty.mp3"]?.reason)
        assertEquals(CorruptIssueReason.TINY_FILE, byName["tiny.flac"]?.reason)
        assertEquals(CorruptIssueReason.INTERRUPTED_TEMP, byName["song.mp3.part"]?.reason)
        assertEquals(CorruptIssueReason.INTERRUPTED_TEMP, byName["track.bitdock_tmp.mp3"]?.reason)
        assertEquals(CorruptIssueReason.INCOMPLETE_DOWNLOAD, byName["download.crdownload"]?.reason)
        assertEquals(CorruptIssueReason.TRUNCATED_STREAM, byName["truncated.flac"]?.reason)
        assertEquals(CorruptIssueReason.UNREADABLE_HEADER, byName["bad_header.mp3"]?.reason)
    }

    @Test
    fun reportsCleanHealthySummaryWhenAllTracksPass() = runBlocking {
        val fakeFiles = mapOf(
            "Jazz" to listOf(DapFileEntry("j1", "Jazz", "Blue in Green.flac", 18_000_000L, "flac")),
            "Rock" to listOf(DapFileEntry("r1", "Rock", "Time.mp3", 9_000_000L, "mp3"))
        )
        val fakeSaf = FakeScanSafStorage(fakeFiles)
        val fakeEngine = FakeIntegrityAudioEngine(
            mapOf(
                "j1" to IntegrityCheckResult("j1", true),
                "r1" to IntegrityCheckResult("r1", true)
            )
        )

        val result = ScanCorruptAudioUseCase(fakeSaf, fakeEngine, clock = { 2000L })
            .scan("content://dap/root")

        assertTrue(result.isHealthy)
        assertEquals(0, result.issues.size)
        assertEquals(
            "Scan Complete: All 2 tracks across 2 playlists on your DAP are healthy and playable.",
            result.summaryMessage
        )
    }

    private class FakeScanSafStorage(
        private val filesByPlaylist: Map<String, List<DapFileEntry>>
    ) : SafStorageRepository {
        override suspend fun takePersistablePermission(treeUri: String) = Unit
        override suspend fun resolveTreeDisplayName(treeUri: String): String? = "DAP"
        override suspend fun isTreeAccessible(treeUri: String): Boolean = true
        override suspend fun listPlaylistFolders(rootTreeUri: String): List<String> = filesByPlaylist.keys.toList()
        override suspend fun listSourceTracks(rootTreeUri: String, playlistName: String): List<SourceTrackEntry> = emptyList()
        override suspend fun listDapTracks(rootTreeUri: String, playlistName: String): List<DapTrackEntry> = emptyList()
        override suspend fun listAllDapFilesRecursive(rootTreeUri: String, playlistName: String): List<DapFileEntry> =
            filesByPlaylist[playlistName].orEmpty()
        override suspend fun ensurePlaylistFolder(dapTreeUri: String, playlistName: String): String = dapTreeUri
        override suspend fun copyTrack(source: SourceTrackEntry, dapPlaylistFolderUri: String, targetFileName: String, onBytesCopied: (Long) -> Unit): String = ""
        override suspend fun copyLocalFile(localFilePath: String, dapPlaylistFolderUri: String, targetFileName: String, onBytesCopied: (Long) -> Unit): String = ""
        override suspend fun deleteTrack(trackUri: String): Boolean = true
        override suspend fun renameTrack(trackUri: String, newFileName: String): String? = trackUri
        override suspend fun getFileSizeBytes(trackUri: String): Long? = 1024L
        override suspend fun getStorageInfo(treeUri: String): StorageInfo? = null
    }

    private class FakeIntegrityAudioEngine(
        private val results: Map<String, IntegrityCheckResult>
    ) : AudioEngine {
        override suspend fun probeAudio(uri: String, fileSizeBytes: Long, fileName: String) =
            AudioProbeResult(uri = uri, fileSizeBytes = fileSizeBytes)
        override fun resolveTargetFormat(probe: AudioProbeResult, config: AudioProcessingConfig) =
            TargetAudioFormat.KEEP_ORIGINAL
        override fun needsTranscode(probe: AudioProbeResult, config: AudioProcessingConfig) = false
        override fun resolveOutputExtension(sourceExtension: String, probe: AudioProbeResult, config: AudioProcessingConfig) =
            sourceExtension
        override suspend fun transcodeToCache(request: TranscodeRequest) =
            TranscodeResult("", 0L, 0L, false)
        override suspend fun validateIntegrity(
            uri: String,
            expectedNonZeroSize: Boolean,
            fileName: String?,
            deepSliceCheck: Boolean
        ): IntegrityCheckResult = results[uri] ?: IntegrityCheckResult(uri, true)
    }
}
