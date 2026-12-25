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
fun FlowApp(graph: AppGraph) {
    val s by graph.state.collectAsState()
    val github by graph.github.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dark =
        when (s.prefs.dark) {
            "dark" -> true
            "light" -> false
            else -> isSystemInDarkTheme()
        }
    val average = rememberCoverAverage(s.playback.artwork)
    val swatches =
        rememberCoverSwatches(
            s.playback.artwork.takeIf { s.prefs.palette == 4 || s.prefs.background == "mesh" },
            average,
        )
    val palette =
        remember(s.prefs.palette, average, dark) { flowPalette(s.prefs.palette, average, dark) }
    val bg = palette.background
    val surfaceDark = CoverColors.luminance(bg.toArgb()) < .18
    SideEffect {
        (context as? android.app.Activity)?.window?.let { window ->
            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = !surfaceDark
                isAppearanceLightNavigationBars = !surfaceDark
            }
        }
    }
    val scheme = remember(palette) { flowColorScheme(palette) }
    val accent = scheme.onSurface
    var page by rememberSaveable { mutableStateOf("home") }
    var aiSettingsReturn by rememberSaveable { mutableStateOf("my") }
    var sheet by rememberSaveable { mutableStateOf("") }
    var showUpdate by rememberSaveable { mutableStateOf(false) }
    var fullscreenLyrics by rememberSaveable { mutableStateOf(false) }
    val window = LocalWindowInfo.current.containerSize
    val sideControls = page == "home" && s.playback.track != null && with(LocalDensity.current) {
        window.width.toDp() >= 560.dp && window.height.toDp() < 540.dp
    }
    LaunchedEffect(s.playback.track) {
        if (s.playback.track == null) fullscreenLyrics = false
    }
    var pendingImport by rememberSaveable { mutableStateOf<String?>(null) }
    var importTrack by rememberSaveable { mutableStateOf<String?>(null) }
    val pendingExport = remember(context) { PendingExport(context) }
    var exporting by remember { mutableStateOf(false) }
    var pendingStyle by remember { mutableStateOf<StyleSpec?>(null) }
    var pendingBackup by remember {
        mutableStateOf<Pair<List<Triple<String, String, String>>, JSONObject>?>(null)
    }
    var restoringBackup by remember { mutableStateOf(false) }
    val style =
        remember(s.styleRaw) {
            s.styleRaw
                .takeIf { it.isNotBlank() }
                ?.let { runCatching { StyleCodec.parse(it) }.getOrNull() }
        }
    var commentsTrackData by rememberSaveable { mutableStateOf("") }
    val commentsTrack =
        remember(commentsTrackData) {
            commentsTrackData.takeIf { it.isNotBlank() }?.let { readTrack(JSONObject(it)) }
        }
    var commentsBindingData by rememberSaveable { mutableStateOf("") }
    val commentsBinding =
        remember(commentsBindingData) {
            commentsBindingData.takeIf { it.isNotBlank() }?.let { readTrack(JSONObject(it)) }
        }
    val snack = remember { SnackbarHostState() }
    fun report(e: Throwable) {
        graph.message(e.message ?: "操作失败，请重试")
    }
    val export =
        rememberLauncherForActivityResult(
            ActivityResultContracts.CreateDocument("application/octet-stream")
        ) { uri ->
            scope.launch {
                try {
                    if (uri != null) {
                        pendingExport.writeTo(uri)
                        graph.message("文件已导出")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    report(e)
                } finally {
                    withContext(NonCancellable) { pendingExport.clear() }
                    exporting = false
                }
            }
        }
    fun output(name: String, encode: () -> ByteArray) {
        if (exporting) {
            graph.message("请先完成当前导出")
            return
        }
        exporting = true
        scope.launch {
            try {
                pendingExport.stage(withContext(Dispatchers.IO) { encode() })
                export.launch(name)
            } catch (e: CancellationException) {
                withContext(NonCancellable) { pendingExport.clear() }
                exporting = false
                throw e
            } catch (e: Exception) {
                pendingExport.clear()
                exporting = false
                report(e)
            }
        }
    }
    val pick =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val kind = pendingImport
            val target = importTrack
            pendingImport = null
            importTrack = null
            if (uri != null)
                scope.launch {
                    try {
                        requireNotNull(kind) { "请重新选择要导入的文件" }
                        val bytes =
                            withContext(Dispatchers.IO) {
                                context.contentResolver.openInputStream(uri)!!.use {
                                    it.readBytesLimited(
                                        when (kind) {
                                            "backup" -> 20_000_000
                                            "image" -> 10_000_000
                                            else -> 2_000_000
                                        }
                                    )
                                }
                            }
                        when (kind) {
                            "image" -> {
                                withContext(Dispatchers.IO) {
                                    BackgroundFiles.importImage(context, bytes)
                                }
                                graph.preferences(graph.state.value.prefs.copy(background = "custom"))
                                graph.backgroundChanged()
                                graph.message("背景图片已保存为应用私有副本")
                            }
                            "style" -> pendingStyle = withContext(Dispatchers.Default) {
                                StyleCodec.parse(String(bytes, Charsets.UTF_8))
                            }
                            "backup" ->
                                pendingBackup =
                                    withContext(Dispatchers.IO) { Transfer.validateBackup(bytes) }
                            "lyrics" -> {
                                val (track, l) = withContext(Dispatchers.Default) {
                                    Transfer.importLyrics(
                                        String(bytes, Charsets.UTF_8).removePrefix("\uFEFF"),
                                        s.playback.track?.duration ?: 0,
                                    )
                                }
                                require(track != null || target == graph.state.value.playback.track?.key) {
                                    "当前歌曲已切换，请重新导入歌词"
                                }
                                graph.installLyrics(track, l)
                            }
                            else -> error("请重新选择要导入的文件")
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        report(e)
                    }
                }
        }
    fun import(kind: String) {
        pendingImport = kind
        importTrack = s.playback.track?.key
        pick.launch(arrayOf("*/*"))
    }
    val notifications =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) graph.message("通知未授权，可在应用中关闭或解锁悬浮窗")
        }
    fun overlay() {
        if (s.overlay) {
            context.stopService(Intent(context, LyricsOverlayService::class.java))
            return
        }
        if (!Settings.canDrawOverlays(context)) {
            context.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}"),
                )
            )
            graph.message("授权后返回，再次点击开启悬浮窗")
            return
        }
        if (Build.VERSION.SDK_INT >= 33)
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        runCatching {
            androidx.core.content.ContextCompat.startForegroundService(
                context,
                Intent(context, LyricsOverlayService::class.java),
            )
        }
            .onFailure { report(it) }
    }
    LaunchedEffect(s.toast) {
        if (s.toast.isNotBlank()) {
            snack.showSnackbar(s.toast)
            graph.consumeToast(s.toast)
        }
    }
    fun back() {
        if (sheet.isNotEmpty()) sheet = ""
        else if (fullscreenLyrics && page == "home") fullscreenLyrics = false
        else if (page == "ai-settings" || page == "translation") {
            snack.currentSnackbarData?.dismiss()
            page = aiSettingsReturn
        }
        else if (page == "motion-context") page = "appearance"
        else
            page =
                if (
                    page in
                        setOf(
                            "appearance",
                            "permissions",
                            "sources",
                            "data",
                            "github",
                            "library",
                            "help",
                        )
                )
                    "my"
                else "home"
    }
    fun navigate(destination: String) {
        if (destination == "ai-settings") aiSettingsReturn = page
        page = destination
    }
    BackHandler(enabled = sheet.isNotEmpty() || page != "home" || fullscreenLyrics) { back() }
    CompositionLocalProvider(
        LocalCoverAverage provides average,
        LocalMeshSwatches provides swatches,
    ) {
        MaterialTheme(
            colorScheme = scheme,
            shapes =
                Shapes(
                    extraSmall = RoundedCornerShape(8.dp),
                    small = RoundedCornerShape(12.dp),
                    medium = RoundedCornerShape(16.dp),
                    large = RoundedCornerShape(24.dp),
                    extraLarge = RoundedCornerShape(28.dp),
                ),
        ) {
            Surface(Modifier.fillMaxSize(), color = bg, contentColor = scheme.onBackground) {
                FlowBackdrop(
                    palette,
                    dark,
                    swatches,
                    s.prefs.coverMesh,
                    s.playback.playing && sheet.isEmpty(),
                    s.prefs.reduced,
                )
                Scaffold(
                    containerColor = Color.Transparent,
                    snackbarHost = { SnackbarHost(snack) },
                    bottomBar = {
                        if (!sideControls && (page == "home" || page == "my")) {
                            LyricControlsReveal(!fullscreenLyrics, s.prefs.reduced, Alignment.Bottom) {
                                Dock(page) {
                                    fullscreenLyrics = false
                                    page = it
                                }
                            }
                        }
                    },
                    modifier = Modifier.safeDrawingPadding(),
                ) { pad ->
                    Column(
                        Modifier.fillMaxSize()
                            .padding(pad)
                            .wrapContentWidth(Alignment.CenterHorizontally)
                            .widthIn(max = if (page == "home") Dp.Infinity else 840.dp)
                            .padding(horizontal = 24.dp)
                    ) {
                        if (page != "home" && page != "my")
                            Header(back = { back() }) {
                                sheet = "about"
                            }
                        when (page) {
                            "home" ->
                                Home(
                                    s,
                                    graph,
                                    style,
                                    { sheet = "search" },
                                    { sheet = "source" },
                                    {
                                        commentsTrackData =
                                            s.playback.track
                                                ?.let { trackJson(it).toString() }
                                                .orEmpty()
                                        commentsBindingData =
                                            s.binding?.let { trackJson(it).toString() }.orEmpty()
                                        page = "comments"
                                    },
                                    { overlay() },
                                    { sheet = "delay" },
                                    fullscreenLyrics,
                                    { fullscreenLyrics = !fullscreenLyrics },
                                    { navigate("ai-settings") },
                                    sideControls,
                                    { page = it },
                                )
                            "comments" ->
                                CommentsScreen(
                                    graph,
                                    commentsTrack,
                                    commentsBinding,
                                )
                            "my" ->
                                MyScreen(
                                    s,
                                    ::navigate,
                                    {
                                        graph.preview()
                                        page = "home"
                                    },
                                    {
                                        graph.live()
                                        page = "home"
                                    },
                                    githubLogin = github.login,
                                    githubLastSync = github.lastSync,
                                    checkUpdate = {
                                        showUpdate = true
                                        graph.updates.check()
                                    },
                                )
                            "github" -> GitHubSettings(graph.github) { name, bytes -> output(name) { bytes } }
                            "library" ->
                                Library(graph) { t, l ->
                                    graph.browseLocal(t, l)
                                    page = "home"
                                }
                            "appearance" ->
                                Appearance(
                                    s,
                                    graph,
                                    style,
                                    { import("style") },
                                    {
                                        output("LyricsFlow-style.json") {
                                            (style?.raw ?: StyleCodec.preset(s.prefs.free)).toByteArray()
                                        }
                                    },
                                    { new ->
                                        graph.style(new.raw)
                                    },
                                    { import("image") },
                                    { page = "motion-context" },
                                )
                            "permissions" -> PermissionSettings(s, graph, { overlay() })
                            // Android can restore the saved route from the previous release.
                            "ai-settings", "translation" -> AiModelSettings(s, graph)
                            "motion-context" -> SongMotionContextSettings(s.playback.track, graph, ::back)
                            "sources" -> SourceSettings(s, graph) { sheet = "search" }
                            "data" ->
                                DataSettings(
                                    graph,
                                    { import("lyrics") },
                                    { import("backup") },
                                    { output("LyricsFlow.lfbackup.zip") { Transfer.backup(graph) } },
                                    { asLrc ->
                                        val t = s.playback.track
                                        val l = s.lyrics
                                        if (t == null || l == null) graph.message("请先加载歌词")
                                        else
                                            output(if (asLrc) "LyricsFlow.lrc" else "LyricsFlow.lflyrics.json") {
                                                (if (asLrc) Transfer.lrc(l) else Transfer.lyricPackage(t, l)).toByteArray()
                                            }
                                    },
                                )
                            else -> HelpScreen()
                        }
                    }
                }
            }
            if (showUpdate) UpdateHost(graph.updates) { showUpdate = false }
            when (sheet) {
                "search" ->
                    SearchSheet(graph, s.playback.track, { sheet = "" }) { t ->
                        if (s.playback.track != null && !s.demo && !s.browsing) graph.bind(t)
                        else graph.browse(t)
                        sheet = ""
                    }
                "source" ->
                    AlertDialog(
                        onDismissRequest = { sheet = "" },
                        title = { Text("选择歌词来源") },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                val selection =
                                    when {
                                        s.source == Provider.LOCAL -> "本地歌词"
                                        s.selectionMode == "record" -> "已固定歌词记录"
                                        s.selectionMode == "source" -> "已固定歌词来源"
                                        else -> ""
                                    }
                                if (selection.isNotBlank())
                                    Text(
                                        selection,
                                        Modifier.padding(bottom = 12.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                FlowProviderRow(LYRIC_PROVIDERS, s.source) { p ->
                                    graph.selectSource(p)
                                    sheet = ""
                                }
                                Toggle("自动尝试其他歌词源", s.prefs.autoSources) {
                                    graph.preferences(s.prefs.copy(autoSources = it))
                                }
                            }
                        },
                        confirmButton = {
                            FlowMatchActions(
                                enabled = !s.busy && s.playback.track != null,
                                autoMatch = {
                                    graph.matchAutomatically()
                                    sheet = ""
                                },
                                openMatch = { sheet = "search" },
                            )
                        },
                    )
                "delay" ->
                    AlertDialog(
                        onDismissRequest = { sheet = "" },
                        title = { Text("校准歌词时间") },
                        text = {
                            Column {
                                Text(
                                    when {
                                        s.delay > 0 -> "${s.delay} ms · 延后"
                                        s.delay < 0 -> "${s.delay} ms · 提前"
                                        else -> "0 ms"
                                    },
                                )
                                Slider(
                                    value = s.delay.toFloat(),
                                    onValueChange = {
                                        graph.setLyricOffset((it / 100).toLong() * 100)
                                    },
                                    valueRange = -10000f..10000f,
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val offsets = listOf(
                                        "−100 ms" to (s.delay - 100),
                                        "+100 ms" to (s.delay + 100),
                                        "归零" to 0L,
                                    )
                                    for ((label, offset) in offsets) {
                                        FlowOutlinedButton(
                                            onClick = { graph.setLyricOffset(offset) },
                                            modifier = Modifier.weight(1f),
                                            contentPadding = PaddingValues(horizontal = 5.dp, vertical = 8.dp),
                                        ) {
                                            Text(label, textAlign = TextAlign.Center)
                                        }
                                    }
                                }
                            }
                        },
                        confirmButton = { TextButton(onClick = { sheet = "" }) { Text("完成") } },
                    )
                "about" ->
                    AlertDialog(
                        onDismissRequest = { sheet = "" },
                        title = { Text("LyricsFlow") },
                        text = { Text("v${BuildConfig.VERSION_NAME}") },
                        confirmButton = { TextButton(onClick = { sheet = "" }) { Text("知道了") } },
                    )
            }
            pendingStyle?.let { p ->
                AlertDialog(
                    onDismissRequest = { pendingStyle = null },
                    title = { Text("预览主题 · ${p.name}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
                    text = {
                        val spec = remember(p) { ThemeSpec.from(p.raw) }
                        val size = p.size.coerceAtMost(40f)
                        Column(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(spec.backgroundColor?.let { Color(it) } ?: bg)
                                .verticalScroll(rememberScrollState()).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                "${if (p.mode == "free") "自由排版" else "经典滚动"} · ${p.size.toInt()} sp",
                                color = p.color?.let { Color(it) } ?: accent,
                            )
                            Text(
                                "光を迎えて",
                                fontSize = size.sp,
                                lineHeight = (size * 1.25f).sp,
                                color = p.color?.let { Color(it) } ?: accent,
                            )
                            Text(
                                "迎接微光",
                                color = spec.translation.color?.let { Color(it) } ?: accent,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                graph.style(p.raw)
                                pendingStyle = null
                            }
                        ) {
                            Text("应用主题")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingStyle = null }) { Text("取消") }
                    },
                )
            }
            pendingBackup?.let { backup ->
                AlertDialog(
                    onDismissRequest = { if (!restoringBackup) pendingBackup = null },
                    title = { Text("恢复本地备份？") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "合并 ${backup.first.size} 项资料，同 ID 项将被覆盖。" +
                                    if (s.prefs.consent) "恢复后需重新授权 AI 模型。" else "",
                            )
                            if (restoringBackup) LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    },
                    confirmButton = {
                        TextButton(
                            enabled = !restoringBackup,
                            onClick = {
                                if (restoringBackup) return@TextButton
                                restoringBackup = true
                                scope.launch {
                                    try {
                                        restoreBackup(graph, backup)
                                        graph.message("备份已恢复")
                                        pendingBackup = null
                                    } catch (e: Exception) {
                                        if (e is CancellationException) throw e
                                        report(e)
                                    } finally {
                                        restoringBackup = false
                                    }
                                }
                            }
                        ) {
                            Text(if (restoringBackup) "正在恢复…" else "确认恢复")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingBackup = null }, enabled = !restoringBackup) { Text("取消") }
                    },
                )
            }
        }
    }
}


