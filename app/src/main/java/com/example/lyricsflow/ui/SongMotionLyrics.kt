package com.example.lyricsflow.ui

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.TextUnit
import com.example.lyricsflow.core.CoverColors
import com.example.lyricsflow.core.LyricFinish
import com.example.lyricsflow.core.LyricFontFamily
import com.example.lyricsflow.core.LyricLineMotion
import com.example.lyricsflow.core.LyricMotionAlignment
import com.example.lyricsflow.core.LyricMotionEasing
import com.example.lyricsflow.core.LyricMotionEffect
import com.example.lyricsflow.core.LyricMark
import com.example.lyricsflow.core.LyricPhraseEntrance
import com.example.lyricsflow.core.LyricPhraseStyle
import kotlin.math.PI
import kotlin.math.sin

internal fun LyricMotionAlignment.textAlign(): TextAlign =
    when (this) {
        LyricMotionAlignment.START -> TextAlign.Start
        LyricMotionAlignment.CENTER -> TextAlign.Center
        LyricMotionAlignment.END -> TextAlign.End
    }

private val condensedFont = FontFamily(Font(DeviceFontFamilyName("sans-serif-condensed")))
private const val MARKER_TAG = "lyricsflow.marker"
private const val CAPSULE_TAG = "lyricsflow.capsule"

private fun AnnotatedString.Builder.addMotionStyle(
    style: LyricPhraseStyle,
    start: Int,
    size: Float,
    baseColor: Color,
    ink: LyricInk,
    density: Float,
    maxSize: Float,
) = with(style) {
    val raw = color?.argb?.let { Color(it) } ?: baseColor
    val secondary = gradientEnd?.argb?.let { Color(it) }
    val accent = secondary ?: raw
    val markColor = when (mark) {
        LyricMark.MARKER -> accent.copy(alpha = .22f)
        LyricMark.CAPSULE -> accent.copy(alpha = .15f)
        else -> null
    }
    val background = ink.background.takeIf { it.isSpecified }
        ?: if (CoverColors.luminance(baseColor.toArgb()) > .5) Color.Black else Color.White
    val textBackground = markColor?.compositeOver(background) ?: background
    val backgroundArgb = background.toArgb()
    val inkArgb = (ink.color.takeIf { it.isSpecified } ?: baseColor).toArgb()
    val inkIsLight = CoverColors.luminance(inkArgb) > CoverColors.luminance(backgroundArgb)
    val preferredExtreme = if (inkIsLight) Color.White else Color.Black
    val lightText = if (CoverColors.contrast(preferredExtreme.toArgb(), backgroundArgb) >= 4.5) inkIsLight else !inkIsLight
    val markedArgb = textBackground.toArgb()
    // A mark may change contrast locally. The foreground direction stays the same for the whole phrase group.
    val contrastBackground = if ((CoverColors.luminance(markedArgb) > CoverColors.luminance(backgroundArgb)) == lightText)
        markedArgb else backgroundArgb
    fun readable(color: Color): Color = Color(CoverColors.readableInDirection(color.toArgb(), contrastBackground, lightText))
    val fill = readable(raw)
    val gradientStop = when {
        gradientEnd != null -> secondary?.let(::readable)
        gradient == true -> readable(lerp(fill, background, .16f))
        else -> null
    }
    val width = widthScale?.coerceIn(.90f, 1.12f) ?: when (family) {
        LyricFontFamily.CONDENSED -> .90f
        LyricFontFamily.WIDE -> 1.12f
        else -> null
    }
    val shadow = when (finish) {
        LyricFinish.GLOW -> Shadow(accent.copy(alpha = .38f), blurRadius = 4.5f * density)
        LyricFinish.ECHO -> Shadow(accent.copy(alpha = .4f), Offset(1.5f * density, 1.1f * density), .8f * density)
        else -> null
    }
    val span = SpanStyle(
        color = fill,
        fontSize = sizeScale?.let { (size * it.coerceIn(.85f, 1.34f)).coerceAtMost(maxSize).sp } ?: TextUnit.Unspecified,
        fontFamily = when (family) {
            LyricFontFamily.SANS_SERIF, LyricFontFamily.WIDE -> FontFamily.SansSerif
            LyricFontFamily.SERIF -> FontFamily.Serif
            LyricFontFamily.MONOSPACE -> FontFamily.Monospace
            LyricFontFamily.CURSIVE -> FontFamily.Cursive
            LyricFontFamily.CONDENSED -> condensedFont
            null -> null
        },
        fontWeight = weight?.let { FontWeight(it.coerceIn(380, 820)) },
        fontStyle = italic?.let { if (it) FontStyle.Italic else FontStyle.Normal },
        letterSpacing = trackingEm?.coerceIn(-.015f, .055f)?.em ?: TextUnit.Unspecified,
        textGeometricTransform = width?.let { TextGeometricTransform(scaleX = it) },
        textDecoration = underline?.let { if (it) TextDecoration.Underline else TextDecoration.None },
        shadow = shadow,
    )
    val paint = if (gradientStop == null) span else {
        val stops = listOf(fill, readable(lerp(fill, gradientStop, .5f)), gradientStop)
        span.copy(brush = if (gradientEnd != null) Brush.linearGradient(stops) else Brush.verticalGradient(stops))
    }
    addStyle(paint, start, length)
    if (markColor != null) {
        val tag = if (mark == LyricMark.MARKER) MARKER_TAG else CAPSULE_TAG
        addStringAnnotation(tag, markColor.toArgb().toString(), start, length)
    }
}

