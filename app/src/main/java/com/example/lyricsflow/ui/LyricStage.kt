@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.lyricsflow.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.*
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.example.lyricsflow.BuildConfig
import com.example.lyricsflow.core.*
import com.example.lyricsflow.data.*
import com.example.lyricsflow.overlay.LyricsOverlayService
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject


private data class OutlineCacheKey(
    val text: AnnotatedString,
    val style: TextStyle,
    val placeholders: List<AnnotatedString.Range<Placeholder>>,
    val overflow: TextOverflow,
    val softWrap: Boolean,
    val maxLines: Int,
    val constraints: Constraints,
    val layoutDirection: LayoutDirection,
    val density: Density,
    val fontFamilyResolver: FontFamily.Resolver,
)

@Composable
internal fun LyricText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = TextUnit.Unspecified,
    lineHeight: TextUnit = TextUnit.Unspecified,
    fontFamily: FontFamily? = null,
    fontWeight: FontWeight? = null,
    color: Color = Color.Unspecified,
    textAlign: TextAlign = TextAlign.Start,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    style: TextStyle = LocalTextStyle.current,
    fillWidth: Boolean = true,
    outline: Boolean = false,
) {
    val ink = LocalLyricInk.current
    val resolved =
        style.merge(
            TextStyle(
                color = color,
                fontSize = fontSize,
                lineHeight = lineHeight,
                fontFamily = fontFamily,
                fontWeight = fontWeight,
                textAlign = textAlign,
            )
        )
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val needsOutline = ink.overImage || outline
    val edgeColor = if (ink.scrim.alpha > 0f || !ink.background.isSpecified) ink.scrim else ink.background
    val strokeColor = edgeColor.copy(alpha = .94f)
    // Strip paint-only attributes before comparing so word-by-word color ticks reuse the same stroke layout.
    val outlineSpans = if (needsOutline && text.spanStyles.any { it.item.color.isSpecified || it.item.brush != null || it.item.shadow != null }) {
        text.spanStyles.map { span ->
            span.copy(item = span.item.copy(color = strokeColor, background = Color.Unspecified,
                shadow = null, drawStyle = null, textDecoration = null))
        }
    } else null
    val outlineText = remember(text.text, text.paragraphStyles, outlineSpans) {
        // An unspecified color can retain an existing brush. Give each stroke span a solid foreground.
        outlineSpans?.let { AnnotatedString(text.text, it, text.paragraphStyles) }
    }
    val outlineMeasurer = if (outlineText != null) rememberTextMeasurer(cacheSize = 1) else null
    val cachedStroke = remember { arrayOfNulls<Pair<OutlineCacheKey, TextLayoutResult>>(1) }
    val width = with(LocalDensity.current) {
        (if (outline) 2.4.dp else if (outlineText != null) 1.8.dp else 1.2.dp).toPx()
    }
    val textModifier = if (fillWidth) modifier.fillMaxWidth() else modifier
    val outlineModifier = if (!needsOutline) Modifier else Modifier.drawWithCache {
        val fill = layout?.takeIf { it.layoutInput.text == text }
        val stroke = if (fill != null && outlineText != null && outlineMeasurer != null) {
            val input = fill.layoutInput
            val key = OutlineCacheKey(
                outlineText, input.style, input.placeholders, input.overflow,
                input.softWrap, input.maxLines, input.constraints, input.layoutDirection,
                input.density, input.fontFamilyResolver,
            )
            cachedStroke[0]?.takeIf { it.first == key }?.second ?: outlineMeasurer.measure(
                outlineText, style = input.style, placeholders = input.placeholders,
                overflow = input.overflow, softWrap = input.softWrap, maxLines = input.maxLines,
                constraints = input.constraints, layoutDirection = input.layoutDirection, density = input.density,
                fontFamilyResolver = input.fontFamilyResolver,
            ).also { cachedStroke[0] = key to it }
        } else fill
        onDrawWithContent {
            if (stroke != null) drawText(stroke, color = strokeColor,
                shadow = Shadow.None, drawStyle = Stroke(width = width))
            drawContent()
        }
    }
    Text(
        text,
        textModifier.drawLyricMarks(text) { layout }.then(outlineModifier),
        style = resolved,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = { layout = it },
    )
}

