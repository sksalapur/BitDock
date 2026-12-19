package com.bitdock.app.domain.model

data class TrackMetadata(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val trackNumber: Int? = null,
    val year: Int? = null,
    val playlist: String? = null,
    val originalFileName: String,
    val extension: String
)

enum class MissingTagFallback(val label: String, val description: String) {
    PARSE_FILENAME_THEN_ORIGINAL(
        label = "Parse filename, then keep original",
        description = "Attempts to extract title, artist, and track number from the filename before falling back."
    ),
    KEEP_ORIGINAL_FILENAME(
        label = "Keep original filename",
        description = "Preserves the source filename (still sanitized for FAT32) when tags are missing."
    )
}

enum class NamingPreset(val label: String, val pattern: String) {
    TITLE_ARTIST("Title - Artist", "{title} - {artist}"),
    ARTIST_TITLE("Artist - Title", "{artist} - {title}"),
    TRACK_TITLE_ARTIST("Track - Title - Artist", "{track} - {title} - {artist}"),
    TITLE_ONLY("Title", "{title}"),
    CUSTOM("Custom", "{title} - {artist}");

    companion object {
        val default: NamingPreset = TITLE_ARTIST

        fun fromPattern(pattern: String): NamingPreset {
            return entries.firstOrNull { it != CUSTOM && it.pattern == pattern } ?: CUSTOM
        }
    }
}

data class NamingConfig(
    val pattern: String = NamingPreset.default.pattern,
    val fallback: MissingTagFallback = MissingTagFallback.PARSE_FILENAME_THEN_ORIGINAL,
    val stripEmojis: Boolean = false,
    val trackNumberPadding: Int = 2
) {
    companion object {
        val SUPPORTED_TOKENS: List<String> = listOf(
            "{title}",
            "{artist}",
            "{album}",
            "{track}",
            "{year}",
            "{playlist}"
        )
    }
}