internal fun motionStyledText(
    text: String,
    motion: LyricLineMotion,
    size: Float,
    color: Color,
    ink: LyricInk,
    density: Float,
    maxSize: Float = Float.POSITIVE_INFINITY,
    visualBreaks: Boolean = false,
): AnnotatedString = buildAnnotatedString {
    motion.phrases.forEach { part ->
        if (visualBreaks && part.newRow) append('\n')
        val start = length
        append(text, part.start, part.end)
        addMotionStyle(part.style, start, size, color, ink, density, maxSize)
    }
}

private data class LyricMarkRect(val bounds: Rect, val tint: Color, val radius: Float)

internal fun Modifier.drawLyricMarks(text: AnnotatedString, layout: () -> TextLayoutResult?): Modifier {
    val marks = text.getStringAnnotations(0, text.length).filter { it.tag == MARKER_TAG || it.tag == CAPSULE_TAG }
    if (marks.isEmpty()) return this
    return drawWithCache {
        val paragraph = layout()?.takeIf { it.layoutInput.text == text }
        val shapes = buildList {
            if (paragraph != null) for (mark in marks) {
                if (mark.start >= mark.end) continue
                val tint = Color(mark.item.toInt())
                val marker = mark.tag == MARKER_TAG
                for (line in paragraph.getLineForOffset(mark.start)..paragraph.getLineForOffset(mark.end - 1)) {
                    val start = maxOf(mark.start, paragraph.getLineStart(line))
                    val end = minOf(mark.end, paragraph.getLineEnd(line, visibleEnd = true))
                    if (start >= end) continue
                    val textBounds = paragraph.getPathForRange(start, end).getBounds()
                    val height = textBounds.height
                    if (height <= 0f || textBounds.width <= 0f) continue
                    val bounds = if (marker) {
                        val thickness = (height * .10f).coerceAtMost(3.5.dp.toPx())
                        val top = (paragraph.getLineBaseline(line) + 1.dp.toPx()).coerceIn(textBounds.top, textBounds.bottom - thickness)
                        Rect(textBounds.left, top, textBounds.right, top + thickness)
                    } else {
                        Rect(textBounds.left - 2.dp.toPx(), textBounds.top + height * .08f,
                            textBounds.right + 2.dp.toPx(), textBounds.bottom - height * .08f)
                    }
                    add(LyricMarkRect(bounds, tint, if (marker) 3.dp.toPx() else height * .25f))
                }
            }
        }
        onDrawBehind {
            shapes.forEach { shape ->
                drawRoundRect(shape.tint, shape.bounds.topLeft, Size(shape.bounds.width, shape.bounds.height),
                    CornerRadius(shape.radius))
            }
        }
    }
}

private val easeOut = CubicBezierEasing(0f, 0f, .58f, 1f)
private val easeInOut = CubicBezierEasing(.42f, 0f, .58f, 1f)

