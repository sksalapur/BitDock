package com.bitdock.app.data.metadata

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.bitdock.app.di.UsbIoDispatcher
import com.bitdock.app.domain.model.TrackMetadata
import com.bitdock.app.domain.repository.MetadataReader
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class AndroidMetadataReader @Inject constructor(
    @ApplicationContext private val context: Context,
    @UsbIoDispatcher private val usbIoDispatcher: CoroutineDispatcher
) : MetadataReader {

    override suspend fun readMetadata(
        uri: String,
        playlistName: String,
        originalFileName: String,
        extension: String
    ): TrackMetadata = withContext(usbIoDispatcher) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, Uri.parse(uri))
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            val rawTrack = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
            val rawYear = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)

            TrackMetadata(
                title = title?.trim()?.takeIf { it.isNotEmpty() },
                artist = artist?.trim()?.takeIf { it.isNotEmpty() },
                album = album?.trim()?.takeIf { it.isNotEmpty() },
                trackNumber = parseTrackNumber(rawTrack),
                year = parseYear(rawYear),
                playlist = playlistName,
                originalFileName = originalFileName,
                extension = extension
            )
        } catch (_: Exception) {
            TrackMetadata(
                playlist = playlistName,
                originalFileName = originalFileName,
                extension = extension
            )
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun parseTrackNumber(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        val beforeSlash = raw.substringBefore('/').trim()
        return beforeSlash.toIntOrNull()?.takeIf { it > 0 }
    }

    private fun parseYear(raw: String?): Int? {
        if (raw.isNullOrBlank()) return null
        return YEAR_REGEX.find(raw)?.value?.toIntOrNull()?.takeIf { it in 1000..2999 }
    }

    companion object {
        private val YEAR_REGEX = Regex("\\b(1\\d{3}|2\\d{3})\\b")
    }
}