/** Pack semantic units without separating their three corresponding text fragments. */

@Composable
private fun AlignedLyric(
    parts: List<LyricAlignment>, original: AnnotatedString,
    textSize: Float, translationSize: Float, romanSize: Float,
    font: FontFamily, weight: FontWeight, color: Color, romanColor: Color,
    translationColor: Color, showTranslation: Boolean, align: TextAlign,
    motion: LyricLineMotion?, elapsed: (() -> Long)?,
) {
    val breakCell = remember(parts, motion) {
        val breakOffset = motion?.phrases?.firstOrNull { it.newRow }?.start
        if (breakOffset == null) -1
        else parts.runningFold(0) { offset, part -> offset + part.text.length }.indexOfFirst { it >= breakOffset }
    }
    Layout(modifier = Modifier.fillMaxWidth().testTag("aligned-lyric"), content = {
        var offset = 0
        parts.forEach { part ->
            val animated = motion?.phrases?.firstOrNull { offset in it.start until it.end }
            LyricText(AnnotatedString(part.romanization), fontSize = romanSize.sp,
                lineHeight = (romanSize * 1.3f).sp, fontFamily = font, color = romanColor,
                textAlign = TextAlign.Center)
            LyricText(original.subSequence(offset, offset + part.text.length),
                modifier = if (animated != null) Modifier.lyricEntrance(animated.onEnter, elapsed) else Modifier,
                fontSize = textSize.sp,
                lineHeight = if (animated == null) (textSize * 1.22f).sp else TextUnit.Unspecified,
                fontFamily = font, fontWeight = weight,
                color = color, textAlign = TextAlign.Center, outline = animated?.style?.outline == true)
            LyricText(AnnotatedString(if (showTranslation) part.translation else ""),
                fontSize = translationSize.sp, lineHeight = (translationSize * 1.4f).sp,
                fontFamily = font, color = translationColor, textAlign = TextAlign.Center)
            offset += part.text.length
        }
    }) { measurables, constraints ->
        val gap = 4.dp.roundToPx()
        val unitGap = 3.dp.roundToPx()
        val maxWidth = constraints.maxWidth.coerceAtLeast(1)
        val cells = measurables.chunked(3).map { texts ->
            val width = texts.maxOf { it.maxIntrinsicWidth(Int.MAX_VALUE) }.coerceIn(1, maxWidth)
            texts.map { it.measure(Constraints(minWidth = width, maxWidth = width)) }
        }
        val rows = mutableListOf<MutableList<Int>>()
        var used = 0
        cells.indices.forEach { i ->
            val width = cells[i][0].width
            if (rows.isEmpty() || i == breakCell || used + unitGap + width > maxWidth) {
                rows.add(mutableListOf()); used = 0
            }
            if (rows.last().isNotEmpty()) used += unitGap
            rows.last().add(i); used += width
        }
        val heights = rows.map { row ->
            intArrayOf(row.maxOf { cells[it][0].height }, row.maxOf { cells[it][1].height },
                if (showTranslation) row.maxOf { cells[it][2].height } else 0)
        }
        val height = heights.sumOf { it.sum() + gap + if (showTranslation) gap else 0 } +
            (rows.size - 1).coerceAtLeast(0) * gap * 2
        layout(maxWidth, constraints.constrainHeight(height)) {
            var y = 0
            rows.forEachIndexed { n, row ->
                val h = heights[n]
                val width = row.sumOf { cells[it][0].width } + (row.size - 1) * unitGap
                var x = when (align) { TextAlign.Center -> (maxWidth - width) / 2
                    TextAlign.End -> maxWidth - width; else -> 0 }
                row.forEach { i ->
                    val c = cells[i]
                    c[0].placeRelative(x, y + h[0] - c[0].height)
                    c[1].placeRelative(x, y + h[0] + gap)
                    if (showTranslation) c[2].placeRelative(x, y + h[0] + gap + h[1] + gap)
                    x += c[0].width + unitGap
                }
                y += h.sum() + gap + (if (showTranslation) gap else 0) + gap * 2
            }
        }
    }
}


