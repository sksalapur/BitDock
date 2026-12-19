package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.audio.AudioLossiness
import com.bitdock.app.domain.audio.AudioProbeResult
import com.bitdock.app.domain.model.DuplicatePolicy
import java.util.Locale
import kotlin.math.roundToInt

enum class ConflictResolution {
    USE_SOURCE,
    KEEP_EXISTING,
    ASK_USER
}

data class QualityComparisonResult(
    val decision: ConflictResolution,
    val sourceIsStrictlyBetter: Boolean,
    val reason: String,
    val sourceSpec: String,
    val existingSpec: String
)

/**
 * Compares the true **pre-transcode** quality of a source track against an existing DAP track.
 *
 * Hierarchy:
 * 1. Lossless always outranks Lossy.
 * 2. Within Lossless: sample rate (Hz), then bit depth (bits), then bitrate (kbps).
 * 3. Within Lossy: codec-adjusted effective source bitrate with configurable minimum gain threshold.
 *    A 128 kbps AAC source pending 320 kbps MP3 transcode is evaluated as 128 kbps AAC, never 320 kbps.
 */
class CompareAudioQualityUseCase {

    fun compare(
        sourceProbe: AudioProbeResult,
        existingProbe: AudioProbeResult,
        policy: DuplicatePolicy = DuplicatePolicy.REPLACE_IF_BETTER,
        minBitrateImprovementKbps: Int = DEFAULT_MIN_BITRATE_GAIN_KBPS
    ): QualityComparisonResult {
        val sourceSpec = sourceProbe.formatSummary
        val existingSpec = existingProbe.formatSummary
        val threshold = minBitrateImprovementKbps.coerceAtLeast(0)

        val qualityEval = evaluateQuality(
            source = sourceProbe,
            existing = existingProbe,
            minLossyGainKbps = threshold
        )

        val decision = when (policy) {
            DuplicatePolicy.ALWAYS_SKIP -> ConflictResolution.KEEP_EXISTING
            DuplicatePolicy.ALWAYS_OVERWRITE -> ConflictResolution.USE_SOURCE
            DuplicatePolicy.REPLACE_IF_BETTER -> {
                if (qualityEval.sourceWins) ConflictResolution.USE_SOURCE else ConflictResolution.KEEP_EXISTING
            }
            DuplicatePolicy.ASK_PER_CONFLICT -> ConflictResolution.ASK_USER
        }

        val reason = when (policy) {
            DuplicatePolicy.ALWAYS_SKIP -> "Skipped by policy (Always skip existing)."
            DuplicatePolicy.ALWAYS_OVERWRITE -> "Replaced by policy (Always overwrite)."
            DuplicatePolicy.REPLACE_IF_BETTER,
            DuplicatePolicy.ASK_PER_CONFLICT -> qualityEval.reason
        }

        return QualityComparisonResult(
            decision = decision,
            sourceIsStrictlyBetter = qualityEval.sourceWins,
            reason = reason,
            sourceSpec = sourceSpec,
            existingSpec = existingSpec
        )
    }

    private data class Evaluation(val sourceWins: Boolean, val reason: String)

