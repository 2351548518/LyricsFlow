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


@Composable
internal fun LyricControlsReveal(
    visible: Boolean,
    reduced: Boolean,
    anchor: Alignment.Vertical = Alignment.Top,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(tween(if (reduced) 0 else 380), expandFrom = anchor) +
            fadeIn(tween(if (reduced) 0 else 220)),
        exit = shrinkVertically(tween(if (reduced) 0 else 380), shrinkTowards = anchor) +
            fadeOut(tween(if (reduced) 0 else 140)),
    ) { content() }
}


@Composable
internal fun Home(
    s: ScreenState,
    graph: AppGraph,
    style: StyleSpec?,
    search: () -> Unit,
    source: () -> Unit,
    comments: () -> Unit,
    overlay: () -> Unit,
    delay: () -> Unit,
    fullscreen: Boolean,
    toggleFullscreen: () -> Unit,
    modelSettings: () -> Unit,
    sideControls: Boolean,
    onTab: (String) -> Unit,
) {
    val t = s.playback.track
    if (t == null) {
        val context = LocalContext.current
        val actions: @Composable () -> Unit = {
            Column(
                Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowButton(
                    onClick = { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("授权读取播放状态")
                }
                FlowOutlinedButton(onClick = search, modifier = Modifier.fillMaxWidth()) {
                    Text("搜索歌曲与真实评论")
                }
                TextButton(onClick = { graph.preview() }, modifier = Modifier.fillMaxWidth()) {
                    Text("先看看预览 →")
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxHeight < 480.dp
            val scroll = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            if (compact && maxWidth >= 500.dp) {
                Row(
                    scroll.padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LandscapeCover(Modifier.size(128.dp).clip(RoundedCornerShape(20.dp)))
                        Spacer(Modifier.height(10.dp))
                        Text("等待本机播放", fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                    }
                    actions()
                }
            } else {
                Column(scroll, horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
                    if (!compact) {
                        LandscapeCover(Modifier.size(220.dp).clip(RoundedCornerShape(28.dp)))
                        Spacer(Modifier.height(32.dp))
                    }
                    Text("等待本机播放", fontSize = 26.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
                    actions()
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
        return
    }
    val now = remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val motionLyrics = s.lyrics.takeIf { s.prefs.songMotion && !s.busy }
    val motionHash = motionLyrics?.hash
    val motionSource = motionLyrics?.source
    val motionUrl = s.prefs.translationUrl
    val motionModel = s.prefs.model
    val motionConsent = s.prefs.consent
    val motionNotes = remember(graph, t.key, s.prefs.songMotion) {
        if (s.prefs.songMotion) graph.songMotionNotes(t.key) else SongMotionNotes()
    }
    val motionContextKey = remember(t, motionNotes) { SongMotionProtocol.song(t, motionNotes).toString() }
    var motionResult by remember(t.key, motionHash, motionSource, motionUrl, motionModel, motionConsent, motionContextKey, s.modelRevision) {
        mutableStateOf<SongMotionResult?>(null)
    }
    var motionRetry by remember(t.key, motionHash, motionSource) { mutableIntStateOf(0) }
    LaunchedEffect(graph, lifecycle, t, motionHash, motionSource, motionUrl, motionModel, motionConsent, motionContextKey, s.modelRevision, motionRetry) {
        if (motionLyrics == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (motionResult != null && motionResult != SongMotionResult.Loading) return@repeatOnLifecycle
            motionResult = SongMotionResult.Loading
            motionResult = try {
                graph.currentMotion(s, motionNotes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                SongMotionResult.Failed(SongMotionFailure.UNKNOWN)
            }
        }
    }
    val motionPlan = when (val result = motionResult) {
        is SongMotionResult.Ready -> result.plan
        is SongMotionResult.Failed -> result.plan
        else -> null
    }
    LaunchedEffect(s.playback.playing, s.prefs.reduced) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            now.longValue = SystemClock.elapsedRealtime()
            if (!s.playback.playing) return@repeatOnLifecycle
            while (isActive) {
                if (s.playback.playing && !s.prefs.reduced)
                    withFrameNanos { now.longValue = SystemClock.elapsedRealtime() }
                else {
                    now.longValue = SystemClock.elapsedRealtime()
                    delay(80)
                }
            }
        }
    }
    val position = remember(s.playback) { derivedStateOf { s.playback.at(now.longValue) } }
    val active by
        remember(s.lyrics, s.playback.positionKnown, s.delay, position) {
            derivedStateOf {
                if (s.playback.positionKnown) s.lyrics?.active(position.value - s.delay) ?: -1
                else -1
            }
        }
    val lyricPosition = remember(position, s.delay) { { position.value - s.delay } }
    val showInlineMatch = !fullscreen && !s.busy && s.lyrics?.lines.isNullOrEmpty()
    LaunchedEffect(s.demo, s.playback) {
        if (s.demo && s.playback.playing && t.duration > 0) {
            snapshotFlow { position.value }.first { it >= t.duration }
            graph.demoPlay()
        }
    }
    val reader: @Composable ColumnScope.() -> Unit = {
        Spacer(Modifier.height(if (sideControls) 6.dp else 16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                TrackMarquee(t.title, s.prefs.reduced, title = true)
                Spacer(Modifier.height(7.dp))
                TrackMarquee(t.artist.ifBlank { "未知歌手" }, s.prefs.reduced, title = false)
            }
            AnimatedVisibility(
                visible = !fullscreen,
                enter = expandHorizontally(tween(if (s.prefs.reduced) 0 else 380)) +
                    fadeIn(tween(if (s.prefs.reduced) 0 else 220)),
                exit = shrinkHorizontally(tween(if (s.prefs.reduced) 0 else 380)) +
                    fadeOut(tween(if (s.prefs.reduced) 0 else 140)),
            ) {
                IconButton(
                    onClick = { graph.saveCurrent() },
                    enabled = s.lyrics != null,
                    modifier = Modifier.semantics { contentDescription = "保存当前歌词" },
                ) {
                    Glyph(if (s.saved) "check" else "heart")
                }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(top = 14.dp, bottom = 8.dp)) {
            val wide = !sideControls && maxWidth >= 700.dp && maxHeight >= 180.dp
            val coverHeight = (maxHeight - 64.dp).coerceIn(0.dp, 360.dp)
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(60.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .testTag("lyric-viewport")
                        .then(
                            if (s.lyrics?.lines?.isNotEmpty() == true)
                                Modifier.lyricViewportTap(fullscreen, toggleFullscreen)
                            else Modifier
                        )
                ) {
                    LyricBackground(s, bleed = if (wide || sideControls) 0.dp else 24.dp, motionLegibility = motionPlan != null) {
                        if (s.lyrics != null && s.lyrics.lines.isNotEmpty())
                            key(t.key) { LyricStage(s, style, active, lyricPosition, motionPlan) }
                        else
                            Column(
                                Modifier.align(Alignment.Center),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                if (s.busy)
                                    CircularProgressIndicator(
                                        Modifier.size(28.dp),
                                        strokeWidth = 2.dp,
                                    )
                                Text(
                                    if (s.busy) "正在匹配歌词…"
                                    else s.message.ifBlank { "暂无歌词" },
                                    Modifier.padding(24.dp),
                                    textAlign = TextAlign.Center,
                                    color = LocalLyricInk.current.color,
                                )
                                if (showInlineMatch) FlowOutlinedButton(onClick = search) { Text("歌曲匹配") }
                            }
                    }
                }
                if (wide && !fullscreen)
                    Column(
                        Modifier.weight(.75f).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        SongArt(
                            s,
                            Modifier.height(coverHeight)
                                .aspectRatio(.88f)
                                .clip(RoundedCornerShape(24.dp)),
                        )
                        if (t.album.isNotBlank())
                            Text(
                                t.album,
                                Modifier.padding(top = 12.dp),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                fontFamily = FontFamily.Serif,
                                fontStyle = FontStyle.Italic,
                                fontSize = 17.sp,
                            )
                    }
            }
        }
    }
    val controls: @Composable () -> Unit = {
            Column {
                when (val result = motionResult) {
                    SongMotionResult.Loading -> Text("正在生成歌曲动效…", fontSize = 12.sp)
                    SongMotionResult.NeedsConfiguration -> TextButton(onClick = modelSettings) {
                        Text("配置 AI 模型")
                    }
                    SongMotionResult.Untimed -> Text("歌曲动效需要行级歌词时间戳", fontSize = 12.sp)
                    is SongMotionResult.Failed -> TextButton(
                        onClick = {
                            if (result.reason.openSettings) modelSettings()
                            else {
                                graph.cancelMotion()
                                motionResult = null
                                motionRetry++
                            }
                        },
                    ) {
                        val suffix = when {
                            result.reason.openSettings -> " · 配置 AI 模型"
                            result.reason == SongMotionFailure.RATE_LIMIT -> " · 稍后重试"
                            else -> " · 重试"
                        }
                        Text(result.reason.label + suffix)
                    }
                    else -> Unit
                }
                if (s.demo)
                    Text(
                        "预览模式",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                else if (!s.browsing)
                    Text(
                        "播放来自 ${playbackAppName(s.playback.packageName)}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                if (s.matchNotice.isNotBlank() && !s.demo && !s.browsing) {
                    Text(
                        s.matchNotice,
                        Modifier.padding(top = 4.dp),
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (!s.busy && s.requestedSource != null)
                        TextButton(onClick = search, contentPadding = PaddingValues(0.dp)) {
                            Text("在 ${s.requestedSource.label} 中匹配", fontSize = 12.sp)
                        }
                }
                FlowRow(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = source,
                        modifier = Modifier.semantics { contentDescription = "选择歌词来源 · ${s.source.label}" },
                        contentPadding = PaddingValues(horizontal = 8.dp),
                    ) {
                        Box(Modifier.size(5.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (s.source == Provider.NETEASE) "网易云" else s.source.label,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    // Keep the actions together when the source selector needs its own line.
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { graph.refresh() },
                            enabled = !s.busy && !s.demo,
                            modifier = Modifier.size(44.dp).semantics { contentDescription = "刷新当前来源歌词与缺失封面" },
                        ) {
                            Glyph("refresh", Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { graph.preferences(s.prefs.copy(translation = !s.prefs.translation)) },
                            modifier = Modifier.size(44.dp).semantics { contentDescription = "显示或隐藏译文" },
                        ) {
                            Text(
                                "译",
                                fontSize = 16.sp,
                                color =
                                    if (s.prefs.translation) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = .3f),
                            )
                        }
                        IconButton(
                            onClick = {
                                val enabled = !s.prefs.romanization
                                graph.preferences(s.prefs.copy(romanization = enabled))
                                if (enabled && !s.prefs.consent && s.lyrics?.lines?.any { it.needsAlignment() } == true)
                                    graph.message("在「AI 模型与功能」授权后可补全罗马音")
                            },
                            modifier = Modifier.size(44.dp).testTag("romanization-toggle").semantics {
                                contentDescription = if (s.romanizationBusy) "正在生成罗马音，点击关闭" else "显示或隐藏罗马音"
                            },
                        ) {
                            Text(
                                "罗",
                                fontSize = 16.sp,
                                color =
                                    if (s.prefs.romanization) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = .3f),
                            )
                        }
                        IconButton(
                            onClick = overlay,
                            modifier = Modifier.size(44.dp).semantics {
                                contentDescription = if (s.overlay) "关闭悬浮窗" else "开启悬浮窗"
                            },
                        ) {
                            Glyph("window", Modifier.size(19.dp))
                        }
                        IconButton(
                            onClick = comments,
                            modifier = Modifier.size(44.dp).semantics { contentDescription = "歌曲评论 · 共鸣" },
                        ) {
                            Glyph("comment", Modifier.size(19.dp))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = delay, contentPadding = PaddingValues(4.dp)) {
                        Text(if (s.delay == 0L) "时间校准" else "${s.delay} ms", fontSize = 11.sp)
                    }
                    Spacer(Modifier.weight(1f))
                    if (!showInlineMatch)
                        TextButton(onClick = search, contentPadding = PaddingValues(4.dp)) {
                            Text("歌曲匹配", fontSize = 11.sp)
                        }
                    if (s.demo || s.browsing)
                        TextButton(onClick = { graph.live() }, contentPadding = PaddingValues(4.dp)) {
                            Text("返回实时", fontSize = 11.sp)
                        }
                }
                PlaybackFooter(s, graph, t, position)
            }
    }
    BoxWithConstraints(Modifier.fillMaxSize().testTag(if (fullscreen) "fullscreen-lyrics" else "home-lyrics")) {
        if (sideControls) {
            val panelWidth = (maxWidth * .43f).coerceIn(minOf(maxWidth * .52f, 310.dp), 380.dp)
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight(), content = reader)
                AnimatedVisibility(
                    visible = !fullscreen,
                    enter = expandHorizontally(tween(if (s.prefs.reduced) 0 else 360)) +
                        fadeIn(tween(if (s.prefs.reduced) 0 else 220)),
                    exit = shrinkHorizontally(tween(if (s.prefs.reduced) 0 else 360)) +
                        fadeOut(tween(if (s.prefs.reduced) 0 else 140)),
                ) {
                    Column(Modifier.padding(start = 20.dp).width(panelWidth).fillMaxHeight()) {
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 12.dp)) {
                            controls()
                        }
                        Dock("home", onTab)
                    }
                }
            }
        } else {
            val controlHeight = maxHeight * .52f
            Column(Modifier.fillMaxSize()) {
                reader()
                LyricControlsReveal(!fullscreen, s.prefs.reduced) {
                    Column(Modifier.heightIn(max = controlHeight).verticalScroll(rememberScrollState())) {
                        controls()
                    }
                }
            }
        }
    }
}


@Composable
private fun PlaybackFooter(s: ScreenState, graph: AppGraph, t: Track, clock: State<Long>) {
    val second by remember(clock) { derivedStateOf { clock.value / 1000 } }
    val position = second * 1000
    if (s.demo) {
        val sliderMs by remember(clock) { derivedStateOf { clock.value / 80 * 80 } }
        Slider(
            value = sliderMs.toFloat().coerceIn(0f, t.duration.toFloat()),
            onValueChange = { graph.demoSeek(it.toLong()) },
            valueRange = 0f..t.duration.toFloat(),
            modifier = Modifier.height(22.dp).semantics { contentDescription = "预览时间轴" },
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(time(position), fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            IconButton(
                onClick = { graph.demoPlay() },
                modifier =
                    Modifier.semantics {
                        contentDescription = if (s.playback.playing) "暂停预览" else "播放预览"
                    },
            ) {
                Glyph(if (s.playback.playing) "pause" else "play", Modifier.size(19.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(time(t.duration), fontSize = 11.sp)
        }
    } else {
        LinearProgressIndicator(
            progress = {
                if (t.duration > 0) (clock.value.toFloat() / t.duration).coerceIn(0f, 1f) else 0f
            },
            modifier = Modifier.fillMaxWidth().height(2.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp)) {
            Text(
                if (s.browsing) "浏览歌词" else if (s.playback.playing) "正在播放" else "已暂停",
                fontSize = 10.sp,
            )
            Spacer(Modifier.weight(1f))
            Text("${time(position)} / ${time(t.duration)}", fontSize = 10.sp)
        }
    }
}


internal fun time(ms: Long) =
    "%02d:%02d".format(ms.coerceAtLeast(0) / 60000, ms.coerceAtLeast(0) / 1000 % 60)


@Composable
private fun TrackMarquee(text: String, reduced: Boolean, title: Boolean) {
    // Positive marquee velocity in an LTR container always travels from right to left.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Text(
            text,
            Modifier.fillMaxWidth()
                .basicMarquee(
                    iterations = if (reduced) 0 else Int.MAX_VALUE,
                    initialDelayMillis = 1600,
                    repeatDelayMillis = 1600,
                    spacing = MarqueeSpacing(40.dp),
                    velocity = 26.dp,
                )
                .testTag(if (title) "track-title" else "track-artist"),
            fontFamily = if (title) FontFamily.Serif else FontFamily.SansSerif,
            fontSize = if (title) 25.sp else 15.sp,
            lineHeight = if (title) 31.sp else 22.sp,
            fontWeight = if (title) FontWeight.SemiBold else FontWeight.Medium,
            color =
                if (title) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        )
    }
}

