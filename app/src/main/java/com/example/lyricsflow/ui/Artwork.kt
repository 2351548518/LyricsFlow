package com.example.lyricsflow.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.lyricsflow.core.ScreenState
import com.example.lyricsflow.core.ThemeSpec
import java.io.File
import java.lang.ref.WeakReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object CustomBackgroundCache {
    private var revision = -1
    private var modified = -1L
    private var size = -1L
    private var bitmap = WeakReference<Bitmap>(null)

    @Synchronized
    fun getOrLoad(file: File, imageRevision: Int): Bitmap? {
        if (!file.exists()) {
            bitmap.clear()
            return null
        }
        val m = file.lastModified()
        val s = file.length()
        val cached = bitmap.get()?.takeUnless { it.isRecycled }
        if (cached != null && revision == imageRevision && modified == m && size == s) return cached
        return BitmapFactory.decodeFile(file.path)?.also {
            revision = imageRevision
            modified = m
            size = s
            bitmap = WeakReference(it)
        }
    }
}

@Composable
fun SongArt(
    s: ScreenState,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val art = s.playback.artwork
    if (art != null)
        Image(
            art.asImageBitmap(),
            "专辑封面",
            modifier,
            contentScale = contentScale,
            filterQuality = FilterQuality.High,
        )
    else LandscapeCover(modifier)
}

@Composable
fun LyricBackground(
    s: ScreenState,
    bleed: Dp = 0.dp,
    motionLegibility: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val custom by
        produceState<Bitmap?>(null, s.prefs.background, s.imageRevision) {
            value =
                if (s.prefs.background == "custom")
                    withContext(Dispatchers.IO) {
                        CustomBackgroundCache.getOrLoad(File(context.filesDir, "background.jpg"), s.imageRevision)
                    }
                else null
        }
    val theme =
        remember(s.styleRaw) { s.styleRaw.takeIf { it.isNotBlank() }?.let { ThemeSpec.from(it) } }
    val type =
        if (s.prefs.background == "color" && theme?.backgroundType == "cover") "cover"
        else s.prefs.background
    val customAverage = rememberCoverAverage(custom)
    val average =
        when (type) {
            "cover" -> LocalCoverAverage.current.takeIf { s.playback.artwork != null }
            "mesh" -> LocalCoverAverage.current
            "custom" -> customAverage
            else -> null
        }
    val dark =
        when (s.prefs.dark) {
            "dark" -> true
            "light" -> false
            else -> isSystemInDarkTheme()
        }
    val meshPalette = remember(average, dark) { flowPalette(4, average, dark) }
    val ink =
        if (type == "mesh") LyricInk(meshPalette.ink, Color.Transparent, background = meshPalette.background)
        else
            average?.let { coverInk(it) }
                ?: LyricInk(
                    MaterialTheme.colorScheme.onSurface,
                    Color.Transparent,
                    background = theme?.backgroundColor?.let { Color(it) } ?: MaterialTheme.colorScheme.background,
                )
    val scrim = if (motionLegibility && ink.overImage) ink.scrim.copy(alpha = .28f) else Color.Transparent
    val readingInk = if (scrim.alpha > 0f) ink.copy(background = scrim.compositeOver(ink.background)) else ink
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize()
                .layout { measurable, constraints ->
                    val inset = bleed.roundToPx()
                    val width = constraints.maxWidth + inset * 2
                    val layer =
                        measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                    layout(constraints.maxWidth, layer.height) { layer.place(-inset, 0) }
                }
                .testTag("lyric-art-layer")
                .then(
                    if (type == "cover" || type == "custom") Modifier.artworkFeather() else Modifier
                )
        ) {
            if (theme?.backgroundColor != null && average == null)
                Box(Modifier.fillMaxSize().background(Color(theme.backgroundColor)))
            when (type) {
                "mesh" ->
                    if (s.prefs.palette != 4 || !s.prefs.coverMesh)
                        CoverMesh(
                            meshPalette,
                            LocalMeshSwatches.current,
                            s.playback.playing && s.prefs.coverMesh,
                            s.prefs.reduced,
                        )
                "cover" ->
                    s.playback.artwork?.let {
                        FeatheredArtwork(it, s.prefs.coverBlur, s.playback.track?.key.orEmpty())
                    }
                "custom" ->
                    custom?.let {
                        FeatheredArtwork(it, s.prefs.coverBlur, "custom:${s.imageRevision}")
                    }
            }
            if (scrim.alpha > 0f) {
                val fade = remember(scrim) {
                    val clear = scrim.copy(alpha = 0f)
                    Brush.verticalGradient(0f to clear, .13f to scrim, .87f to scrim, 1f to clear)
                }
                Box(Modifier.matchParentSize().background(fade))
            }
        }
        // Lyrics are outside both image masks and blur layers; their opacity stays unchanged.
        CompositionLocalProvider(LocalLyricInk provides readingInk, content = content)
    }
}
