package com.bitdock.app.domain.audio

import java.util.Locale

/**
 * Clean audio processing boundary for BitDock.
 * Phase 2 binds FfmpegAudioEngine (data/audio/) via Hilt without coupling domain/service to FFmpeg.
 */
interface AudioEngine {
    suspend fun probeAudio(
        uri: String,
        fileSizeBytes: Long,
        fileName: String
    ): AudioProbeResult

    fun resolveTargetFormat(
        probe: AudioProbeResult,
        config: AudioProcessingConfig = AudioProcessingConfig()
    ): TargetAudioFormat

    fun needsTranscode(
        probe: AudioProbeResult,
        config: AudioProcessingConfig = AudioProcessingConfig()
    ): Boolean

    fun resolveOutputExtension(
        sourceExtension: String,
        probe: AudioProbeResult,
        config: AudioProcessingConfig = AudioProcessingConfig()
    ): String

    suspend fun transcodeToCache(request: TranscodeRequest): TranscodeResult

    suspend fun validateIntegrity(
        uri: String,
        expectedNonZeroSize: Boolean = true,
        fileName: String? = null,
        deepSliceCheck: Boolean = false
    ): IntegrityCheckResult

    fun clearTempFile(path: String) = Unit

    fun cleanupTranscodeCache(purgeAll: Boolean) = Unit

    fun isTranscodingAvailable(): Boolean = false

    fun engineLabel(): String = "Passthrough"
}

enum class AudioLossiness {
    LOSSLESS,
    LOSSY,
    UNKNOWN
}

enum class TargetAudioFormat(val extension: String, val label: String) {
    MP3_320_CBR("mp3", "MP3 320k CBR"),
    FLAC_16_44("flac", "FLAC 16-bit / 44.1 kHz"),
    KEEP_ORIGINAL("", "Original")
}

data class AudioProcessingConfig(
    val transcodeExtensions: Set<String> = DEFAULT_TRANSCODE_EXTENSIONS,
    val forceMp3ToSaveSpace: Boolean = false,
    val writeId3v23Tags: Boolean = true,
    val resizeAlbumArt300: Boolean = true,
    val stripAlbumArt: Boolean = false,
    val downsampleHiResFlac: Boolean = true,
    val keepConvertedCache: Boolean = false
) {
    companion object {
        val DEFAULT_TRANSCODE_EXTENSIONS: Set<String> = setOf("m4a")
        val OPTIONAL_TRANSCODE_EXTENSIONS: List<String> = listOf("m4a", "opus", "ogg")
    }
}

data class AudioProbeResult(
    val uri: String,
    val codec: String? = null,
    val container: String? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
    val bitrateKbps: Int? = null,
    val durationMs: Long? = null,
    val channels: Int? = null,
    val fileSizeBytes: Long = 0L,
    val isSupportedNatively: Boolean = true,
    val lossiness: AudioLossiness = inferLossiness(codec, container)
) {
    val isLossless: Boolean
        get() = lossiness == AudioLossiness.LOSSLESS

    val formatSummary: String
        get() {
            val name = (codec ?: container ?: "AUDIO").uppercase(Locale.ROOT)
            return when (lossiness) {
                AudioLossiness.LOSSLESS -> {
                    val depth = bitDepth?.takeIf { it > 0 }?.let { "${it}-bit" }
                    val rate = sampleRateHz?.takeIf { it > 0 }?.let { formatSampleRate(it) }
                    val specs = listOfNotNull(depth, rate).joinToString("/")
                    if (specs.isNotEmpty()) "$name $specs"
                    else bitrateKbps?.takeIf { it > 0 }?.let { "$name ${it}k" } ?: name
                }

                AudioLossiness.LOSSY -> {
                    bitrateKbps?.takeIf { it > 0 }?.let { "$name ${it}k" } ?: name
                }

                AudioLossiness.UNKNOWN -> {
                    bitrateKbps?.takeIf { it > 0 }?.let { "$name ${it}k" } ?: name
                }
            }
        }

    companion object {
        private val LOSSLESS_CODECS = setOf(
            "flac", "alac", "wav", "ape", "wv", "wavpack", "aiff", "aif",
            "dsf", "dff", "dsd", "tta", "pcm_s16le", "pcm_s24le", "pcm_s32le",
            "pcm_s16be", "pcm_s24be", "pcm_f32le", "pcm_u8"
        )
        private val LOSSY_CODECS = setOf(
            "mp3", "aac", "mp4a", "opus", "ogg", "vorbis", "wma",
            "wmav1", "wmav2", "ac3", "eac3", "mp2", "musepack"
        )

        fun inferLossiness(codec: String?, container: String?): AudioLossiness {
            val c = codec?.lowercase(Locale.ROOT)?.trim()
            val ext = container?.lowercase(Locale.ROOT)?.trim()?.trimStart('.')

            return when {
                c != null && (c in LOSSLESS_CODECS || c.startsWith("pcm_")) -> AudioLossiness.LOSSLESS
                c != null && c in LOSSY_CODECS -> AudioLossiness.LOSSY
                // An .m4a container can hold either ALAC (lossless) or AAC (lossy); require codec when unknown.
                ext == "m4a" && c == null -> AudioLossiness.UNKNOWN
                ext != null && ext in LOSSLESS_CODECS -> AudioLossiness.LOSSLESS
                ext != null && ext in LOSSY_CODECS -> AudioLossiness.LOSSY
                else -> AudioLossiness.UNKNOWN
            }
        }

        private fun formatSampleRate(hz: Int): String {
            return if (hz % 1000 == 0) {
                "${hz / 1000}kHz"
            } else {
                String.format(Locale.ROOT, "%.1fkHz", hz / 1000.0)
            }
        }
    }
}

