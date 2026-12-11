package com.example.lyricsflow.playback

import android.media.MediaMetadata
import com.example.lyricsflow.core.SongMotionNotes
import com.example.lyricsflow.core.Track

/** Preserve the highest-quality cover across transient metadata gaps for the same recording. */
internal class ArtworkMemory {
    private var key: String? = null
    private var image: android.graphics.Bitmap? = null

    fun select(trackKey: String, candidate: android.graphics.Bitmap?): android.graphics.Bitmap? {
        val previous = image?.takeIf(ArtworkQuality::usable)
        val next = candidate?.takeIf(ArtworkQuality::usable)
        image =
            if (key != trackKey) next
            else if (
                next != null &&
                    (previous == null ||
                        next.width.toLong() * next.height >=
                            previous.width.toLong() * previous.height)
            )
                next
            else previous
        key = trackKey
        return image
    }

    fun clear() {
        key = null
        image = null
    }
}

/** QQ's Bluetooth lyric mode replaces TITLE/ARTIST but keeps stable UCAR song metadata. */
object PlayerMetadata {
    fun artworkUris(metadata: MediaMetadata?): List<String> =
        listOf(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, MediaMetadata.METADATA_KEY_ART_URI,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI)
            .mapNotNull { key -> runCatching { metadata?.getString(key)?.trim()?.takeIf { it.isNotEmpty() } }.getOrNull() }
            .distinct()

    fun artwork(metadata: MediaMetadata?): android.graphics.Bitmap? =
        listOf(
                MediaMetadata.METADATA_KEY_ART,
                MediaMetadata.METADATA_KEY_ALBUM_ART,
                MediaMetadata.METADATA_KEY_DISPLAY_ICON,
            )
            .mapNotNull { metadata?.getBitmap(it)?.takeIf(ArtworkQuality::usable) }
            .maxByOrNull { it.width.toLong() * it.height }

    fun track(packageName: String, metadata: MediaMetadata?): Track? {
        metadata ?: return null
        fun text(key: String) = metadata.getString(key).orEmpty().trim()
        val qqTitle =
            if (packageName == "com.tencent.qqmusic") text("ucar.media.metadata.UCAR_TITLE") else ""
        val title =
            qqTitle
                .ifBlank { text(MediaMetadata.METADATA_KEY_TITLE) }
                .ifBlank { text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) }
        if (title.isBlank()) return null
        val artist =
            if (qqTitle.isNotBlank())
                text("ucar.media.metadata.UCAR_ARTIST")
                    .ifBlank { text(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) }
                    .ifBlank { text(MediaMetadata.METADATA_KEY_ARTIST) }
            else text(MediaMetadata.METADATA_KEY_ARTIST)
        val album = text(MediaMetadata.METADATA_KEY_ALBUM)
        val description = text(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION)
        return Track(
            title,
            artist,
            album,
            metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
            genre = text(MediaMetadata.METADATA_KEY_GENRE).take(SongMotionNotes.GENRE_LIMIT),
            description = description.takeUnless { it == title || it == artist || it == album }
                .orEmpty().take(SongMotionNotes.BACKGROUND_LIMIT),
        )
    }
}