@Composable
internal fun LyricStage(
    s: ScreenState,
    style: StyleSpec?,
    active: Int,
    position: () -> Long,
    motionPlan: SongMotionPlan?,
) {
    val lines = s.lyrics!!.lines
    val list = rememberLazyListState()
    var manualUntil by remember { mutableLongStateOf(0) }
    val scope = rememberCoroutineScope()
    val dragged by list.interactionSource.collectIsDraggedAsState()
    val theme = remember(style?.raw) { style?.raw?.let { ThemeSpec.from(it) } }
    val ink = LocalLyricInk.current
    val density = LocalDensity.current.density
    val color = if (ink.overImage) ink.color else style?.color?.let { Color(it) } ?: ink.color
    val shadow = Shadow.None
    val align =
        when (style?.alignment) {
            "center" -> TextAlign.Center
            "end" -> TextAlign.End
            else -> TextAlign.Start
        }
    @Composable
    fun rowText(row: Line, current: Boolean): AnnotatedString {
        val sung by
            remember(row, current, position) {
                derivedStateOf {
                    if (current && s.playback.positionKnown && row.words.isNotEmpty())
                        row.words.count { position() >= it.start }
                    else 0
                }
            }
        return remember(row, current, sung, color, ink, s.playback.positionKnown) {
            buildAnnotatedString {
                if (current && s.playback.positionKnown && row.words.isNotEmpty()) {
                    row.words.forEachIndexed { index, w ->
                        withStyle(
                            SpanStyle(
                                color =
                                    if (index < sung) color
                                    else color.copy(alpha = if (ink.overImage) .6f else .3f)
                            )
                        ) {
                            append(w.text)
                        }
                    }
                } else append(row.text)
            }
        }
    }
    @Composable
    fun group(
        index: Int,
        modifier: Modifier = Modifier,
        partitionHeight: Float? = null,
        vertical: Boolean = false,
    ) {
        val row = lines[index]
        val lineMotion = motionPlan?.lines?.get(index)?.takeUnless { vertical }
        val lineAlignment = lineMotion?.alignment?.textAlign() ?: align
        val highlighted =
            s.playback.positionKnown &&
                active in lines.indices &&
                row.start != null &&
                row.start == lines[active].start
        val targetEmphasis = if (!highlighted) 1f else if (lineMotion == null) 1.18f else 1.10f
        val emphasis =
            animateFloatAsState(
                targetValue = targetEmphasis,
                animationSpec = if (s.prefs.reduced) snap() else tween(220),
                label = "current-lyric-size",
            )
        val current =
            index == active ||
                row.start == null ||
                !s.playback.positionKnown ||
                active >= 0 && row.start == lines[active].start
        val font =
            when (theme?.font) {
                "serif" -> FontFamily.Serif
                "monospace" -> FontFamily.Monospace
                else -> FontFamily.SansSerif
            }
        val weight = FontWeight(theme?.original?.weight ?: if (current) 700 else 600)
        // Shape once at the final size. Intermediate frames only transform the hardware layer.
        val preferredSize = s.prefs.fontSize * targetEmphasis
        val textSize =
            if (partitionHeight != null)
                minOf(preferredSize, ((partitionHeight - 36f) / 2.5f).coerceAtLeast(10f))
            else preferredSize
        val translationSize = s.prefs.translationSize * (1f + (targetEmphasis - 1f) * .55f)
        val mayAlign = s.prefs.romanization && !vertical && row.hasValidAlignment
        val maxStyledSize = partitionHeight?.let { ((it - 32f) / 2.2f).coerceAtLeast(textSize) }
            ?: Float.POSITIVE_INFINITY
        val original = when {
            lineMotion == null -> rowText(row, current)
            mayAlign || partitionHeight != null ->
                remember(row.text, lineMotion, textSize, color, ink, density, maxStyledSize, mayAlign) {
                    motionStyledText(row.text, lineMotion, textSize, color, ink, density, maxStyledSize,
                        visualBreaks = !mayAlign)
                }
            else -> remember(row.text) { AnnotatedString(row.text) }
        }
        val aligned = mayAlign && original.text == row.text
        val duration = lineMotion?.entranceDurationMs?.toLong() ?: 0L
        val elapsed = if (duration > 0 && highlighted && s.playback.playing && !s.prefs.reduced) {
            val time = remember(row.start, position, duration) {
                derivedStateOf(structuralEqualityPolicy()) {
                    (position() - (row.start ?: 0L)).coerceIn(0L, duration)
                }
            }
            remember(time) { { time.value } }
        } else null
        Column(
            modifier
                .fillMaxWidth()
                .then(
                    if (lineMotion != null)
                        Modifier.wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 720.dp)
                    else Modifier
                )
                .graphicsLayer {
                    val motion =
                        if (
                            lineMotion == null && current && s.playback.positionKnown && !s.prefs.reduced && theme != null
                        ) {
                            val p = position()
                            theme.motion(
                                (p - (row.start ?: p)).coerceAtLeast(0),
                                (row.end ?: p) - (row.start ?: 0),
                            )
                        } else Motion()
                    alpha =
                        (if (current) 1f
                        else if (ink.overImage) .82f
                        else theme?.inactive ?: if (lineMotion != null) .64f else .36f) * motion.opacity
                    scaleX = motion.scale * emphasis.value / targetEmphasis
                    scaleY = motion.scale * emphasis.value / targetEmphasis
                    transformOrigin =
                        TransformOrigin(
                            if (lineAlignment == TextAlign.Center) .5f
                            else if (lineAlignment == TextAlign.End) 1f else 0f,
                            0f,
                        )
                    rotationZ = motion.rotation
                    translationX = motion.x * size.width
                    translationY = motion.y * size.height
                }
                .padding(
                    horizontal = (theme?.padding ?: 0f).dp,
                    vertical = (if (partitionHeight != null) 4f else (theme?.gap ?: 28f) / 2).dp,
                )
        ) {
            if (aligned) AlignedLyric(row.alignment, original, textSize, translationSize,
                s.prefs.romanizationSize, font, weight, color,
                if (ink.overImage) color.copy(alpha = .85f) else theme?.romanization?.color?.let { Color(it) } ?: color.copy(alpha = .64f),
                if (ink.overImage) color.copy(alpha = .9f) else theme?.translation?.color?.let { Color(it) } ?: color.copy(alpha = .68f),
                s.prefs.translation, lineAlignment, lineMotion, elapsed)
            if (!aligned && s.prefs.romanization && row.romanization.isNotBlank())
                LyricText(
                    AnnotatedString(row.romanization),
                    Modifier.fillMaxWidth().padding(bottom = 5.dp),
                    fontSize = s.prefs.romanizationSize.sp,
                    fontFamily = font,
                    color =
                        if (ink.overImage) color.copy(alpha = .85f)
                        else
                            theme?.romanization?.color?.let { Color(it) }
                                ?: color.copy(alpha = .64f),
                    style = LocalTextStyle.current.copy(shadow = shadow),
                    textAlign = lineAlignment,
                )
            if (!aligned && vertical && partitionHeight != null) {
                val charsPerColumn =
                    ((partitionHeight - 36f) / (textSize * 1.12f)).toInt().coerceIn(2, 20)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    graphemes(row.text).chunked(charsPerColumn).take(10).forEach { chars ->
                        LyricText(
                            AnnotatedString(chars.joinToString("\n")),
                            fontSize = textSize.sp,
                            lineHeight = (textSize * 1.12f).sp,
                            fontWeight = FontWeight.Bold,
                            color = color,
                            style = LocalTextStyle.current.copy(shadow = shadow),
                        )
                    }
                }
            } else if (!aligned && lineMotion != null && partitionHeight == null) {
                SongMotionLyric(row.text, lineMotion, textSize, color, font, weight, current, elapsed)
            } else if (!aligned)
                LyricText(
                    original,
                    fontSize = textSize.sp,
                    lineHeight = if (lineMotion == null) (textSize * 1.22f).sp else TextUnit.Unspecified,
                    fontFamily = font,
                    fontWeight = weight,
                    color = color,
                    style = LocalTextStyle.current.copy(shadow = shadow),
                    textAlign = lineAlignment,
                    maxLines = if (partitionHeight != null) 2 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    modifier = if (lineMotion != null)
                        Modifier.lyricEntrance(lineMotion.phrases.first().onEnter, elapsed).testTag("song-motion-free-line")
                    else Modifier.fillMaxWidth(),
                    outline = lineMotion?.phrases?.any { it.style.outline == true } == true,
                )
            if (!aligned && s.prefs.translation && row.translation.isNotBlank())
                LyricText(
                    AnnotatedString(row.translation),
                    Modifier.fillMaxWidth()
                        .padding(top = if (partitionHeight != null) 4.dp else 10.dp),
                    fontSize = translationSize.sp,
                    lineHeight = (translationSize * 1.4f).sp,
                    maxLines = if (partitionHeight != null) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                    fontFamily = font,
                    color =
                        if (ink.overImage) color.copy(alpha = .9f)
                        else
                            theme?.translation?.color?.let { Color(it) }
                                ?: color.copy(alpha = .68f),
                    style = LocalTextStyle.current.copy(shadow = shadow),
                    textAlign = lineAlignment,
                )
        }
    }
    if (s.prefs.free) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(vertical = 10.dp)) {
            val count = minOf(theme?.maxGroups ?: 3, lines.size)
            val first = (active - count / 2).coerceIn(0, (lines.size - count).coerceAtLeast(0))
            val partition = maxHeight.value / count
            Column(Modifier.fillMaxSize()) {
                (first until first + count).forEach { index ->
                    key(index) {
                        val seed =
                            (s.playback.track?.key.orEmpty() + index + style?.name).hashCode()
                        val cjk = lines[index].text.any { it in '\u3040'..'\u9fff' }
                        val vertical =
                            cjk &&
                                (theme?.vertical == "vertical" ||
                                    theme?.vertical == "mixed" && seed % 2 == 0)
                        Box(
                            Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                            contentAlignment =
                                if (index % 2 == 0) Alignment.CenterStart else Alignment.CenterEnd,
                        ) {
                            val rotation = if (s.prefs.reduced) 0f else (seed % 5).toFloat()
                            group(
                                index,
                                Modifier.rotate(rotation)
                                    .padding(start = if (index % 2 == 0) 0.dp else 24.dp),
                                partition,
                                vertical,
                            )
                        }
                    }
                }
            }
        }
    } else
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val top = maxHeight * (theme?.anchor ?: .26f)
            suspend fun follow(index: Int) {
                if (index !in lines.indices) return
                if (s.prefs.reduced) {
                    // The effect can start during BoxWithConstraints subcomposition.
                    list.requestScrollToItem(index)
                    return
                }
                // Wait for the single final-size layout before choosing a fixed scroll target.
                withFrameNanos {}
                withFrameNanos {}
                var item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                if (item == null) {
                    list.scrollToItem((index - 1).coerceAtLeast(0))
                    withFrameNanos {}
                    item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                }
                if (item != null)
                    list.animateScrollBy(
                        item.offset.toFloat(),
                        tween(480, easing = FastOutSlowInEasing),
                    )
                else list.animateScrollToItem(index)
            }
            LaunchedEffect(dragged) {
                if (dragged) manualUntil = SystemClock.elapsedRealtime() + 5000
            }
            LaunchedEffect(active, lines, motionPlan, dragged, manualUntil) {
                if (dragged) return@LaunchedEffect
                if (manualUntil > 0) {
                    delay((manualUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                    manualUntil = 0
                } else follow(active)
            }
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(top = top, bottom = maxHeight * .55f),
                modifier = Modifier.fillMaxSize().semantics { contentDescription = "同步歌词" },
            ) {
                itemsIndexed(lines) { i, _ -> group(i) }
            }
            if (manualUntil > SystemClock.elapsedRealtime())
                TextButton(
                    onClick = {
                        manualUntil = 0
                        scope.launch { follow(active.coerceAtLeast(0)) }
                    },
                    modifier = Modifier.align(Alignment.BottomEnd),
                ) {
                    Text("回到当前歌词")
                }
        }
}

