package com.bitdock.app.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.bitdock.app.domain.audio.AudioProcessingConfig
import com.bitdock.app.domain.model.AppSettings
import com.bitdock.app.domain.model.DuplicatePolicy
import com.bitdock.app.domain.model.MissingTagFallback
import com.bitdock.app.domain.model.NamingPreset
import com.bitdock.app.domain.model.PairedDap
import com.bitdock.app.domain.model.SourceRetentionPolicy
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.model.SyncSummary
import com.bitdock.app.domain.repository.SettingsRepository
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

@Singleton
class DataStoreSettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) : SettingsRepository {

    override val settings: Flow<AppSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs -> prefs.toAppSettings() }

    override suspend fun currentSettings(): AppSettings = settings.first()

    override suspend fun setSourceFolder(uri: String?, displayName: String?) {
        dataStore.edit { prefs ->
            if (uri.isNullOrBlank()) {
                prefs.remove(Keys.SOURCE_TREE_URI)
                prefs.remove(Keys.SOURCE_DISPLAY_NAME)
            } else {
                prefs[Keys.SOURCE_TREE_URI] = uri
                if (displayName.isNullOrBlank()) {
                    prefs.remove(Keys.SOURCE_DISPLAY_NAME)
                } else {
                    prefs[Keys.SOURCE_DISPLAY_NAME] = displayName
                }
            }
        }
    }

    override suspend fun setDapFolder(uri: String?, displayName: String?) {
        dataStore.edit { prefs ->
            if (uri.isNullOrBlank()) {
                prefs.remove(Keys.DAP_TREE_URI)
                prefs.remove(Keys.DAP_DISPLAY_NAME)
            } else {
                prefs[Keys.DAP_TREE_URI] = uri
                if (displayName.isNullOrBlank()) {
                    prefs.remove(Keys.DAP_DISPLAY_NAME)
                } else {
                    prefs[Keys.DAP_DISPLAY_NAME] = displayName
                }
            }
        }
    }

    override suspend fun setUsbAutoPromptEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.USB_AUTO_PROMPT] = enabled
        }
    }

    override suspend fun setPairedDap(pairedDap: PairedDap?) {
        dataStore.edit { prefs ->
            if (pairedDap == null) {
                prefs.remove(Keys.PAIRED_VID)
                prefs.remove(Keys.PAIRED_PID)
                prefs.remove(Keys.PAIRED_DEVICE_NAME)
                prefs.remove(Keys.PAIRED_PRODUCT_NAME)
                prefs.remove(Keys.PAIRED_MANUFACTURER_NAME)
                prefs.remove(Keys.PAIRED_AT_MS)
            } else {
                prefs[Keys.PAIRED_VID] = pairedDap.vendorId
                prefs[Keys.PAIRED_PID] = pairedDap.productId
                prefs[Keys.PAIRED_DEVICE_NAME] = pairedDap.deviceName
                if (pairedDap.productName.isNullOrBlank()) {
                    prefs.remove(Keys.PAIRED_PRODUCT_NAME)
                } else {
                    prefs[Keys.PAIRED_PRODUCT_NAME] = pairedDap.productName
                }
                if (pairedDap.manufacturerName.isNullOrBlank()) {
                    prefs.remove(Keys.PAIRED_MANUFACTURER_NAME)
                } else {
                    prefs[Keys.PAIRED_MANUFACTURER_NAME] = pairedDap.manufacturerName
                }
                prefs[Keys.PAIRED_AT_MS] = pairedDap.pairedAtEpochMs
            }
        }
    }

    override suspend fun setNamingPattern(pattern: String) {
        dataStore.edit { prefs ->
            prefs[Keys.NAMING_PATTERN] = pattern.ifBlank { NamingPreset.default.pattern }
        }
    }

    override suspend fun setMissingTagFallback(fallback: MissingTagFallback) {
        dataStore.edit { prefs ->
            prefs[Keys.MISSING_TAG_FALLBACK] = fallback.name
        }
    }

    override suspend fun setStripEmojis(strip: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.STRIP_EMOJIS] = strip
        }
    }

    override suspend fun setTrackNumberPadding(padding: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.TRACK_NUMBER_PADDING] = padding.coerceIn(1, 4)
        }
    }

    override suspend fun setSkipDryRunPreview(skip: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.SKIP_DRY_RUN_PREVIEW] = skip
        }
    }

    override suspend fun setMirrorDeletionsEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.MIRROR_DELETIONS] = enabled
        }
    }

    override suspend fun setTranscodeExtensions(extensions: Set<String>) {
        val cleaned = extensions.map { it.lowercase().trimStart('.') }.filter { it.isNotBlank() }.toSet()
        dataStore.edit { prefs ->
            prefs[Keys.TRANSCODE_EXTENSIONS] = cleaned
        }
    }

    override suspend fun setForceMp3ToSaveSpace(force: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.FORCE_MP3_SAVE_SPACE] = force
        }
    }

    override suspend fun setWriteId3v23Tags(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.WRITE_ID3V23] = enabled
        }
    }

    override suspend fun setResizeAlbumArt300(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.RESIZE_ALBUM_ART_300] = enabled
        }
    }

    override suspend fun setStripAlbumArt(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.STRIP_ALBUM_ART] = enabled
        }
    }

    override suspend fun setDownsampleHiResFlac(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.DOWNSAMPLE_HIRES_FLAC] = enabled
        }
    }

    override suspend fun setMatchAcrossExtensions(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[Keys.MATCH_ACROSS_EXTENSIONS] = enabled
        }
    }

    override suspend fun setDuplicatePolicy(policy: DuplicatePolicy) {
        dataStore.edit { prefs ->
            prefs[Keys.DUPLICATE_POLICY] = policy.name
        }
    }

    override suspend fun setMinBitrateImprovementKbps(kbps: Int) {
        dataStore.edit { prefs ->
            prefs[Keys.MIN_BITRATE_GAIN_KBPS] = kbps.coerceIn(0, 256)
        }
    }

    override suspend fun setSourceRetentionPolicy(policy: SourceRetentionPolicy) {
        dataStore.edit { prefs ->
            prefs[Keys.SOURCE_RETENTION_POLICY] = policy.name
        }
    }

    override suspend fun saveLastSyncSummary(summary: SyncSummary) {
        dataStore.edit { prefs ->
            prefs[Keys.LAST_SYNC_TIMESTAMP] = summary.timestampEpochMs
            prefs[Keys.LAST_SYNC_STATUS] = summary.status.name
            prefs[Keys.LAST_SYNC_COPIED] = summary.copiedCount
            prefs[Keys.LAST_SYNC_UPGRADED] = summary.upgradedCount
            prefs[Keys.LAST_SYNC_CONVERTED] = summary.convertedCount
            prefs[Keys.LAST_SYNC_SKIPPED] = summary.skippedCount
            prefs[Keys.LAST_SYNC_DELETED] = summary.deletedCount
            prefs[Keys.LAST_SYNC_FAILED] = summary.failedCount
            prefs[Keys.LAST_SYNC_BYTES] = summary.bytesTransferred
            prefs[Keys.LAST_SYNC_DURATION] = summary.durationMs
            if (summary.message.isNullOrBlank()) {
                prefs.remove(Keys.LAST_SYNC_MESSAGE)
            } else {
                prefs[Keys.LAST_SYNC_MESSAGE] = summary.message
            }
        }
    }

    private fun Preferences.toAppSettings(): AppSettings {
        val pairedVid = this[Keys.PAIRED_VID]
        val pairedPid = this[Keys.PAIRED_PID]
        val pairedDap = if (pairedVid != null && pairedPid != null) {
            PairedDap(
                vendorId = pairedVid,
                productId = pairedPid,
                deviceName = this[Keys.PAIRED_DEVICE_NAME].orEmpty(),
                productName = this[Keys.PAIRED_PRODUCT_NAME],
                manufacturerName = this[Keys.PAIRED_MANUFACTURER_NAME],
                pairedAtEpochMs = this[Keys.PAIRED_AT_MS] ?: 0L
            )
        } else {
            null
        }

        val fallback = this[Keys.MISSING_TAG_FALLBACK]?.let { stored ->
            runCatching { MissingTagFallback.valueOf(stored) }.getOrNull()
        } ?: MissingTagFallback.PARSE_FILENAME_THEN_ORIGINAL

        val lastSyncStatus = this[Keys.LAST_SYNC_STATUS]?.let { stored ->
            runCatching { SyncStatus.valueOf(stored) }.getOrNull()
        }
        val lastSyncTimestamp = this[Keys.LAST_SYNC_TIMESTAMP]
        val lastSyncSummary = if (lastSyncStatus != null && lastSyncTimestamp != null) {
            SyncSummary(
                timestampEpochMs = lastSyncTimestamp,
                status = lastSyncStatus,
                copiedCount = this[Keys.LAST_SYNC_COPIED] ?: 0,
                skippedCount = this[Keys.LAST_SYNC_SKIPPED] ?: 0,
                deletedCount = this[Keys.LAST_SYNC_DELETED] ?: 0,
                failedCount = this[Keys.LAST_SYNC_FAILED] ?: 0,
                bytesTransferred = this[Keys.LAST_SYNC_BYTES] ?: 0L,
                durationMs = this[Keys.LAST_SYNC_DURATION] ?: 0L,
                message = this[Keys.LAST_SYNC_MESSAGE],
                upgradedCount = this[Keys.LAST_SYNC_UPGRADED] ?: 0,
                convertedCount = this[Keys.LAST_SYNC_CONVERTED] ?: 0
            )
        } else {
            null
        }

        val duplicatePolicy = this[Keys.DUPLICATE_POLICY]?.let { stored ->
            runCatching { DuplicatePolicy.valueOf(stored) }.getOrNull()
        } ?: DuplicatePolicy.REPLACE_IF_BETTER

        val retentionPolicy = this[Keys.SOURCE_RETENTION_POLICY]?.let { stored ->
            runCatching { SourceRetentionPolicy.valueOf(stored) }.getOrNull()
        } ?: SourceRetentionPolicy.KEEP_SOURCE

        return AppSettings(
            sourceTreeUri = this[Keys.SOURCE_TREE_URI],
            sourceDisplayName = this[Keys.SOURCE_DISPLAY_NAME],
            dapTreeUri = this[Keys.DAP_TREE_URI],
            dapDisplayName = this[Keys.DAP_DISPLAY_NAME],
            usbAutoPromptEnabled = this[Keys.USB_AUTO_PROMPT] ?: true,
            pairedDap = pairedDap,
            namingPattern = this[Keys.NAMING_PATTERN] ?: NamingPreset.default.pattern,
            missingTagFallback = fallback,
            stripEmojis = this[Keys.STRIP_EMOJIS] ?: false,
            trackNumberPadding = this[Keys.TRACK_NUMBER_PADDING] ?: 2,
            skipDryRunPreview = this[Keys.SKIP_DRY_RUN_PREVIEW] ?: false,
            mirrorDeletionsEnabled = this[Keys.MIRROR_DELETIONS] ?: false,
            transcodeExtensions = this[Keys.TRANSCODE_EXTENSIONS]
                ?: AudioProcessingConfig.DEFAULT_TRANSCODE_EXTENSIONS,
            forceMp3ToSaveSpace = this[Keys.FORCE_MP3_SAVE_SPACE] ?: false,
            writeId3v23Tags = this[Keys.WRITE_ID3V23] ?: true,
            resizeAlbumArt300 = this[Keys.RESIZE_ALBUM_ART_300] ?: true,
            stripAlbumArt = this[Keys.STRIP_ALBUM_ART] ?: false,
            downsampleHiResFlac = this[Keys.DOWNSAMPLE_HIRES_FLAC] ?: true,
            matchAcrossExtensions = this[Keys.MATCH_ACROSS_EXTENSIONS] ?: true,
            duplicatePolicy = duplicatePolicy,
            minBitrateImprovementKbps = this[Keys.MIN_BITRATE_GAIN_KBPS] ?: 32,
            sourceRetentionPolicy = retentionPolicy,
            lastSyncSummary = lastSyncSummary
        )
    }

    private object Keys {
        val SOURCE_TREE_URI = stringPreferencesKey("source_tree_uri")
        val SOURCE_DISPLAY_NAME = stringPreferencesKey("source_display_name")
        val DAP_TREE_URI = stringPreferencesKey("dap_tree_uri")
        val DAP_DISPLAY_NAME = stringPreferencesKey("dap_display_name")
        val USB_AUTO_PROMPT = booleanPreferencesKey("usb_auto_prompt")
        val PAIRED_VID = intPreferencesKey("paired_vid")
        val PAIRED_PID = intPreferencesKey("paired_pid")
        val PAIRED_DEVICE_NAME = stringPreferencesKey("paired_device_name")
        val PAIRED_PRODUCT_NAME = stringPreferencesKey("paired_product_name")
        val PAIRED_MANUFACTURER_NAME = stringPreferencesKey("paired_manufacturer_name")
        val PAIRED_AT_MS = longPreferencesKey("paired_at_ms")
        val NAMING_PATTERN = stringPreferencesKey("naming_pattern")
        val MISSING_TAG_FALLBACK = stringPreferencesKey("missing_tag_fallback")
        val STRIP_EMOJIS = booleanPreferencesKey("strip_emojis")
        val TRACK_NUMBER_PADDING = intPreferencesKey("track_number_padding")
        val SKIP_DRY_RUN_PREVIEW = booleanPreferencesKey("skip_dry_run_preview")
        val MIRROR_DELETIONS = booleanPreferencesKey("mirror_deletions")
        val TRANSCODE_EXTENSIONS = stringSetPreferencesKey("transcode_extensions")
        val FORCE_MP3_SAVE_SPACE = booleanPreferencesKey("force_mp3_save_space")
        val WRITE_ID3V23 = booleanPreferencesKey("write_id3v23")
        val RESIZE_ALBUM_ART_300 = booleanPreferencesKey("resize_album_art_300")
        val STRIP_ALBUM_ART = booleanPreferencesKey("strip_album_art")
        val DOWNSAMPLE_HIRES_FLAC = booleanPreferencesKey("downsample_hires_flac")
        val MATCH_ACROSS_EXTENSIONS = booleanPreferencesKey("match_across_extensions")
        val DUPLICATE_POLICY = stringPreferencesKey("duplicate_policy")
        val MIN_BITRATE_GAIN_KBPS = intPreferencesKey("min_bitrate_gain_kbps")
        val SOURCE_RETENTION_POLICY = stringPreferencesKey("source_retention_policy")
        val LAST_SYNC_TIMESTAMP = longPreferencesKey("last_sync_timestamp")
        val LAST_SYNC_STATUS = stringPreferencesKey("last_sync_status")
        val LAST_SYNC_COPIED = intPreferencesKey("last_sync_copied")
        val LAST_SYNC_UPGRADED = intPreferencesKey("last_sync_upgraded")
        val LAST_SYNC_CONVERTED = intPreferencesKey("last_sync_converted")
        val LAST_SYNC_SKIPPED = intPreferencesKey("last_sync_skipped")
        val LAST_SYNC_DELETED = intPreferencesKey("last_sync_deleted")
        val LAST_SYNC_FAILED = intPreferencesKey("last_sync_failed")
        val LAST_SYNC_BYTES = longPreferencesKey("last_sync_bytes")
        val LAST_SYNC_DURATION = longPreferencesKey("last_sync_duration")
        val LAST_SYNC_MESSAGE = stringPreferencesKey("last_sync_message")
    }
}