private fun LyricMotionEffect.fraction(elapsed: Long): Float {
    val fraction = (elapsed.toFloat() / durationMs).coerceIn(0f, 1f)
    return when (easing) {
        LyricMotionEasing.LINEAR -> fraction
        LyricMotionEasing.EASE_OUT -> easeOut.transform(fraction)
        LyricMotionEasing.EASE_IN_OUT -> easeInOut.transform(fraction)
    }
}

internal fun Modifier.lyricEntrance(effects: List<LyricMotionEffect>, elapsed: (() -> Long)?): Modifier {
    if (elapsed == null || effects.isEmpty()) return this
    return graphicsLayer {
        var x = 0f
        var y = 0f
        var opacity = 1f
        var scale = 1f
        var horizontalScale = 1f
        var angle = 0f
        val time = elapsed()
        for (effect in effects) {
            if (time >= effect.durationMs) continue
            val fraction = effect.fraction(time)
            val remain = (1 - fraction) * effect.strength
            when (effect.type) {
                LyricPhraseEntrance.FADE -> opacity *= 1 - .18f * remain
                LyricPhraseEntrance.RISE -> y += 8.dp.toPx() * remain
                LyricPhraseEntrance.SLIDE -> x -= 9.dp.toPx() * remain
                LyricPhraseEntrance.BLOOM -> scale *= 1 - .06f * remain + .06f * effect.strength * sin(PI * fraction).toFloat()
                LyricPhraseEntrance.SWAY -> {
                    angle = -3f * remain + 1.5f * effect.strength * sin(PI * fraction).toFloat()
                    y += 3.dp.toPx() * remain
                }
                LyricPhraseEntrance.SETTLE -> {
                    scale *= 1 + .09f * remain
                    opacity *= 1 - .1f * remain
                    y -= 4.dp.toPx() * remain
                }
                LyricPhraseEntrance.REVEAL -> {
                    horizontalScale = 1 - .06f * remain
                    opacity *= 1 - .12f * remain
                }
                LyricPhraseEntrance.WIPE_UP -> {
                    y += 6.dp.toPx() * remain
                    opacity *= 1 - .12f * remain
                }
            }
        }
        translationX = x
        translationY = y.coerceIn(-10.dp.toPx(), 10.dp.toPx())
        alpha = opacity.coerceAtLeast(.81f)
        rotationZ = angle
        scaleX = (scale * horizontalScale).coerceIn(.94f, 1.10f)
        scaleY = scale.coerceIn(.94f, 1.10f)
    }
}

@Composable
internal fun SongMotionLyric(
    text: String,
    motion: LyricLineMotion,
    size: Float,
    color: Color,
    font: FontFamily,
    weight: FontWeight,
    current: Boolean,
    elapsed: (() -> Long)?,
) {
    val ink = LocalLyricInk.current
    val density = LocalDensity.current.density
    val phraseSpacing = if (text.any { it in '\u3040'..'\u9fff' }) 2.dp else 5.dp
    val rows = remember(motion) {
        val split = motion.phrases.indexOfFirst { it.newRow }
        if (split <= 0) listOf(motion.phrases)
        else listOf(motion.phrases.take(split), motion.phrases.drop(split))
    }
    val alignment = when (motion.alignment) {
        LyricMotionAlignment.START -> Alignment.Start
        LyricMotionAlignment.CENTER -> Alignment.CenterHorizontally
        LyricMotionAlignment.END -> Alignment.End
    }
    Column(
        Modifier.fillMaxWidth()
            .testTag(if (current) "song-motion-current" else "song-motion-line")
            .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        rows.forEach { row ->
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(phraseSpacing, alignment),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                itemVerticalAlignment = Alignment.Bottom,
            ) {
                row.forEach { part ->
                    val words = text.substring(part.start, part.end).trim()
                    if (words.isNotEmpty()) {
                        val styled = remember(words, part.style, size, color, ink, density) {
                            buildAnnotatedString {
                                append(words)
                                addMotionStyle(part.style, 0, size, color, ink, density, Float.POSITIVE_INFINITY)
                            }
                        }
                        LyricText(
                            styled,
                            modifier = Modifier.alignByBaseline().lyricEntrance(part.onEnter, elapsed),
                            fontSize = size.sp,
                            fontFamily = font,
                            fontWeight = weight,
                            color = color,
                            fillWidth = false,
                            outline = part.style.outline == true,
                        )
                    }
                }
            }
        }
    }
}
