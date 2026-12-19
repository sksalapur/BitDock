package com.bitdock.app.domain.repository

import com.bitdock.app.domain.model.AppSettings
import com.bitdock.app.domain.model.ConnectedUsbDevice
import com.bitdock.app.domain.model.CorruptScanResult
import com.bitdock.app.domain.model.DapFileEntry
import com.bitdock.app.domain.model.DapTrackEntry
import com.bitdock.app.domain.model.DuplicatePolicy
import com.bitdock.app.domain.model.MissingTagFallback
import com.bitdock.app.domain.model.PairedDap
import com.bitdock.app.domain.model.SourceRetentionPolicy
import com.bitdock.app.domain.model.SourceTrackEntry
import com.bitdock.app.domain.model.StorageInfo
import com.bitdock.app.domain.model.SyncProgress
import com.bitdock.app.domain.model.SyncRunLog
import com.bitdock.app.domain.model.SyncSummary
import com.bitdock.app.domain.model.TrackMetadata
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun currentSettings(): AppSettings
    suspend fun setSourceFolder(uri: String?, displayName: String?)
    suspend fun setDapFolder(uri: String?, displayName: String?)
    suspend fun setUsbAutoPromptEnabled(enabled: Boolean)
    suspend fun setPairedDap(pairedDap: PairedDap?)
    suspend fun setNamingPattern(pattern: String)
    suspend fun setMissingTagFallback(fallback: MissingTagFallback)
    suspend fun setStripEmojis(strip: Boolean)
    suspend fun setTrackNumberPadding(padding: Int)
    suspend fun setSkipDryRunPreview(skip: Boolean)
    suspend fun setMirrorDeletionsEnabled(enabled: Boolean)
    // Phase 2 settings
    suspend fun setTranscodeExtensions(extensions: Set<String>)
    suspend fun setForceMp3ToSaveSpace(force: Boolean)
    suspend fun setWriteId3v23Tags(enabled: Boolean)
    suspend fun setResizeAlbumArt300(enabled: Boolean)
    suspend fun setStripAlbumArt(enabled: Boolean)
    suspend fun setDownsampleHiResFlac(enabled: Boolean)
    suspend fun setMatchAcrossExtensions(enabled: Boolean)
    suspend fun setDuplicatePolicy(policy: DuplicatePolicy)
    suspend fun setMinBitrateImprovementKbps(kbps: Int)
    suspend fun setSourceRetentionPolicy(policy: SourceRetentionPolicy)
    suspend fun saveLastSyncSummary(summary: SyncSummary)
}

interface SafStorageRepository {
    suspend fun takePersistablePermission(treeUri: String)
    suspend fun resolveTreeDisplayName(treeUri: String): String?
    suspend fun isTreeAccessible(treeUri: String): Boolean
    suspend fun listPlaylistFolders(rootTreeUri: String): List<String>
    suspend fun listSourceTracks(rootTreeUri: String, playlistName: String): List<SourceTrackEntry>
    suspend fun listDapTracks(rootTreeUri: String, playlistName: String): List<DapTrackEntry>
    suspend fun listAllDapFilesRecursive(rootTreeUri: String, playlistName: String): List<DapFileEntry>
    suspend fun ensurePlaylistFolder(dapTreeUri: String, playlistName: String): String
    suspend fun copyTrack(
        source: SourceTrackEntry,
        dapPlaylistFolderUri: String,
        targetFileName: String,
        onBytesCopied: (Long) -> Unit
    ): String
    suspend fun copyLocalFile(
        localFilePath: String,
        dapPlaylistFolderUri: String,
        targetFileName: String,
        onBytesCopied: (Long) -> Unit
    ): String
    suspend fun deleteTrack(trackUri: String): Boolean
    suspend fun renameTrack(trackUri: String, newFileName: String): String?
    suspend fun getFileSizeBytes(trackUri: String): Long?
    suspend fun getStorageInfo(treeUri: String): StorageInfo?
}

interface SyncLogRepository {
    val logs: StateFlow<List<SyncRunLog>>
    suspend fun appendLog(log: SyncRunLog)
    suspend fun clearLogs()
}

interface MetadataReader {
    suspend fun readMetadata(
        uri: String,
        playlistName: String,
        originalFileName: String,
        extension: String
    ): TrackMetadata
}

interface UsbDeviceRepository {
    val connectedDevices: StateFlow<List<ConnectedUsbDevice>>
    fun refreshDevices(): List<ConnectedUsbDevice>
    fun requestPermission(device: ConnectedUsbDevice)
    fun hasPermission(vendorId: Int, productId: Int): Boolean
}

interface SyncController {
    val progress: StateFlow<SyncProgress>
    val lastScanResult: StateFlow<CorruptScanResult?>
    fun startSync(
        mirrorDeletionsOverride: Boolean? = null,
        conflictDecisions: Map<String, Boolean> = emptyMap()
    )
    fun startCorruptScan()
    fun clearLastScanResult()
    fun cancelSync()
}
