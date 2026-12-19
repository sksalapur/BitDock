package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.model.MissingTagFallback
import com.bitdock.app.domain.model.NamingConfig
import com.bitdock.app.domain.model.NamingPreset
import com.bitdock.app.domain.model.TrackMetadata
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTrackNameUseCaseTest {

    private val useCase = FormatTrackNameUseCase()

    private val sampleMetadata = TrackMetadata(
        title = "Time",
        artist = "Pink Floyd",
        album = "The Dark Side of the Moon",
        trackNumber = 4,
        year = 1973,
        playlist = "Classic Rock",
        originalFileName = "04_time.flac",
        extension = "flac"
    )

    @Test
    fun defaultPresetFormatsTitleDashArtist() {
        val result = useCase.format(sampleMetadata, NamingConfig())
        assertEquals("Time - Pink Floyd.flac", result)
    }

    @Test
    fun allBuiltInPresetsFormatCorrectly() {
        assertEquals(
            "Time - Pink Floyd.flac",
            useCase.format(sampleMetadata, NamingConfig(pattern = NamingPreset.TITLE_ARTIST.pattern))
        )
        assertEquals(
            "Pink Floyd - Time.flac",
            useCase.format(sampleMetadata, NamingConfig(pattern = NamingPreset.ARTIST_TITLE.pattern))
        )
        assertEquals(
            "04 - Time - Pink Floyd.flac",
            useCase.format(sampleMetadata, NamingConfig(pattern = NamingPreset.TRACK_TITLE_ARTIST.pattern))
        )
        assertEquals(
            "Time.flac",
            useCase.format(sampleMetadata, NamingConfig(pattern = NamingPreset.TITLE_ONLY.pattern))
        )
    }

    @Test
    fun customPatternSupportsAllTokensAndZeroPadding() {
        val config = NamingConfig(
            pattern = "{playlist} - {track} - {title} - {artist} ({album}, {year})",
            trackNumberPadding = 3
        )
        val result = useCase.format(sampleMetadata, config)
        assertEquals(
            "Classic Rock - 004 - Time - Pink Floyd (The Dark Side of the Moon, 1973).flac",
            result
        )
    }

    @Test
    fun trackNumberPaddingHandlesMultiDigitNumbers() {
        val config = NamingConfig(
            pattern = "{track} - {title}",
            trackNumberPadding = 2
        )
        assertEquals("01 - Time.flac", useCase.format(sampleMetadata.copy(trackNumber = 1), config))
        assertEquals("12 - Time.flac", useCase.format(sampleMetadata.copy(trackNumber = 12), config))
        assertEquals("105 - Time.flac", useCase.format(sampleMetadata.copy(trackNumber = 105), config))
    }

    @Test
    fun missingTagsParseFromFileNameRespectingTitleArtistOrder() {
        val untagged = TrackMetadata(
            title = null,
            artist = " ",
            originalFileName = "07 - Breathe - Pink Floyd.mp3",
            extension = "mp3"
        )
        val result = useCase.format(
            untagged,
            NamingConfig(
                pattern = "{track} - {title} - {artist}",
                fallback = MissingTagFallback.PARSE_FILENAME_THEN_ORIGINAL
            )
        )
        assertEquals("07 - Breathe - Pink Floyd.mp3", result)
    }

    @Test
    fun missingTagsParseFromFileNameRespectingArtistTitleOrder() {
        val untagged = TrackMetadata(
            originalFileName = "03 - Radiohead - Creep.flac",
            extension = "flac"
        )
        val result = useCase.format(
            untagged,
            NamingConfig(
                pattern = "{artist} - {title}",
                fallback = MissingTagFallback.PARSE_FILENAME_THEN_ORIGINAL
            )
        )
        assertEquals("Radiohead - Creep.flac", result)
    }

    @Test
    fun missingTagsKeepOriginalFileNameWhenConfigured() {
        val untagged = TrackMetadata(
            title = null,
            artist = null,
            originalFileName = "My_Live_Bootleg_01.wav",
            extension = "wav"
        )
        val result = useCase.format(
            untagged,
            NamingConfig(
                pattern = "{title} - {artist}",
                fallback = MissingTagFallback.KEEP_ORIGINAL_FILENAME
            )
        )
        assertEquals("My_Live_Bootleg_01.wav", result)
    }

    @Test
    fun missingPartialTagsCollapseDanglingSeparatorsAndBrackets() {
        val partial = TrackMetadata(
            title = "Echoes",
            artist = null,
            trackNumber = null,
            year = null,
            originalFileName = "echoes.flac",
            extension = "flac"
        )
        assertEquals(
            "Echoes.flac",
            useCase.format(partial, NamingConfig(pattern = "{track} - {title} - {artist}"))
        )
        assertEquals(
            "Echoes.flac",
            useCase.format(partial, NamingConfig(pattern = "{title} ({year})"))
        )
    }

    @Test
    fun sanitizesAllFat32IllegalCharactersAndTrailingDots() {
        val dirty = TrackMetadata(
            title = "What? *Live: \"Tokyo\" <2026> | Pt. 1/2...",
            artist = "AC/DC\\Band...",
            originalFileName = "raw.mp3",
            extension = "mp3"
        )
        val result = useCase.format(dirty, NamingConfig())
        assertEquals("What Live Tokyo 2026 Pt. 1 2 - AC DC Band.mp3", result)
    }

    @Test
    fun guardsReservedFat32DeviceNames() {
        val reserved = TrackMetadata(
            title = "CON",
            artist = null,
            originalFileName = "con.flac",
            extension = "flac"
        )
        assertEquals("CON_.flac", useCase.format(reserved, NamingConfig(pattern = "{title}")))
    }

    @Test
    fun stripsEmojisOnlyWhenEnabled() {
        val emojified = TrackMetadata(
            title = "Midnight \uD83D\uDD25 Vibes \uD83C\uDFB5",
            artist = "DJ Test \uD83C\uDFA7",
            originalFileName = "track.m4a",
            extension = "m4a"
        )
        val kept = useCase.format(emojified, NamingConfig(stripEmojis = false))
        assertEquals("Midnight \uD83D\uDD25 Vibes \uD83C\uDFB5 - DJ Test \uD83C\uDFA7.m4a", kept)

        val stripped = useCase.format(emojified, NamingConfig(stripEmojis = true))
        assertEquals("Midnight Vibes - DJ Test.m4a", stripped)
    }
}