@Composable
private fun Header(back: () -> Unit, info: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = back,
            modifier = Modifier.semantics { contentDescription = "返回上一级" },
        ) {
            Glyph("back")
        }
        Text(
            "LyricsFlow",
            fontSize = 19.sp,
            fontFamily = FontFamily.Serif,
            fontStyle = FontStyle.Italic,
        )
        Spacer(Modifier.weight(1f))
        IconButton(
            onClick = info,
            modifier = Modifier.size(40.dp).semantics { contentDescription = "关于 LyricsFlow" },
        ) {
            Glyph("info", Modifier.size(19.dp))
        }
    }
}


@Composable
internal fun Dock(page: String, onSelect: (String) -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(bottom = 12.dp, top = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface.copy(alpha = .88f),
            shadowElevation = 3.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = .16f)),
        ) {
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("home" to "首页", "my" to "我的").forEach { (id, label) ->
                    Row(
                        Modifier.clip(CircleShape)
                            .background(
                                if (page == id) MaterialTheme.colorScheme.primary
                                else Color.Transparent
                            )
                            .clickable { onSelect(id) }
                            .semantics {
                                selected = page == id
                                role = Role.Tab
                            }
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompositionLocalProvider(
                            LocalContentColor provides
                                if (page == id) MaterialTheme.colorScheme.onPrimary
                                else MaterialTheme.colorScheme.onSurface
                        ) {
                            Glyph(if (id == "home") "home" else "user", Modifier.size(19.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                label,
                                fontSize = 14.sp,
                                fontWeight = if (page == id) FontWeight.Bold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

