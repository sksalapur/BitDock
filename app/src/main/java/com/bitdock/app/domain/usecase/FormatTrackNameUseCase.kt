package com.bitdock.app.domain.usecase

import com.bitdock.app.domain.model.MissingTagFallback
import com.bitdock.app.domain.model.NamingConfig
import com.bitdock.app.domain.model.NamingPreset
import com.bitdock.app.domain.model.TrackMetadata
import java.util.Locale

/**
 * Formats audio track filenames according to the user's template, tag fallback rules,
 * FAT32 character safety rules, and optional emoji stripping.
 */
class FormatTrackNameUseCase {

    fun format(
        metadata: TrackMetadata,
        config: NamingConfig = NamingConfig()
    ): String {
        val cleanExtension = normalizeExtension(metadata.extension, metadata.originalFileName)
        val originalStem = extractBaseName(metadata.originalFileName)
            .let { sanitizeSegment(it, config.stripEmojis) }
            .ifBlank { DEFAULT_FALLBACK_STEM }

        val rawTitle = metadata.title?.trim()?.takeIf { it.isNotEmpty() }
        val rawArtist = metadata.artist?.trim()?.takeIf { it.isNotEmpty() }
        val rawAlbum = metadata.album?.trim()?.takeIf { it.isNotEmpty() }
        val rawPlaylist = metadata.playlist?.trim()?.takeIf { it.isNotEmpty() }
        val rawTrack = metadata.trackNumber?.takeIf { it > 0 }
        val rawYear = metadata.year?.takeIf { it > 0 }

        val effectivePattern = config.pattern.ifBlank { NamingPreset.default.pattern }

        val resolvedTitle: String?
        val resolvedArtist: String?
        val resolvedTrack: Int?

        if (rawTitle == null) {
            if (config.fallback == MissingTagFallback.KEEP_ORIGINAL_FILENAME) {
                return buildFinalFileName(originalStem, cleanExtension)
            }
            val parsed = parseFromFileName(
                baseName = extractBaseName(metadata.originalFileName),
                pattern = effectivePattern
            )
            resolvedTitle = parsed.title ?: originalStem
            resolvedArtist = rawArtist ?: parsed.artist
            resolvedTrack = rawTrack ?: parsed.trackNumber
        } else {
            resolvedTitle = rawTitle
            resolvedArtist = rawArtist
            resolvedTrack = rawTrack
        }

        val paddedTrack = resolvedTrack?.let {
            it.toString().padStart(config.trackNumberPadding.coerceIn(1, 4), '0')
        }
        val yearText = rawYear?.toString()

        val values = mapOf(
            "title" to sanitizeTokenValue(resolvedTitle, config.stripEmojis),
            "artist" to sanitizeTokenValue(resolvedArtist, config.stripEmojis),
            "album" to sanitizeTokenValue(rawAlbum, config.stripEmojis),
            "track" to paddedTrack?.let { sanitizeTokenValue(it, false) },
            "year" to yearText,
            "playlist" to sanitizeTokenValue(rawPlaylist, config.stripEmojis)
        )

        val substituted = substituteTokens(effectivePattern, values)
        val cleanedStem = cleanupEmptyTokenArtifacts(substituted)
            .let { sanitizeSegment(it, config.stripEmojis) }
            .ifBlank { originalStem }

        return buildFinalFileName(cleanedStem, cleanExtension)
    }

    fun preview(config: NamingConfig): String {
        val sample = TrackMetadata(
            title = "Time",
            artist = "Pink Floyd",
            album = "The Dark Side of the Moon",
            trackNumber = 4,
            year = 1973,
            playlist = "Classic Rock",
            originalFileName = "04 - Time - Pink Floyd.flac",
            extension = "flac"
        )
        return format(sample, config)
    }

    private fun substituteTokens(
        pattern: String,
        values: Map<String, String?>
    ): String {
        return TOKEN_REGEX.replace(pattern) { match ->
            val key = match.groupValues[1].lowercase(Locale.ROOT)
            if (!values.containsKey(key)) {
                match.value
            } else {
                values[key]?.takeIf { it.isNotBlank() } ?: EMPTY_TOKEN_SENTINEL
            }
        }
    }

