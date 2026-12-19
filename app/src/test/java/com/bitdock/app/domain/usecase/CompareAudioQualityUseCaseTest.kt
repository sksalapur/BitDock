package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.audio.AudioProbeResult
import com.bitdock.app.domain.audio.AudioProcessingConfig
import com.bitdock.app.domain.audio.AudioTranscodePolicy
import com.bitdock.app.domain.audio.TargetAudioFormat
import com.bitdock.app.domain.model.DuplicatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CompareAudioQualityUseCaseTest {

    private val useCase = CompareAudioQualityUseCase()

    @Test
    fun losslessBeatsHighBitrateLossyAndLossyNeverReplacesLossless() {
        val flacSource = probe(codec = "flac", container = "flac", sampleRateHz = 44100, bitDepth = 16, bitrateKbps = 900)
        val mp3Existing = probe(codec = "mp3", container = "mp3", bitrateKbps = 320)

        val upgrade = useCase.compare(flacSource, mp3Existing)
        assertEquals(ConflictResolution.USE_SOURCE, upgrade.decision)
        assertTrue(upgrade.sourceIsStrictlyBetter)

        val downgrade = useCase.compare(mp3Existing, flacSource)
        assertEquals(ConflictResolution.KEEP_EXISTING, downgrade.decision)
        assertFalse(downgrade.sourceIsStrictlyBetter)

        // ALAC in .m4a (pending FLAC conversion) also beats MP3 320k
        val alacSource = probe(codec = "alac", container = "m4a", sampleRateHz = 44100, bitDepth = 16, bitrateKbps = 850)
        assertEquals(
            TargetAudioFormat.FLAC_16_44,
            AudioTranscodePolicy.resolveTargetFormat(alacSource, AudioProcessingConfig())
        )
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(alacSource, mp3Existing).decision)
    }

    @Test
    fun losslessHierarchyChecksSampleRateThenBitDepthThenBitrate() {
        val flac16_44 = probe(codec = "flac", container = "flac", sampleRateHz = 44100, bitDepth = 16, bitrateKbps = 900)
        val flac16_48 = probe(codec = "flac", container = "flac", sampleRateHz = 48000, bitDepth = 16, bitrateKbps = 950)
        val flac24_44 = probe(codec = "flac", container = "flac", sampleRateHz = 44100, bitDepth = 24, bitrateKbps = 1500)
        val flac24_96 = probe(codec = "flac", container = "flac", sampleRateHz = 96000, bitDepth = 24, bitrateKbps = 2800)

        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(flac16_48, flac16_44).decision)
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(flac16_44, flac16_48).decision)
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(flac24_44, flac16_44).decision)
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(flac24_96, flac24_44).decision)

        // Tie on sample rate & bit depth falls back to bitrate
        val flacHigherBitrate = flac16_44.copy(bitrateKbps = 1050)
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(flacHigherBitrate, flac16_44).decision)
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(flac16_44, flac16_44).decision)
    }

    @Test
    fun aac128m4aPendingMp3320TranscodeDoesNotOverwriteExisting256Or320Mp3() {
        val aac128Source = probe(codec = "aac", container = "m4a", bitrateKbps = 128)
        val mp3_256 = probe(codec = "mp3", container = "mp3", bitrateKbps = 256)
        val mp3_320 = probe(codec = "mp3", container = "mp3", bitrateKbps = 320)

        // Confirm the transcode pipeline WILL encode it as 320 kbps CBR MP3
        assertEquals(
            TargetAudioFormat.MP3_320_CBR,
            AudioTranscodePolicy.resolveTargetFormat(aac128Source, AudioProcessingConfig())
        )

        // Quality comparison MUST still judge true pre-transcode 128k AAC source quality
        val vs256 = useCase.compare(aac128Source, mp3_256, DuplicatePolicy.REPLACE_IF_BETTER, 32)
        assertEquals(ConflictResolution.KEEP_EXISTING, vs256.decision)
        assertFalse(vs256.sourceIsStrictlyBetter)

        val vs320 = useCase.compare(aac128Source, mp3_320, DuplicatePolicy.REPLACE_IF_BETTER, 32)
        assertEquals(ConflictResolution.KEEP_EXISTING, vs320.decision)
        assertFalse(vs320.sourceIsStrictlyBetter)
    }

    @Test
    fun lossyMinimum32kbpsThresholdIsStrictlyEnforced() {
        val mp3_256 = probe(codec = "mp3", container = "mp3", bitrateKbps = 256)
        val mp3_260 = probe(codec = "mp3", container = "mp3", bitrateKbps = 260)
        val mp3_287 = probe(codec = "mp3", container = "mp3", bitrateKbps = 287)
        val mp3_288 = probe(codec = "mp3", container = "mp3", bitrateKbps = 288)
        val mp3_320 = probe(codec = "mp3", container = "mp3", bitrateKbps = 320)

        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(mp3_260, mp3_256, minBitrateImprovementKbps = 32).decision)
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(mp3_287, mp3_256, minBitrateImprovementKbps = 32).decision)
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(mp3_288, mp3_256, minBitrateImprovementKbps = 32).decision)
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(mp3_320, mp3_256, minBitrateImprovementKbps = 32).decision)
    }

    @Test
    fun codecEfficiencyAdjustsLossyComparisons() {
        val mp3_128 = probe(codec = "mp3", container = "mp3", bitrateKbps = 128)
        val opus_128 = probe(codec = "opus", container = "opus", bitrateKbps = 128) // 128 * 1.25 = 160 (+32 vs 128)
        val aac_128 = probe(codec = "aac", container = "m4a", bitrateKbps = 128)    // 128 * 1.12 = 143 (+15 < 32)
        val aac_192 = probe(codec = "aac", container = "m4a", bitrateKbps = 192)    // 192 * 1.12 = 215 (+87 >= 32)

        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(opus_128, mp3_128).decision)
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(aac_128, mp3_128).decision)
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(aac_192, mp3_128).decision)
    }

    @Test
    fun allFourDuplicatePoliciesBehaveCorrectly() {
        val worseSource = probe(codec = "mp3", container = "mp3", bitrateKbps = 128)
        val betterExisting = probe(codec = "flac", container = "flac", sampleRateHz = 44100, bitDepth = 16)
        val betterSource = probe(codec = "flac", container = "flac", sampleRateHz = 44100, bitDepth = 16)
        val worseExisting = probe(codec = "mp3", container = "mp3", bitrateKbps = 192)

        // REPLACE_IF_BETTER
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(worseSource, betterExisting, DuplicatePolicy.REPLACE_IF_BETTER).decision)
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(betterSource, worseExisting, DuplicatePolicy.REPLACE_IF_BETTER).decision)

        // ALWAYS_SKIP
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(betterSource, worseExisting, DuplicatePolicy.ALWAYS_SKIP).decision)
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(worseSource, betterExisting, DuplicatePolicy.ALWAYS_SKIP).decision)

        // ALWAYS_OVERWRITE
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(worseSource, betterExisting, DuplicatePolicy.ALWAYS_OVERWRITE).decision)
        assertEquals(ConflictResolution.USE_SOURCE, useCase.compare(betterSource, worseExisting, DuplicatePolicy.ALWAYS_OVERWRITE).decision)

        // ASK_PER_CONFLICT returns ASK_USER with accurate quality recommendation
        val askKeep = useCase.compare(worseSource, betterExisting, DuplicatePolicy.ASK_PER_CONFLICT)
        assertEquals(ConflictResolution.ASK_USER, askKeep.decision)
        assertFalse(askKeep.sourceIsStrictlyBetter)

        val askUpgrade = useCase.compare(betterSource, worseExisting, DuplicatePolicy.ASK_PER_CONFLICT)
        assertEquals(ConflictResolution.ASK_USER, askUpgrade.decision)
        assertTrue(askUpgrade.sourceIsStrictlyBetter)
    }

    @Test
    fun smartTranscodePolicyHandlesAlacAacHiResFlacAndOptionalFormats() {
        val aacM4a = probe(codec = "aac", container = "m4a", bitrateKbps = 192)
        val alacM4a = probe(codec = "alac", container = "m4a", sampleRateHz = 44100, bitDepth = 16)
        val hiResFlac = probe(codec = "flac", container = "flac", sampleRateHz = 96000, bitDepth = 24)
        val stdFlac = probe(codec = "flac", container = "flac", sampleRateHz = 44100, bitDepth = 16)
        val opus = probe(codec = "opus", container = "opus", bitrateKbps = 160)

        val defaults = AudioProcessingConfig()
        assertEquals(TargetAudioFormat.MP3_320_CBR, AudioTranscodePolicy.resolveTargetFormat(aacM4a, defaults))
        assertEquals(TargetAudioFormat.FLAC_16_44, AudioTranscodePolicy.resolveTargetFormat(alacM4a, defaults))
        assertEquals(TargetAudioFormat.FLAC_16_44, AudioTranscodePolicy.resolveTargetFormat(hiResFlac, defaults))
        assertEquals(TargetAudioFormat.KEEP_ORIGINAL, AudioTranscodePolicy.resolveTargetFormat(stdFlac, defaults))
        assertEquals(TargetAudioFormat.KEEP_ORIGINAL, AudioTranscodePolicy.resolveTargetFormat(opus, defaults))

        val forceMp3 = defaults.copy(forceMp3ToSaveSpace = true, downsampleHiResFlac = false)
        assertEquals(TargetAudioFormat.MP3_320_CBR, AudioTranscodePolicy.resolveTargetFormat(alacM4a, forceMp3))
        assertEquals(TargetAudioFormat.KEEP_ORIGINAL, AudioTranscodePolicy.resolveTargetFormat(hiResFlac, forceMp3))

        val convertOpus = defaults.copy(transcodeExtensions = setOf("m4a", "opus", "ogg"))
        assertEquals(TargetAudioFormat.MP3_320_CBR, AudioTranscodePolicy.resolveTargetFormat(opus, convertOpus))
    }

    @Test
    fun unknownOrMissingBitrateDoesNotTriggerBlindOverwrite() {
        val unknownM4a = probe(codec = null, container = "m4a")
        val mp3Existing = probe(codec = "mp3", container = "mp3", bitrateKbps = 192)
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(unknownM4a, mp3Existing).decision)

        val mp3NoBitrate = probe(codec = "mp3", container = "mp3", bitrateKbps = null)
        assertEquals(ConflictResolution.KEEP_EXISTING, useCase.compare(mp3NoBitrate, mp3Existing).decision)
    }

    private fun probe(
        codec: String?,
        container: String?,
        sampleRateHz: Int? = null,
        bitDepth: Int? = null,
        bitrateKbps: Int? = null
    ) = AudioProbeResult(
        uri = "content://test/${container ?: "audio"}",
        codec = codec,
        container = container,
        sampleRateHz = sampleRateHz,
        bitDepth = bitDepth,
        bitrateKbps = bitrateKbps
    )
}