    private fun evaluateQuality(
        source: AudioProbeResult,
        existing: AudioProbeResult,
        minLossyGainKbps: Int
    ): Evaluation {
        val srcLossiness = source.lossiness
        val dstLossiness = existing.lossiness

        // 1. Lossless vs Lossy
        if (srcLossiness == AudioLossiness.LOSSLESS && dstLossiness == AudioLossiness.LOSSY) {
            return Evaluation(
                sourceWins = true,
                reason = "Lossless (${source.formatSummary}) beats lossy (${existing.formatSummary})."
            )
        }
        if (srcLossiness == AudioLossiness.LOSSY && dstLossiness == AudioLossiness.LOSSLESS) {
            return Evaluation(
                sourceWins = false,
                reason = "Keeping lossless (${existing.formatSummary}) over lossy (${source.formatSummary})."
            )
        }

        // 2. Within Lossless: sample rate -> bit depth -> bitrate
        if (srcLossiness == AudioLossiness.LOSSLESS && dstLossiness == AudioLossiness.LOSSLESS) {
            val srcRate = source.sampleRateHz ?: 0
            val dstRate = existing.sampleRateHz ?: 0
            if (srcRate > 0 && dstRate > 0 && srcRate != dstRate) {
                return if (srcRate > dstRate) {
                    Evaluation(
                        sourceWins = true,
                        reason = "Higher lossless sample rate (${source.formatSummary} vs ${existing.formatSummary})."
                    )
                } else {
                    Evaluation(
                        sourceWins = false,
                        reason = "Keeping higher lossless sample rate (${existing.formatSummary} vs ${source.formatSummary})."
                    )
                }
            }

            val srcDepth = source.bitDepth ?: 0
            val dstDepth = existing.bitDepth ?: 0
            if (srcDepth > 0 && dstDepth > 0 && srcDepth != dstDepth) {
                return if (srcDepth > dstDepth) {
                    Evaluation(
                        sourceWins = true,
                        reason = "Higher lossless bit depth (${source.formatSummary} vs ${existing.formatSummary})."
                    )
                } else {
                    Evaluation(
                        sourceWins = false,
                        reason = "Keeping higher lossless bit depth (${existing.formatSummary} vs ${source.formatSummary})."
                    )
                }
            }

            val srcBps = source.bitrateKbps ?: 0
            val dstBps = existing.bitrateKbps ?: 0
            if (srcBps > 0 && dstBps > 0 && srcBps > dstBps) {
                return Evaluation(
                    sourceWins = true,
                    reason = "Higher lossless bitrate (${source.formatSummary} vs ${existing.formatSummary})."
                )
            }

            return Evaluation(
                sourceWins = false,
                reason = "Existing lossless file (${existing.formatSummary}) is equal or better."
            )
        }

        // 3. Within Lossy: evaluate pre-transcode source bitrate adjusted by codec efficiency
        if (srcLossiness == AudioLossiness.LOSSY && dstLossiness == AudioLossiness.LOSSY) {
            val srcBitrate = source.bitrateKbps ?: 0
            val dstBitrate = existing.bitrateKbps ?: 0
            if (srcBitrate <= 0 || dstBitrate <= 0) {
                return Evaluation(
                    sourceWins = false,
                    reason = "Unable to verify lossy bitrates; keeping existing (${existing.formatSummary})."
                )
            }

            val srcEff = effectiveLossyBitrate(srcBitrate, source.codec ?: source.container)
            val dstEff = effectiveLossyBitrate(dstBitrate, existing.codec ?: existing.container)
            val delta = srcEff - dstEff

            return if (delta >= minLossyGainKbps) {
                Evaluation(
                    sourceWins = true,
                    reason = "Quality upgrade: ${source.formatSummary} beats ${existing.formatSummary} (+${delta}k eff., threshold +${minLossyGainKbps}k)."
                )
            } else {
                Evaluation(
                    sourceWins = false,
                    reason = "Keeping existing ${existing.formatSummary} over ${source.formatSummary} (gain ${delta}k < +${minLossyGainKbps}k threshold)."
                )
            }
        }

        return Evaluation(
            sourceWins = false,
            reason = "Audio lossiness unknown; keeping existing (${existing.formatSummary})."
        )
    }

    private fun effectiveLossyBitrate(bitrateKbps: Int, codecOrContainer: String?): Int {
        val factor = when (codecOrContainer?.lowercase(Locale.ROOT)?.trim()?.trimStart('.')) {
            "opus" -> 1.25
            "aac", "mp4a", "m4a" -> 1.12
            "ogg", "vorbis" -> 1.12
            "mp3" -> 1.00
            "wma", "wmav1", "wmav2" -> 0.90
            else -> 1.00
        }
        return (bitrateKbps * factor).roundToInt()
    }

    companion object {
        const val DEFAULT_MIN_BITRATE_GAIN_KBPS = 32
    }
}