    private fun cleanupEmptyTokenArtifacts(input: String): String {
        var result = input

        // Drop parentheses/brackets that held only empty tokens.
        result = EMPTY_BRACKET_REGEX.replace(result, "")

        // Collapse sentinel + surrounding separator pairs repeatedly until stable.
        var previous: String
        do {
            previous = result
            result = LEADING_EMPTY_WITH_SEP_REGEX.replace(result, "")
            result = TRAILING_EMPTY_WITH_SEP_REGEX.replace(result, "")
            result = MIDDLE_EMPTY_LEFT_SEP_REGEX.replace(result, "$1")
            result = result.replace(EMPTY_TOKEN_SENTINEL, "")
        } while (result != previous)

        result = EMPTY_BRACKET_REGEX.replace(result, "")
        result = REPEATED_SPACED_DASH_REGEX.replace(result, " - ")
        result = result.trim()
        result = LEADING_ORPHAN_SEP_REGEX.replace(result, "")
        result = TRAILING_ORPHAN_SEP_REGEX.replace(result, "")
        return result.trim()
    }

    private data class ParsedFileName(
        val trackNumber: Int?,
        val title: String?,
        val artist: String?
    )

    private fun parseFromFileName(baseName: String, pattern: String): ParsedFileName {
        val trimmed = baseName.trim()
        if (trimmed.isEmpty()) return ParsedFileName(null, null, null)

        var remaining = trimmed
        var trackNumber: Int? = null

        val leadingTrackMatch = LEADING_TRACK_REGEX.find(remaining)
        if (leadingTrackMatch != null) {
            trackNumber = leadingTrackMatch.groupValues[1].toIntOrNull()
            remaining = leadingTrackMatch.groupValues[2].trim()
        }

        val parts = remaining.split(" - ").map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) {
            return ParsedFileName(trackNumber, trimmed, null)
        }

        if (parts.size == 1) {
            return ParsedFileName(trackNumber, parts[0], null)
        }

        val workingParts = if (trackNumber == null && parts.size >= 3 && parts[0].all { it.isDigit() }) {
            trackNumber = parts[0].toIntOrNull()
            parts.drop(1)
        } else {
            parts
        }

        val artistIndex = pattern.lowercase(Locale.ROOT).indexOf("{artist}")
        val titleIndex = pattern.lowercase(Locale.ROOT).indexOf("{title}")
        val artistFirst = artistIndex >= 0 && titleIndex >= 0 && artistIndex < titleIndex

