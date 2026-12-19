package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.model.DapFileEntry
import com.bitdock.app.domain.model.DapTrackEntry
import com.bitdock.app.domain.model.NamingConfig
import com.bitdock.app.domain.model.RenameCollisionPolicy
import com.bitdock.app.domain.model.SourceTrackEntry
import com.bitdock.app.domain.model.StorageInfo
import com.bitdock.app.domain.model.TrackMetadata
import com.bitdock.app.domain.repository.MetadataReader
import com.bitdock.app.domain.repository.SafStorageRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatchRenameDapUseCaseTest {

    @Test
    fun buildsDiffSkipsExactMatchesAndResolvesCollisionsBothWays() = runBlocking {
        val tracks = listOf(
            DapTrackEntry("u1", "Rock", "Time - Pink Floyd.mp3", 100L), // already exact match
            DapTrackEntry("u2", "Rock", "01_raw_a.mp3", 100L),          // -> Echoes - Pink Floyd.mp3
            DapTrackEntry("u3", "Rock", "02_raw_b.mp3", 100L),          // collides -> Echoes - Pink Floyd.mp3
            DapTrackEntry("u4", "Rock", "money - pink floyd.mp3", 100L) // case-only -> Money - Pink Floyd.mp3
        )
        val metadata = mapOf(
            "u1" to TrackMetadata(title = "Time", artist = "Pink Floyd", originalFileName = "Time - Pink Floyd.mp3", extension = "mp3"),
            "u2" to TrackMetadata(title = "Echoes", artist = "Pink Floyd", originalFileName = "01_raw_a.mp3", extension = "mp3"),
            "u3" to TrackMetadata(title = "Echoes", artist = "Pink Floyd", originalFileName = "02_raw_b.mp3", extension = "mp3"),
            "u4" to TrackMetadata(title = "Money", artist = "Pink Floyd", originalFileName = "money - pink floyd.mp3", extension = "mp3")
        )
        val saf = FakeRenameSafStorage(tracks)
        val useCase = BatchRenameDapUseCase(saf, FakeMetadataReader(metadata), FormatTrackNameUseCase(), clock = { 5000L })

        val skipPlan = useCase.buildPlan("content://dap", NamingConfig(), RenameCollisionPolicy.SKIP_COLLIDING)
        assertEquals(4, skipPlan.totalFiles)
        assertEquals(2, skipPlan.renameCount) // u2 and u4
        assertEquals(2, skipPlan.skipCount)   // u1 exact + u3 collision skip
        assertEquals(1, skipPlan.collisionCount)
        assertTrue(skipPlan.items.first { it.uri == "u1" }.willSkip)
        assertTrue(skipPlan.items.first { it.uri == "u3" }.willSkip)
        assertTrue(skipPlan.items.first { it.uri == "u4" }.isCaseOnlyRename)

        val autoPlan = useCase.buildPlan("content://dap", NamingConfig(), RenameCollisionPolicy.AUTO_APPEND_NUMBER)
        assertEquals(3, autoPlan.renameCount) // u2, u3 -> (2), u4
        assertEquals(1, autoPlan.skipCount)   // u1 exact
        assertEquals(1, autoPlan.collisionCount)
        assertEquals("Echoes - Pink Floyd (2).mp3", autoPlan.items.first { it.uri == "u3" }.targetFileName)
        assertFalse(autoPlan.items.first { it.uri == "u3" }.willSkip)
    }

    @Test
    fun performsTwoStepRenameForFat32CaseOnlyChanges() = runBlocking {
        val tracks = listOf(
            DapTrackEntry("u4", "Rock", "money - pink floyd.mp3", 100L)
        )
        val metadata = mapOf(
            "u4" to TrackMetadata(title = "Money", artist = "Pink Floyd", originalFileName = "money - pink floyd.mp3", extension = "mp3")
        )
        val saf = FakeRenameSafStorage(tracks)
        val useCase = BatchRenameDapUseCase(saf, FakeMetadataReader(metadata), FormatTrackNameUseCase(), clock = { 6000L })

        val plan = useCase.buildPlan("content://dap", NamingConfig(), RenameCollisionPolicy.SKIP_COLLIDING)
        val result = useCase.applyPlan(plan)

        assertEquals(1, result.renamedCount)
        assertEquals(0, result.failedCount)
        assertEquals(
            listOf(
                "u4" to "money - pink floyd.bitdock_tmp.mp3",
                "u4_temp" to "Money - Pink Floyd.mp3"
            ),
            saf.renameCalls
        )
    }

    private class FakeMetadataReader(
        private val map: Map<String, TrackMetadata>
    ) : MetadataReader {
        override suspend fun readMetadata(
            uri: String,
            playlistName: String,
            originalFileName: String,
            extension: String
        ): TrackMetadata = map[uri] ?: TrackMetadata(originalFileName = originalFileName, extension = extension)
    }

    private class FakeRenameSafStorage(
        private val tracks: List<DapTrackEntry>
    ) : SafStorageRepository {
        val renameCalls = mutableListOf<Pair<String, String>>()

        override suspend fun takePersistablePermission(treeUri: String) = Unit
        override suspend fun resolveTreeDisplayName(treeUri: String): String? = "DAP"
        override suspend fun isTreeAccessible(treeUri: String): Boolean = true
        override suspend fun listPlaylistFolders(rootTreeUri: String): List<String> = listOf("Rock")
        override suspend fun listSourceTracks(rootTreeUri: String, playlistName: String): List<SourceTrackEntry> = emptyList()
        override suspend fun listDapTracks(rootTreeUri: String, playlistName: String): List<DapTrackEntry> = tracks
        override suspend fun listAllDapFilesRecursive(rootTreeUri: String, playlistName: String): List<DapFileEntry> = emptyList()
        override suspend fun ensurePlaylistFolder(dapTreeUri: String, playlistName: String): String = dapTreeUri
        override suspend fun copyTrack(source: SourceTrackEntry, dapPlaylistFolderUri: String, targetFileName: String, onBytesCopied: (Long) -> Unit): String = ""
        override suspend fun copyLocalFile(localFilePath: String, dapPlaylistFolderUri: String, targetFileName: String, onBytesCopied: (Long) -> Unit): String = ""
        override suspend fun deleteTrack(trackUri: String): Boolean = true
        override suspend fun renameTrack(trackUri: String, newFileName: String): String? {
            renameCalls.add(trackUri to newFileName)
            return if (newFileName.contains(".bitdock_tmp.")) "${trackUri}_temp" else trackUri
        }
        override suspend fun getFileSizeBytes(trackUri: String): Long? = 100L
        override suspend fun getStorageInfo(treeUri: String): StorageInfo? = null
    }
}
