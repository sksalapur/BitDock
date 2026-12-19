package com.bitdock.app.domain.model

import com.bitdock.app.domain.audio.AudioProcessingConfig

enum class DuplicatePolicy(val label: String, val description: String) {
    REPLACE_IF_BETTER(
        label = "Replace only if better quality",
        description = "Upgrades existing DAP files only when the source beats them under the quality hierarchy."
    ),
    ALWAYS_SKIP(
        label = "Always skip existing",
        description = "Leaves all matching tracks already on the DAP untouched."
    ),
    ALWAYS_OVERWRITE(
        label = "Always overwrite",
        description = "Always replaces matching tracks on the DAP regardless of quality."
    ),
    ASK_PER_CONFLICT(
        label = "Ask per conflict",
        description = "Prompts in the Dry-Run Sync Preview for each duplicate conflict."
    )
}

enum class SourceRetentionPolicy(val label: String, val description: String) {
    KEEP_SOURCE(
        label = "Keep phone downloads untouched",
        description = "Source files remain untouched; temp transcoded cache files are deleted after copy."
    ),
    DELETE_SOURCE_AFTER_VERIFY(
        label = "Delete source after verified copy",
        description = "Removes the phone source file only after the DAP copy passes integrity verification."
    ),
    KEEP_CONVERTED_CACHE(
        label = "Keep converted local cache",
        description = "Keeps transcoded files in BitDock's cache to speed up future syncs."
    )
}

data class StorageInfo(
    val totalBytes: Long,
    val availableBytes: Long
) {
    val usedBytes: Long
        get() = (totalBytes - availableBytes).coerceAtLeast(0L)

    val usedFraction: Float
        get() = if (totalBytes <= 0L) 0f else (usedBytes.toDouble() / totalBytes.toDouble())
            .toFloat()
            .coerceIn(0f, 1f)
}

data class AppSettings(
    val sourceTreeUri: String? = null,
    val sourceDisplayName: String? = null,
    val dapTreeUri: String? = null,
    val dapDisplayName: String? = null,
    val usbAutoPromptEnabled: Boolean = true,
    val pairedDap: PairedDap? = null,
    val namingPattern: String = NamingPreset.default.pattern,
    val missingTagFallback: MissingTagFallback = MissingTagFallback.PARSE_FILENAME_THEN_ORIGINAL,
    val stripEmojis: Boolean = false,
    val trackNumberPadding: Int = 2,
    val skipDryRunPreview: Boolean = false,
    val mirrorDeletionsEnabled: Boolean = false,
    // Phase 2 audio processing & duplicate policy controls
    val transcodeExtensions: Set<String> = AudioProcessingConfig.DEFAULT_TRANSCODE_EXTENSIONS,
    val forceMp3ToSaveSpace: Boolean = false,
    val writeId3v23Tags: Boolean = true,
    val resizeAlbumArt300: Boolean = true,
    val stripAlbumArt: Boolean = false,
    val downsampleHiResFlac: Boolean = true,
    val matchAcrossExtensions: Boolean = true,
    val duplicatePolicy: DuplicatePolicy = DuplicatePolicy.REPLACE_IF_BETTER,
    val minBitrateImprovementKbps: Int = 32,
    val sourceRetentionPolicy: SourceRetentionPolicy = SourceRetentionPolicy.KEEP_SOURCE,
    val lastSyncSummary: SyncSummary? = null
) {
    val namingPreset: NamingPreset
        get() = NamingPreset.fromPattern(namingPattern)

    val namingConfig: NamingConfig
        get() = NamingConfig(
            pattern = namingPattern.ifBlank { NamingPreset.default.pattern },
            fallback = missingTagFallback,
            stripEmojis = stripEmojis,
            trackNumberPadding = trackNumberPadding
        )

    val audioProcessingConfig: AudioProcessingConfig
        get() = AudioProcessingConfig(
            transcodeExtensions = transcodeExtensions,
            forceMp3ToSaveSpace = forceMp3ToSaveSpace,
            writeId3v23Tags = writeId3v23Tags,
            resizeAlbumArt300 = resizeAlbumArt300,
            stripAlbumArt = stripAlbumArt,
            downsampleHiResFlac = downsampleHiResFlac,
            keepConvertedCache = sourceRetentionPolicy == SourceRetentionPolicy.KEEP_CONVERTED_CACHE
        )

    val hasRequiredFolders: Boolean
        get() = !sourceTreeUri.isNullOrBlank() && !dapTreeUri.isNullOrBlank()
}
