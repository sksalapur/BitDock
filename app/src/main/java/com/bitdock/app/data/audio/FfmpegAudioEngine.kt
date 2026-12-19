package com.bitdock.app.data.audio

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.FFmpegKitConfig
import com.arthenica.ffmpegkit.FFprobeKit
import com.arthenica.ffmpegkit.ReturnCode
import com.bitdock.app.di.UsbIoDispatcher
import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.audio.AudioLossiness
import com.bitdock.app.domain.audio.AudioProbeResult
import com.bitdock.app.domain.audio.AudioProcessingConfig
import com.bitdock.app.domain.audio.AudioTranscodePolicy
import com.bitdock.app.domain.audio.IntegrityCheckResult
import com.bitdock.app.domain.audio.TargetAudioFormat
import com.bitdock.app.domain.audio.TranscodeRequest
import com.bitdock.app.domain.audio.TranscodeResult
import com.bitdock.app.domain.repository.SafStorageRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Audio-only 16 KB page-size compatible FFmpegKit implementation isolated cleanly in data/audio/.
 * All SAF probes, transcodes, and slice checks execute sequentially on [usbIoDispatcher].
 */
@Singleton
class FfmpegAudioEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val safStorageRepository: SafStorageRepository,
    @UsbIoDispatcher private val usbIoDispatcher: CoroutineDispatcher
) : AudioEngine {

    private val transcodeCacheDir: File
        get() = File(context.cacheDir, CACHE_SUBDIR).apply { mkdirs() }

    override suspend fun probeAudio(
        uri: String,
        fileSizeBytes: Long,
        fileName: String
    ): AudioProbeResult = withContext(usbIoDispatcher) {
        val ext = fileName.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase(Locale.ROOT)
            .ifBlank { null }

        val parsedUri = Uri.parse(uri)
        val ffprobeResult = probeWithFfprobe(parsedUri, uri, fileSizeBytes, ext)
        val fallbackResult = if (ffprobeResult == null || ffprobeResult.needsFallbackFields()) {
            probeWithMediaMetadataRetriever(parsedUri, uri, fileSizeBytes, ext)
        } else {
            null
        }

        val mergedCodec = ffprobeResult?.codec ?: fallbackResult?.codec ?: ext
        val mergedRate = ffprobeResult?.sampleRateHz ?: fallbackResult?.sampleRateHz
        val mergedDepth = ffprobeResult?.bitDepth ?: fallbackResult?.bitDepth
        val mergedBitrate = ffprobeResult?.bitrateKbps ?: fallbackResult?.bitrateKbps
        val mergedDuration = ffprobeResult?.durationMs ?: fallbackResult?.durationMs
        val mergedChannels = ffprobeResult?.channels ?: fallbackResult?.channels
        val mergedSize = fileSizeBytes.takeIf { it > 0L }
            ?: ffprobeResult?.fileSizeBytes
            ?: fallbackResult?.fileSizeBytes
            ?: 0L

        val lossiness = AudioProbeResult.inferLossiness(mergedCodec, ext)
        AudioProbeResult(
            uri = uri,
            codec = mergedCodec,
            container = ext,
            sampleRateHz = mergedRate,
            bitDepth = mergedDepth,
            bitrateKbps = mergedBitrate,
            durationMs = mergedDuration,
            channels = mergedChannels,
            fileSizeBytes = mergedSize,
            isSupportedNatively = ext != "m4a" && ext != "opus",
            lossiness = lossiness
        )
    }

    override fun resolveTargetFormat(
        probe: AudioProbeResult,
        config: AudioProcessingConfig
    ): TargetAudioFormat = AudioTranscodePolicy.resolveTargetFormat(probe, config)

    override fun needsTranscode(
        probe: AudioProbeResult,
        config: AudioProcessingConfig
    ): Boolean = AudioTranscodePolicy.needsTranscode(probe, config)

    override fun resolveOutputExtension(
        sourceExtension: String,
        probe: AudioProbeResult,
        config: AudioProcessingConfig
    ): String {
        val target = resolveTargetFormat(probe, config)
        return if (target == TargetAudioFormat.KEEP_ORIGINAL) {
            sourceExtension.lowercase(Locale.ROOT).trimStart('.')
        } else {
            target.extension
        }
    }

    override suspend fun transcodeToCache(request: TranscodeRequest): TranscodeResult =
        withContext(usbIoDispatcher) {
            val startedAt = System.currentTimeMillis()
            val targetFormat = request.targetFormat
            if (targetFormat == TargetAudioFormat.KEEP_ORIGINAL) {
                return@withContext TranscodeResult(
                    outputPath = "",
                    outputSizeBytes = 0L,
                    elapsedMs = 0L,
                    succeeded = false,
                    errorMessage = "Transcode requested for KEEP_ORIGINAL format."
                )
            }

            val outputFile = resolveOutputFile(request)
            if (request.config.keepConvertedCache && outputFile.exists() && outputFile.length() > 0L) {
                return@withContext TranscodeResult(
                    outputPath = outputFile.absolutePath,
                    outputSizeBytes = outputFile.length(),
                    elapsedMs = 0L,
                    succeeded = true,
                    reusedCache = true
                )
            }

            val partialFile = File(transcodeCacheDir, "${outputFile.name}.part")
            if (partialFile.exists()) {
                partialFile.delete()
            }

            val safInput = runCatching {
                FFmpegKitConfig.getSafParameterForRead(context, Uri.parse(request.sourceUri))
            }.getOrNull()

            if (safInput.isNullOrBlank()) {
                return@withContext TranscodeResult(
                    outputPath = outputFile.absolutePath,
                    outputSizeBytes = 0L,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                    succeeded = false,
                    errorMessage = "Could not open SAF read descriptor for FFmpeg."
                )
            }

            val args = buildFfmpegArgs(
                safInput = safInput,
                outputPath = partialFile.absolutePath,
                targetFormat = targetFormat,
                config = request.config
            )

            val session = runCatching {
                FFmpegKit.executeWithArguments(args)
            }.getOrElse { error ->
                partialFile.delete()
                return@withContext TranscodeResult(
                    outputPath = outputFile.absolutePath,
                    outputSizeBytes = 0L,
                    elapsedMs = System.currentTimeMillis() - startedAt,
                    succeeded = false,
                    errorMessage = error.message ?: "FFmpeg execution failed."
                )
            }

            val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(0L)
            if (!ReturnCode.isSuccess(session.returnCode) || !partialFile.exists() || partialFile.length() <= 0L) {
                partialFile.delete()
                return@withContext TranscodeResult(
                    outputPath = outputFile.absolutePath,
                    outputSizeBytes = 0L,
                    elapsedMs = elapsed,
                    succeeded = false,
                    errorMessage = diagnoseTranscodeFailure(
                        output = session.output,
                        targetFormat = targetFormat,
                        returnCode = session.returnCode?.value
                    )
                )
            }

            if (outputFile.exists()) {
                outputFile.delete()
            }
            if (!partialFile.renameTo(outputFile)) {
                partialFile.copyTo(outputFile, overwrite = true)
                partialFile.delete()
            }

            TranscodeResult(
                outputPath = outputFile.absolutePath,
                outputSizeBytes = outputFile.length(),
                elapsedMs = elapsed,
                succeeded = outputFile.exists() && outputFile.length() > 0L
            )
        }

    override suspend fun validateIntegrity(
        uri: String,
        expectedNonZeroSize: Boolean,
        fileName: String?,
        deepSliceCheck: Boolean
    ): IntegrityCheckResult = withContext(usbIoDispatcher) {
        val size = safStorageRepository.getFileSizeBytes(uri)
            ?: return@withContext IntegrityCheckResult(
                uri = uri,
                isValid = false,
                reason = "Destination file could not be inspected after write."
            )
        if (expectedNonZeroSize && size <= 0L) {
            return@withContext IntegrityCheckResult(
                uri = uri,
                isValid = false,
                reason = "Destination file is empty (0 bytes) after write."
            )
        }
        if (!deepSliceCheck) {
            return@withContext IntegrityCheckResult(uri = uri, isValid = true)
        }

        val parsedUri = Uri.parse(uri)
        val ext = fileName?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase(Locale.ROOT)
            ?.ifBlank { null }
        val probe = probeWithFfprobe(parsedUri, uri, size, ext)
            ?: return@withContext IntegrityCheckResult(
                uri = uri,
                isValid = false,
                reason = "Unreadable header: audio stream could not be parsed."
            )

        if (probe.codec.isNullOrBlank()) {
            return@withContext IntegrityCheckResult(
                uri = uri,
                isValid = false,
                reason = "Unreadable header: no playable audio stream found."
            )
        }

        val durationSec = ((probe.durationMs ?: 0L) / 1000L).coerceAtLeast(0L)
        val slices = buildList {
            add("start" to 0L)
            if (durationSec > 8L) {
                add("middle" to durationSec / 2L)
            }
            if (durationSec > 4L) {
                add("end" to (durationSec - 3L).coerceAtLeast(0L))
            }
        }

        for ((label, startSec) in slices) {
            val safInput = runCatching {
                FFmpegKitConfig.getSafParameterForRead(context, parsedUri)
            }.getOrNull() ?: return@withContext IntegrityCheckResult(
                uri = uri,
                isValid = false,
                reason = "Unreadable header: could not open SAF descriptor."
            )

            val sliceArgs = arrayOf(
                "-v", "error",
                "-xerror",
                "-ss", startSec.toString(),
                "-i", safInput,
                "-t", SLICE_DURATION_SECONDS.toString(),
                "-map", "0:a:0",
                "-f", "null",
                "-"
            )
            val session = runCatching {
                FFmpegKit.executeWithArguments(sliceArgs)
            }.getOrNull() ?: return@withContext IntegrityCheckResult(
                uri = uri,
                isValid = false,
                reason = "Truncated stream: decoder failed at $label slice."
            )
            val errOutput = session.output?.trim().orEmpty()
            if (!ReturnCode.isSuccess(session.returnCode) || errOutput.isNotEmpty()) {
                val detail = errOutput.take(140).ifBlank {
                    "exit ${session.returnCode?.value ?: -1}"
                }
                return@withContext IntegrityCheckResult(
                    uri = uri,
                    isValid = false,
                    reason = "Truncated stream: decode error at $label (${startSec}s) — $detail"
                )
            }
        }

        IntegrityCheckResult(uri = uri, isValid = true)
    }

    override fun clearTempFile(path: String) {
        if (path.isBlank()) return
        runCatching {
            val file = File(path)
            // Guard so deletion is strictly confined to BitDock's isolated transcode cache directory.
            if (file.canonicalPath.startsWith(transcodeCacheDir.canonicalPath)) {
                file.delete()
            }
        }
    }

    override fun cleanupTranscodeCache(purgeAll: Boolean) {
        runCatching {
            val dir = File(context.cacheDir, CACHE_SUBDIR)
            if (!dir.exists() || !dir.isDirectory) return
            val canonicalRoot = dir.canonicalPath
            dir.listFiles()?.forEach { file ->
                if (!file.isFile || !file.canonicalPath.startsWith(canonicalRoot)) return@forEach
                val isOrphanPart = file.name.endsWith(".part", ignoreCase = true)
                if (purgeAll || isOrphanPart) {
                    file.delete()
                }
            }
        }
    }

    override fun isTranscodingAvailable(): Boolean {
        return runCatching {
            Class.forName("com.arthenica.ffmpegkit.FFmpegKit")
            true
        }.getOrDefault(false)
    }

    override fun engineLabel(): String = "FFmpegKit Audio 6.0.4 (16KB)"

    private fun probeWithFfprobe(
        parsedUri: Uri,
        rawUri: String,
        fileSizeBytes: Long,
        containerExt: String?
    ): AudioProbeResult? {
        return runCatching {
            val safParam = FFmpegKitConfig.getSafParameterForRead(context, parsedUri)
                ?: return null
            val args = arrayOf(
                "-v", "quiet",
                "-print_format", "json",
                "-show_format",
                "-show_streams",
                "-select_streams", "a:0",
                safParam
            )
            val session = FFprobeKit.executeWithArguments(args)
            if (!ReturnCode.isSuccess(session.returnCode)) return null
            val jsonText = session.output?.trim().orEmpty()
            if (jsonText.isEmpty()) return null

            val root = JSONObject(jsonText)
            val format = root.optJSONObject("format")
            val streams = root.optJSONArray("streams")
            val stream = if (streams != null && streams.length() > 0) streams.optJSONObject(0) else null

            val codec = stream?.optString("codec_name")?.takeIf { it.isNotBlank() }
                ?.lowercase(Locale.ROOT)
            val sampleRateHz = stream?.optString("sample_rate")?.toIntOrNull()?.takeIf { it > 0 }
            val bitDepth = stream?.optInt("bits_per_raw_sample", 0)?.takeIf { it > 0 }
                ?: stream?.optInt("bits_per_sample", 0)?.takeIf { it > 0 }
                ?: inferBitDepthFromSampleFmt(stream?.optString("sample_fmt"))

            val streamBitrate = stream?.optString("bit_rate")?.toLongOrNull()?.takeIf { it > 0L }
            val formatBitrate = format?.optString("bit_rate")?.toLongOrNull()?.takeIf { it > 0L }
            val bitrateKbps = ((streamBitrate ?: formatBitrate)?.div(1000L))?.toInt()?.takeIf { it > 0 }

            val durationSec = stream?.optString("duration")?.toDoubleOrNull()
                ?: format?.optString("duration")?.toDoubleOrNull()
            val durationMs = durationSec?.takeIf { it > 0.0 }?.times(1000.0)?.toLong()
            val channels = stream?.optInt("channels", 0)?.takeIf { it > 0 }
            val size = format?.optString("size")?.toLongOrNull()?.takeIf { it > 0L } ?: fileSizeBytes

            AudioProbeResult(
                uri = rawUri,
                codec = codec ?: containerExt,
                container = containerExt,
                sampleRateHz = sampleRateHz,
                bitDepth = bitDepth,
                bitrateKbps = bitrateKbps,
                durationMs = durationMs,
                channels = channels,
                fileSizeBytes = size,
                lossiness = AudioProbeResult.inferLossiness(codec, containerExt)
            )
        }.getOrNull()
    }

    private fun probeWithMediaMetadataRetriever(
        parsedUri: Uri,
        rawUri: String,
        fileSizeBytes: Long,
        containerExt: String?
    ): AudioProbeResult? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, parsedUri)
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()
            val sampleRateHz = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                ?.toIntOrNull()
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)
                ?.lowercase(Locale.ROOT)

            val inferredCodec = when {
                mime?.contains("flac") == true -> "flac"
                mime?.contains("alac") == true -> "alac"
                mime?.contains("mpeg") == true || mime?.contains("mp3") == true -> "mp3"
                mime?.contains("aac") == true || mime?.contains("mp4a") == true -> "aac"
                mime?.contains("opus") == true -> "opus"
                mime?.contains("ogg") == true || mime?.contains("vorbis") == true -> "vorbis"
                mime?.contains("wav") == true -> "wav"
                else -> containerExt
            }

            AudioProbeResult(
                uri = rawUri,
                codec = inferredCodec,
                container = containerExt,
                sampleRateHz = sampleRateHz?.takeIf { it > 0 },
                bitrateKbps = bitrateBps?.takeIf { it > 0L }?.div(1000L)?.toInt(),
                durationMs = durationMs?.takeIf { it > 0L },
                fileSizeBytes = fileSizeBytes,
                lossiness = AudioProbeResult.inferLossiness(inferredCodec, containerExt)
            )
        } catch (_: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun inferBitDepthFromSampleFmt(sampleFmt: String?): Int? {
        return when (sampleFmt?.lowercase(Locale.ROOT)) {
            "u8", "u8p" -> 8
            "s16", "s16p" -> 16
            "s24", "s24p" -> 24
            "s32", "s32p", "flt", "fltp" -> 32
            else -> null
        }
    }

    private fun AudioProbeResult.needsFallbackFields(): Boolean {
        return bitrateKbps == null || sampleRateHz == null || durationMs == null ||
            lossiness == AudioLossiness.UNKNOWN
    }

    private fun resolveOutputFile(request: TranscodeRequest): File {
        request.targetCachePath?.takeIf { it.isNotBlank() }?.let { return File(it) }
        val ext = request.targetFormat.extension.ifBlank { "bin" }
        val seed = request.cacheKey ?: "${request.sourceUri}|${request.targetFormat.name}|${request.config.hashCode()}"
        val digest = sha256Short(seed)
        return File(transcodeCacheDir, "bitdock_$digest.$ext")
    }

    private fun sha256Short(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.take(12).joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val CACHE_SUBDIR = "bitdock_transcode"
        private const val SLICE_DURATION_SECONDS = 2

        internal fun diagnoseTranscodeFailure(
            output: String?,
            targetFormat: TargetAudioFormat,
            returnCode: Int?
        ): String {
            val text = output.orEmpty()
            val lowered = text.lowercase(Locale.ROOT)
            return when {
                lowered.contains("unknown encoder 'libmp3lame'") ||
                    (lowered.contains("encoder") && lowered.contains("mp3") && lowered.contains("not found")) ->
                    "FFmpeg audio build is missing the 'libmp3lame' MP3 encoder required for 320 kbps CBR conversion."

                lowered.contains("unknown encoder 'flac'") ||
                    (lowered.contains("encoder") && lowered.contains("flac") && lowered.contains("not found")) ->
                    "FFmpeg audio build is missing the 'flac' encoder required for 16-bit / 44.1 kHz conversion."

                lowered.contains("no space left on device") ->
                    "Insufficient phone cache storage available to transcode ${targetFormat.label}."

                lowered.contains("invalid data found when processing input") ->
                    "Source audio file appears corrupt or unreadable by FFmpeg."

                else -> text.takeLast(320).trim().ifBlank {
                    "FFmpeg failed with code ${returnCode ?: -1}."
                }
            }
        }

        /**
         * Builds strict FFmpeg argument arrays (immune to spaces/quotes in filenames).
         * - MP3 mode: strict 320 kbps CBR via libmp3lame (never VBR -q:a) + optional ID3v2.3.
         * - FLAC mode: exact 16-bit / 44.1 kHz (`s16`, `44100`).
         * - Album art: stripped (`-vn`) or resized to max 300x300 baseline JPEG (`mjpeg`).
         */
        internal fun buildFfmpegArgs(
            safInput: String,
            outputPath: String,
            targetFormat: TargetAudioFormat,
            config: AudioProcessingConfig
        ): Array<String> {
            val args = mutableListOf<String>()
            args.add("-y")
            args.add("-i")
            args.add(safInput)
            args.add("-map")
            args.add("0:a:0")

            if (config.stripAlbumArt) {
                args.add("-vn")
            } else if (config.resizeAlbumArt300) {
                args.add("-map")
                args.add("0:v:0?")
                args.add("-c:v")
                args.add("mjpeg")
                args.add("-pix_fmt")
                args.add("yuvj420p")
                args.add("-vf")
                args.add("scale='min(300,iw)':'min(300,ih)':force_original_aspect_ratio=decrease")
                args.add("-q:v")
                args.add("4")
                args.add("-disposition:v")
                args.add("attached_pic")
            } else {
                args.add("-map")
                args.add("0:v:0?")
                args.add("-c:v")
                args.add("copy")
                args.add("-disposition:v")
                args.add("attached_pic")
            }

            args.add("-map_metadata")
            args.add("0")

            when (targetFormat) {
                TargetAudioFormat.MP3_320_CBR -> {
                    // Strict CBR 320 kbps via libmp3lame (never VBR -q:a) for reliable DAP seeking.
                    args.add("-c:a")
                    args.add("libmp3lame")
                    args.add("-b:a")
                    args.add("320k")
                    if (config.writeId3v23Tags) {
                        args.add("-id3v2_version")
                        args.add("3")
                        args.add("-write_id3v1")
                        args.add("1")
                    }
                    args.add("-f")
                    args.add("mp3")
                }

                TargetAudioFormat.FLAC_16_44 -> {
                    args.add("-c:a")
                    args.add("flac")
                    args.add("-sample_fmt")
                    args.add("s16")
                    args.add("-ar")
                    args.add("44100")
                    args.add("-compression_level")
                    args.add("5")
                    args.add("-f")
                    args.add("flac")
                }

                TargetAudioFormat.KEEP_ORIGINAL -> {
                    args.add("-c:a")
                    args.add("copy")
                }
            }

            args.add(outputPath)
            return args.toTypedArray()
        }
    }
}