data class TranscodeRequest(
    val sourceUri: String,
    val sourceFileName: String,
    val targetFormat: TargetAudioFormat,
    val config: AudioProcessingConfig,
    val cacheKey: String? = null,
    val targetCachePath: String? = null
)

data class TranscodeResult(
    val outputPath: String,
    val outputSizeBytes: Long,
    val elapsedMs: Long,
    val succeeded: Boolean,
    val reusedCache: Boolean = false,
    val errorMessage: String? = null
)

data class IntegrityCheckResult(
    val uri: String,
    val isValid: Boolean,
    val reason: String? = null
)

/**
 * Pure Kotlin helper for smart codec routing rules shared by FfmpegAudioEngine and unit tests.
 */
object AudioTranscodePolicy {
    fun resolveTargetFormat(
        probe: AudioProbeResult,
        config: AudioProcessingConfig
    ): TargetAudioFormat {
        val ext = (probe.container ?: probe.codec ?: "")
            .lowercase(Locale.ROOT)
            .trimStart('.')
        val codec = probe.codec?.lowercase(Locale.ROOT).orEmpty()

        val isFlacHiRes = (codec == "flac" || ext == "flac") &&
            config.downsampleHiResFlac &&
            ((probe.bitDepth ?: 0) > 16 || (probe.sampleRateHz ?: 0) > 48_000)

        if (isFlacHiRes) {
            return if (config.forceMp3ToSaveSpace) {
                TargetAudioFormat.MP3_320_CBR
            } else {
                TargetAudioFormat.FLAC_16_44
            }
        }

        val normalizedConfigured = config.transcodeExtensions
            .map { it.lowercase(Locale.ROOT).trimStart('.') }
            .toSet()
        val formatRequiresConversion = ext in normalizedConfigured ||
            (codec == "alac" && "m4a" in normalizedConfigured) ||
            (codec == "aac" && "m4a" in normalizedConfigured) ||
            (codec == "opus" && "opus" in normalizedConfigured) ||
            (codec == "vorbis" && "ogg" in normalizedConfigured)

        if (!formatRequiresConversion) {
            return TargetAudioFormat.KEEP_ORIGINAL
        }

        return if (probe.isLossless) {
            if (config.forceMp3ToSaveSpace) {
                TargetAudioFormat.MP3_320_CBR
            } else {
                TargetAudioFormat.FLAC_16_44
            }
        } else {
            TargetAudioFormat.MP3_320_CBR
        }
    }

    fun needsTranscode(
        probe: AudioProbeResult,
        config: AudioProcessingConfig
    ): Boolean = resolveTargetFormat(probe, config) != TargetAudioFormat.KEEP_ORIGINAL
}

/**
 * Lightweight passthrough implementation kept for testing and fallback environments.
 */
class PassthroughAudioEngine(
    private val fileSizeProvider: suspend (String) -> Long?
) : AudioEngine {

    override suspend fun probeAudio(
        uri: String,
        fileSizeBytes: Long,
        fileName: String
    ): AudioProbeResult {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase(Locale.ROOT)
            .ifBlank { null }
        return AudioProbeResult(
            uri = uri,
            codec = ext,
            container = ext,
            fileSizeBytes = fileSizeBytes.coerceAtLeast(0L),
            isSupportedNatively = true
        )
    }

    override fun resolveTargetFormat(
        probe: AudioProbeResult,
        config: AudioProcessingConfig
    ): TargetAudioFormat = TargetAudioFormat.KEEP_ORIGINAL

    override fun needsTranscode(
        probe: AudioProbeResult,
        config: AudioProcessingConfig
    ): Boolean = false

    override fun resolveOutputExtension(
        sourceExtension: String,
        probe: AudioProbeResult,
        config: AudioProcessingConfig
    ): String = sourceExtension.lowercase(Locale.ROOT).trimStart('.')

    override suspend fun transcodeToCache(request: TranscodeRequest): TranscodeResult {
        return TranscodeResult(
            outputPath = request.targetCachePath.orEmpty(),
            outputSizeBytes = 0L,
            elapsedMs = 0L,
            succeeded = false,
            errorMessage = "Transcoding is disabled in passthrough mode."
        )
    }

    override suspend fun validateIntegrity(
        uri: String,
        expectedNonZeroSize: Boolean,
        fileName: String?,
        deepSliceCheck: Boolean
    ): IntegrityCheckResult {
        val size = fileSizeProvider(uri)
            ?: return IntegrityCheckResult(
                uri = uri,
                isValid = false,
                reason = "Destination file could not be inspected after write."
            )
        if (expectedNonZeroSize && size <= 0L) {
            return IntegrityCheckResult(
                uri = uri,
                isValid = false,
                reason = "Destination file is empty (0 bytes) after write."
            )
        }
        return IntegrityCheckResult(uri = uri, isValid = true)
    }
}