        return if (workingParts.size >= 2) {
            if (artistFirst) {
                ParsedFileName(
                    trackNumber = trackNumber,
                    title = workingParts.drop(1).joinToString(" - "),
                    artist = workingParts[0]
                )
            } else {
                ParsedFileName(
                    trackNumber = trackNumber,
                    title = workingParts[0],
                    artist = workingParts.drop(1).joinToString(" - ")
                )
            }
        } else {
            ParsedFileName(trackNumber, workingParts[0], null)
        }
    }

    private fun sanitizeTokenValue(value: String?, stripEmojis: Boolean): String? {
        if (value.isNullOrBlank()) return null
        val cleaned = sanitizeSegment(value, stripEmojis)
        return cleaned.takeIf { it.isNotBlank() }
    }

    internal fun sanitizeSegment(raw: String, stripEmojis: Boolean): String {
        val withoutEmojis = if (stripEmojis) stripEmojiCodePoints(raw) else raw
        val builder = StringBuilder(withoutEmojis.length)
        for (ch in withoutEmojis) {
            when {
                ch.code in 0x00..0x1F || ch.code == 0x7F -> continue
                ch == ':' || ch == '/' || ch == '\\' -> builder.append(' ')
                ch in STRIPPED_FAT32_CHARS -> continue
                else -> builder.append(ch)
            }
        }

        val collapsed = MULTI_SPACE_REGEX.replace(builder.toString(), " ")
            .trim()
            .trimEnd('.', ' ')

        return if (collapsed.uppercase(Locale.ROOT) in RESERVED_FAT32_NAMES) {
            "${collapsed}_"
        } else {
            collapsed
        }
    }

    private fun stripEmojiCodePoints(input: String): String {
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val codePoint = input.codePointAt(i)
            val charCount = Character.charCount(codePoint)
            if (!isEmojiOrModifier(codePoint)) {
                out.append(input, i, i + charCount)
            }
            i += charCount
        }
        return out.toString()
    }

    private fun isEmojiOrModifier(cp: Int): Boolean {
        return cp in 0x1F000..0x1FAFF || // Emoticons, pictographs, transport, symbols, flags
            cp in 0x2600..0x27BF ||       // Misc symbols & dingbats
            cp in 0x2300..0x23FF ||       // Misc technical (e.g. hourglass, watch)
            cp in 0x2B00..0x2BFF ||       // Misc symbols and arrows
            cp in 0xFE00..0xFE0F ||       // Variation selectors
            cp in 0xE0020..0xE007F ||     // Tag characters (regional subflags)
            cp in 0x2194..0x21AA ||
            cp in 0x25AA..0x25AB ||
            cp in 0x25FB..0x25FE ||
            cp == 0x200D ||               // Zero-width joiner
            cp == 0x20E3 ||               // Combining enclosing keycap
            cp == 0x203C ||
            cp == 0x2049 ||
            cp == 0x2139 ||
            cp == 0x24C2 ||
            cp == 0x25B6 ||
            cp == 0x25C0 ||
            cp == 0x2934 ||
            cp == 0x2935 ||
            cp == 0x3030 ||
            cp == 0x303D ||
            cp == 0x3297 ||
            cp == 0x3299
    }

    private fun extractBaseName(fileName: String): String {
        val clean = fileName.trim()
        val dotIndex = clean.lastIndexOf('.')
        return if (dotIndex > 0) clean.substring(0, dotIndex) else clean
    }

    private fun normalizeExtension(extension: String, originalFileName: String): String {
        val candidate = extension.trim().trimStart('.')
            .ifBlank { originalFileName.substringAfterLast('.', missingDelimiterValue = "") }
            .filter { it.isLetterOrDigit() }
            .lowercase(Locale.ROOT)
        return candidate
    }

    private fun buildFinalFileName(stem: String, extension: String): String {
        val suffix = if (extension.isNotBlank()) ".$extension" else ""
        val maxStemLength = (MAX_FILENAME_LENGTH - suffix.length).coerceAtLeast(1)
        val safeStem = if (stem.length > maxStemLength) {
            stem.substring(0, maxStemLength).trimEnd('.', ' ').ifBlank { DEFAULT_FALLBACK_STEM }
        } else {
            stem
        }
        return "$safeStem$suffix"
    }

    companion object {
        private const val EMPTY_TOKEN_SENTINEL = "\u0000"
        private const val DEFAULT_FALLBACK_STEM = "Unknown Track"
        private const val MAX_FILENAME_LENGTH = 240

        private val STRIPPED_FAT32_CHARS = setOf('?', '*', '"', '<', '>', '|')
        private val TOKEN_REGEX = Regex("\\{([a-zA-Z]+)\\}")
        private val MULTI_SPACE_REGEX = Regex("\\s{2,}")
        private val LEADING_TRACK_REGEX = Regex("^(\\d{1,3})\\s*[-._)]\\s*(.+)$")
        private val EMPTY_BRACKET_REGEX = Regex("\\(\\s*\u0000\\s*\\)|\\[\\s*\u0000\\s*\\]|\\(\\s*\\)|\\[\\s*\\]")
        private val LEADING_EMPTY_WITH_SEP_REGEX = Regex("^\\s*\u0000\\s*(?:[-–—_,;]+\\s*)?")
        private val TRAILING_EMPTY_WITH_SEP_REGEX = Regex("(?:\\s*[-–—_,;]+)?\\s*\u0000\\s*$")
        private val MIDDLE_EMPTY_LEFT_SEP_REGEX = Regex("(\\s*[-–—_,;]+\\s*)\u0000\\s*[-–—_,;]+\\s*")
        private val REPEATED_SPACED_DASH_REGEX = Regex("(?:\\s+-){2,}\\s+")
        private val LEADING_ORPHAN_SEP_REGEX = Regex("^(?:[-–—_,;]+\\s*)+")
        private val TRAILING_ORPHAN_SEP_REGEX = Regex("(?:\\s*[-–—_,;]+)+$")

        private val RESERVED_FAT32_NAMES = buildSet {
            add("CON")
            add("PRN")
            add("AUX")
            add("NUL")
            for (i in 1..9) {
                add("COM$i")
                add("LPT$i")
            }
        }
    }
}
