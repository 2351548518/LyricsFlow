@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.example.lyricsflow.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.*
import com.example.lyricsflow.core.*
import com.example.lyricsflow.data.*
import com.example.lyricsflow.overlay.LyricsOverlayService
import java.util.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import org.json.JSONObject

@Composable
fun PageTitle(title: String, subtitle: String = "") {
    Text(
        title,
        Modifier.padding(top = 16.dp, bottom = 8.dp),
        fontSize = 25.sp,
        fontWeight = FontWeight.SemiBold,
    )
    if (subtitle.isNotBlank())
        Text(
            subtitle,
            Modifier.padding(bottom = 22.dp),
            fontSize = 14.sp,
            lineHeight = 21.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
}

@Composable
private fun Section(text: String) {
    Text(
        text,
        Modifier.padding(top = 26.dp, bottom = 12.dp),
        fontSize = 13.sp,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.Bold,
        letterSpacing = 1.sp,
    )
}

@Composable
private fun SettingRow(title: String, sub: String = "", onClick: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 17.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (sub.isNotBlank())
                    Text(
                        sub,
                        Modifier.padding(top = 6.dp),
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
            }
            Spacer(Modifier.width(12.dp))
            Glyph("chevron", Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun Toggle(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .semantics(mergeDescendants = true) { stateDescription = if (checked) "已开启" else "已关闭" }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f).padding(end = 12.dp), fontSize = 15.sp)
        Switch(
            checked = checked,
            onCheckedChange = null,
            thumbContent = { Glyph(if (checked) "check" else "minus", Modifier.size(12.dp)) },
            colors =
                SwitchDefaults.colors(
                    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                    checkedTrackColor = MaterialTheme.colorScheme.primary,
                    checkedBorderColor = MaterialTheme.colorScheme.primary,
                    checkedIconColor = MaterialTheme.colorScheme.primary,
                    uncheckedThumbColor = MaterialTheme.colorScheme.onSurface,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    uncheckedBorderColor = MaterialTheme.colorScheme.outline,
                    uncheckedIconColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
        )
    }
}

@Composable
private fun Choice(labels: List<String>, selected: Int, change: (Int) -> Unit) {
    FlowChoiceRow(labels, selected, change)
}

@Composable
fun MyScreen(
    s: ScreenState,
    navigate: (String) -> Unit,
    preview: () -> Unit,
    live: () -> Unit,
    githubLogin: String = "",
    githubLastSync: Long = 0,
    checkUpdate: () -> Unit = {},
) {
    val syncLabel =
        remember(githubLogin, githubLastSync) {
            when {
                githubLogin.isBlank() -> ""
                githubLastSync <= 0 -> "尚未同步"
                else ->
                    "上次同步 · ${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(githubLastSync))}"
            }
        }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 16.dp)) {
        item {
            Surface(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border =
                    androidx.compose.foundation.BorderStroke(
                        1.dp,
                        MaterialTheme.colorScheme.outlineVariant,
                    ),
            ) {
                Column(Modifier.padding(22.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) {
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                GitHubAvatar(githubLogin)
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (githubLogin.isBlank()) "本地聆听者" else "@$githubLogin",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            if (syncLabel.isNotBlank())
                                Text(syncLabel, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
                        }
                    }
                }
            }
        }
        item { SettingRow("GitHub 同步") { navigate("github") } }
        item { SettingRow("本地歌词库") { navigate("library") } }
        item { SettingRow("导入、导出与备份") { navigate("data") } }
        item { SettingRow("个性化") { navigate("appearance") } }
        item { SettingRow("播放与悬浮窗") { navigate("permissions") } }
        item { SettingRow("歌词与评论来源") { navigate("sources") } }
        item { SettingRow("在线翻译") { navigate("translation") } }
        item {
            SettingRow(if (s.demo || s.browsing) "返回实时聆听" else "进入交互预览") {
                if (s.demo || s.browsing) live() else preview()
            }
        }
        item { SettingRow("检查更新", "当前版本 v${com.example.lyricsflow.BuildConfig.VERSION_NAME}", checkUpdate) }
        item { SettingRow("帮助与隐私") { navigate("help") } }
    }
}

@Composable
fun SearchSheet(
    graph: AppGraph,
    current: Track?,
    dismiss: () -> Unit,
    providers: List<Provider> = LYRIC_PROVIDERS,
    initialSource: Provider? = null,
    loadPage: suspend (Provider, String, Int, String, Track?) -> SearchPage =
        { provider, query, page, channel, track ->
            graph.api.searchPage(provider, query, page, channel = channel, current = track)
        },
    select: (Track) -> Unit,
) {
    key(current?.key) {
        val keyboard = LocalSoftwareKeyboardController.current
        val focusManager = LocalFocusManager.current
        var source by remember {
            mutableStateOf(
                (initialSource ?: graph.state.value.requestedSource ?: graph.state.value.source)
                    .takeIf { it in providers } ?: providers.first()
            )
        }
        var query by remember {
            mutableStateOf(current?.let { "${it.title} ${it.artist}" }.orEmpty())
        }
        var id by remember { mutableStateOf("") }
        var manual by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf("") }
        var rows by remember { mutableStateOf(emptyList<Track>()) }
        var expanded by remember { mutableStateOf(true) }
        var cursors by remember { mutableStateOf(emptyMap<String, Pair<Int, String>>()) }
        var signatures by remember { mutableStateOf(emptyMap<String, String>()) }
        var note by remember { mutableStateOf("") }
        var total by remember { mutableStateOf<Int?>(null) }
        var requestVersion by remember { mutableIntStateOf(0) }
        var searchJob by remember { mutableStateOf<Job?>(null) }
        val scope = rememberCoroutineScope()
        fun failureText(e: Exception) =
            e.message?.takeUnless { it.isBlank() || it == "Failed requirement." }
                ?: "请求未完成，请检查输入后重试，或切换来源。"
        fun invalidate() {
            requestVersion++
            searchJob?.cancel()
            busy = false
            error = ""
            rows = emptyList()
            cursors = emptyMap()
            signatures = emptyMap()
            total = null
            note = ""
        }
        fun request(block: suspend () -> List<Track>) {
            keyboard?.hide()
            focusManager.clearFocus()
            invalidate()
            val token = requestVersion
            searchJob = scope.launch {
                busy = true
                error = ""
                rows = emptyList()
                try {
                    val found = block()
                    if (token != requestVersion) return@launch
                    rows = found
                    if (rows.isEmpty()) error = "未返回候选，可简化关键词或使用歌曲链接／ID。"
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    if (token == requestVersion) error = failureText(e)
                } finally {
                    if (token == requestVersion) busy = false
                }
            }
        }
        fun search(append: Boolean = false) {
            if (busy || append && cursors.isEmpty()) return
            keyboard?.hide()
            focusManager.clearFocus()
            if (!append) invalidate()
            val token = requestVersion
            val provider = source
            val text = query.trim()
            val pending =
                if (append) cursors
                else SongSearch.queries(text, current, expanded).associateWith { 0 to "" }
            val oldRows = if (append) rows else emptyList()
            searchJob = scope.launch {
                busy = true
                error = ""
                val collected = oldRows.toMutableList()
                val next = pending.toMutableMap()
                val nextSignatures = signatures.toMutableMap()
                val notices = mutableListOf<String>()
                val failures = mutableListOf<String>()
                try {
                    for ((variant, cursor) in pending) {
                        try {
                            val result =
                                loadPage(provider, variant, cursor.first, cursor.second, current)
                            if (token != requestVersion) return@launch
                            val signature =
                                result.tracks.joinToString("|") { SongSearch.identity(it) }
                            val repeated = cursor.first > 0 && signature == nextSignatures[variant]
                            if (!repeated) collected += result.tracks
                            if (result.more && !repeated && cursor.first < 99)
                                next[variant] = cursor.first + 1 to result.channel
                            else next.remove(variant)
                            nextSignatures[variant] = signature
                            if (result.note.isNotBlank()) notices += result.note
                            if (variant == pending.keys.first() && !append) total = result.total
                            // Publish each successful query immediately, rather than wait for all
                            // aliases.
                            rows = SongSearch.rank(collected, text, current).take(300)
                            if (
                                provider in listOf(Provider.LRCLIB, Provider.AMLL) &&
                                    collected.isNotEmpty()
                            ) {
                                // LRCLIB aliases are fallbacks, not three unconditional round
                                // trips.
                                next.keys.retainAll(setOf(variant))
                                break
                            }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            failures += failureText(e)
                            if (provider in listOf(Provider.LRCLIB, Provider.AMLL)) break
                        }
                    }
                    if (token != requestVersion) return@launch
                    rows = SongSearch.rank(collected, text, current).take(300)
                    cursors = if (rows.size >= 300) emptyMap() else next
                    signatures = nextSignatures
                    note = notices.distinct().joinToString("\n")
                    error = failures.distinct().joinToString("\n")
                    if (rows.isEmpty() && error.isBlank()) error = "未返回候选，可尝试歌名片段、歌手或歌曲链接。"
                } finally {
                    if (token == requestVersion) busy = false
                }
            }
        }
        ModalBottomSheet(
            onDismissRequest = dismiss,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 0.dp,
        ) {
            FlowSheetSystemBars()
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = 780.dp)
                    .imePadding()
                    .padding(horizontal = 24.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text("寻找这首歌", Modifier.padding(bottom = 16.dp), fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                FlowProviderRow(providers, source) {
                    source = it
                    invalidate()
                }
                OutlinedTextField(
                    query,
                    {
                        query = it
                        invalidate()
                    },
                    label = { Text("歌曲 / 歌手") },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    singleLine = true,
                )
                FlowButton(
                    onClick = { search() },
                    enabled = !busy && query.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (busy) "正在搜索…" else "搜索歌曲")
                }
                Toggle("扩展歌名与别名", expanded) {
                    expanded = it
                    invalidate()
                }
                TextButton(onClick = { manual = !manual }) {
                    Text(if (manual) "收起手动绑定" else "使用歌曲链接／ID 绑定")
                }
                if (manual) {
                    OutlinedTextField(
                        id,
                        { id = it },
                        label = {
                            Text(
                                when (source) {
                                    Provider.QQ -> "songmid / 歌曲链接"
                                    Provider.LRCLIB -> "LRCLIB 记录 ID / 链接"
                                    Provider.AMLL -> "AMLL 文件名 / 平台 ID / 链接"
                                    else -> "歌曲 ID / 链接"
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        singleLine = true,
                    )
                    FlowOutlinedButton(
                        onClick = {
                            request {
                                val value = id.trim()
                                if (source == Provider.AMLL)
                                    return@request listOf(graph.api.resolveAmll(value))
                                val key =
                                    if (value.startsWith("http")) {
                                        val uri = Uri.parse(value)
                                        val hosts =
                                            when (source) {
                                                Provider.QQ -> listOf("y.qq.com")
                                                Provider.NETEASE ->
                                                    listOf("music.163.com", "m.music.163.com")
                                                else -> listOf("lrclib.net", "www.lrclib.net")
                                            }
                                        require(uri.host in hosts) {
                                            "仅支持平台歌曲链接"
                                        }
                                        if (source == Provider.QQ)
                                            Regex("[A-Za-z0-9]{14}").find(value)?.value
                                                ?: error("链接中未找到 songmid")
                                        else if (source == Provider.NETEASE)
                                            Regex("(?:id=|song/)([0-9]+)")
                                                .find(value)
                                                ?.groupValues
                                                ?.get(1) ?: error("链接中未找到歌曲 ID")
                                        else
                                            Regex("/api/get/([0-9]+)")
                                                .find(uri.path.orEmpty())
                                                ?.groupValues
                                                ?.get(1) ?: error("链接中未找到 LRCLIB 记录 ID")
                                    } else value
                                listOf(
                                    when (source) {
                                        Provider.QQ -> graph.api.resolveQQ(key)
                                        Provider.NETEASE -> graph.api.resolveNet(key)
                                        else -> graph.api.resolveLrc(key)
                                    }
                                )
                            }
                        },
                        enabled = !busy && id.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("读取歌曲信息")
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 12.dp))
                if (error.isNotBlank())
                    Text(
                        error,
                        Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 13.sp,
                    )
                if (note.isNotBlank())
                    Text(note, fontSize = 12.sp, modifier = Modifier.padding(vertical = 8.dp))
                if (rows.isNotEmpty())
                    Text(
                        "已显示 ${rows.size} 首" +
                            if (rows.size >= 300) " · 请缩小搜索范围"
                            else total?.let { " · 原关键词约 $it 首" }.orEmpty(),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                if (rows.isNotEmpty() && cursors.isNotEmpty())
                    FlowOutlinedButton(
                        onClick = { search(true) },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (error.isNotBlank()) "重试加载" else "加载更多候选")
                    }
                if (rows.isNotEmpty()) Spacer(Modifier.height(16.dp))
                rows.forEach { t ->
                    SettingRow(
                        t.title,
                        "${t.artist} · ${t.album}\n${time(t.duration)} · ${t.provider.label}" +
                            graph.api.lyricHint(t).let { if (it.isBlank()) "" else "\n$it" },
                    ) {
                        select(t)
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
fun CommentsScreen(graph: AppGraph, pinned: Track?, initial: Track?, back: () -> Unit) {
    val scope = rememberCoroutineScope()
    val current by graph.state.collectAsState()
    var provider by remember {
        mutableStateOf(
            runCatching { Provider.valueOf(graph.commentPreference(pinned?.key.orEmpty())) }
                .getOrNull()
                ?.takeIf { it in listOf(Provider.QQ, Provider.NETEASE) }
                ?: initial?.provider?.takeIf { it in listOf(Provider.QQ, Provider.NETEASE) }
                ?: Provider.QQ
        )
    }
    var hot by remember { mutableStateOf(true) }
    var comments by remember { mutableStateOf(emptyList<Comment>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var more by remember { mutableStateOf(false) }
    var page by remember { mutableIntStateOf(0) }
    var cursor by remember { mutableStateOf("") }
    var binding by remember { mutableStateOf(initial.takeIf { pinned == null }) }
    var search by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    var selectedJob by remember { mutableStateOf<Job?>(null) }
    fun fetch(reset: Boolean = false, force: Boolean = false) {
        selectedJob?.cancel()
        val token = ++version
        selectedJob = scope.launch {
            busy = true
            error = ""
            try {
                var t = binding?.takeIf { it.provider == provider }
                if (t == null && pinned != null) {
                    t =
                        graph.commentBinding(pinned, provider)
                            ?: SongSearch.automatic(
                                pinned,
                                graph.api.searchExpanded(
                                    provider,
                                    "${pinned.title} ${pinned.artist}",
                                    pinned,
                                ),
                            )
                }
                if (t == null) throw ApiFailure("请先为此来源匹配歌曲。预览示例没有真实平台评论。")
                if (token != version) return@launch
                binding = t
                val result =
                    graph.api.comments(
                        t,
                        hot,
                        if (reset) 0 else page,
                        if (reset) "" else cursor,
                        force,
                    )
                if (token != version) return@launch
                val old = if (reset) emptyList() else comments
                val next = (old + result.comments).distinctBy { it.id }
                val advancing = reset || result.cursor.isBlank() || result.cursor != cursor
                more = result.more && next.size > old.size && advancing
                comments = next
                cursor = result.cursor
                page = if (reset) 1 else page + 1
                if (comments.isEmpty()) error = "这首歌暂时没有${if(hot)"热门" else "最新"}评论。"
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (token == version) error = e.message ?: "评论加载失败"
            } finally {
                if (token == version) busy = false
            }
        }
    }
    LaunchedEffect(provider, hot, revision) {
        graph.commentPreference(pinned?.key.orEmpty(), provider.name)
        comments = emptyList()
        page = 0
        cursor = ""
        more = false
        fetch(true)
    }
    DisposableEffect(Unit) { onDispose { selectedJob?.cancel() } }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { PageTitle("听听共鸣", pinned?.let { "${it.title} · ${it.artist}" }.orEmpty()) }
        if (pinned != null && current.playback.track?.key != pinned.key)
            item {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("播放已切换，当前显示原歌曲评论", Modifier.padding(14.dp), fontSize = 12.sp)
                }
            }
        item {
            Choice(listOf("QQ 音乐", "网易云音乐"), if (provider == Provider.QQ) 0 else 1) {
                provider = if (it == 0) Provider.QQ else Provider.NETEASE
                binding = null
            }
        }
        item {
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                FlowChoiceChip("热门", hot) { hot = true }
                FlowChoiceChip("最新", !hot) { hot = false }
                TextButton(onClick = { search = true }) { Text("匹配此来源", fontSize = 12.sp) }
                IconButton(
                    onClick = { fetch(true, true) },
                    enabled = !busy,
                    modifier = Modifier.semantics { contentDescription = "刷新评论" },
                ) {
                    Glyph("refresh", Modifier.size(18.dp))
                }
            }
        }
        items(comments, key = { provider.name + it.id }) { c -> FlowCommentCard(c) }
        if (busy)
            item {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(25.dp), strokeWidth = 2.dp)
                }
            }
        if (error.isNotBlank())
            item {
                Text(
                    error,
                    Modifier.padding(vertical = 20.dp),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowOutlinedButton(onClick = { fetch(comments.isEmpty(), true) }) { Text("重试") }
            }
        if (more && !busy)
            item {
                TextButton(onClick = { fetch() }, modifier = Modifier.fillMaxWidth()) {
                    Text("加载更多")
                }
            }
    }
    if (search)
        SearchSheet(
            graph,
            pinned,
            { search = false },
            providers = listOf(Provider.QQ, Provider.NETEASE),
            initialSource = provider,
        ) { t ->
            if (t.provider != provider) {
                provider = t.provider
            }
            binding = t
            scope.launch {
                if (pinned != null) graph.bindComments(pinned, t)
            }
            search = false
            revision++
        }
}

@Composable
fun Appearance(
    s: ScreenState,
    graph: AppGraph,
    style: StyleSpec?,
    import: () -> Unit,
    export: () -> Unit,
    apply: (StyleSpec) -> Unit,
    background: () -> Unit,
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageTitle("个性化")
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(Modifier.fillMaxWidth().padding(24.dp)) {
                if (s.prefs.romanization)
                    Text("hikari o mukaete", Modifier.testTag("size-preview-romanization").padding(bottom = 5.dp),
                        fontSize = s.prefs.romanizationSize.sp, lineHeight = (s.prefs.romanizationSize * 1.3f).sp)
                Text(
                    "光を迎えて",
                    modifier = Modifier.testTag("size-preview-original"),
                    fontSize = s.prefs.fontSize.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = (s.prefs.fontSize * 1.3f).sp,
                )
                if (s.prefs.translation)
                    Text("迎接微光", Modifier.testTag("size-preview-translation").padding(top = 12.dp),
                        fontSize = s.prefs.translationSize.sp, lineHeight = (s.prefs.translationSize * 1.4f).sp)
            }
        }
        Section("歌词排版")
        Choice(listOf("经典滚动", "自由排版"), if (s.prefs.free) 1 else 0) {
            graph.preferences(s.prefs.copy(free = it == 1))
        }
        @Composable
        fun sizeControl(label: String, tag: String, size: Float, range: ClosedFloatingPointRange<Float>, change: (Float) -> Unit) {
            Text("$label · ${size.roundToInt()} sp", Modifier.padding(top = 18.dp), fontSize = 14.sp)
            Slider(value = size.coerceIn(range.start, range.endInclusive), onValueChange = change,
                valueRange = range, modifier = Modifier.testTag(tag).semantics { contentDescription = label })
        }
        sizeControl("原文字号", "original-size", s.prefs.fontSize, 16f..48f) {
            graph.preferences(s.prefs.copy(fontSize = it))
        }
        sizeControl("翻译字号", "translation-size", s.prefs.translationSize, 8f..48f) {
            graph.preferences(s.prefs.copy(translationSize = it))
        }
        sizeControl("罗马音字号", "romanization-size", s.prefs.romanizationSize, 8f..40f) {
            graph.preferences(s.prefs.copy(romanizationSize = it))
        }
        Toggle("显示中文译文", s.prefs.translation) { graph.preferences(s.prefs.copy(translation = it)) }
        Toggle("显示罗马音", s.prefs.romanization) {
            graph.preferences(s.prefs.copy(romanization = it))
        }
        Section("色彩与显示")
        val paletteValues = listOf(4, 0, 1, 2, 3)
        Choice(listOf("跟随封面", "苔绿", "陶土", "雾紫", "海蓝"), paletteValues.indexOf(s.prefs.palette)) {
            graph.preferences(s.prefs.copy(palette = paletteValues[it]))
        }
        Spacer(Modifier.height(8.dp))
        Choice(
            listOf("跟随系统", "浅色", "深色"),
            listOf("system", "light", "dark").indexOf(s.prefs.dark),
        ) {
            graph.preferences(s.prefs.copy(dark = listOf("system", "light", "dark")[it]))
        }
        Toggle("减少动态效果", s.prefs.reduced) { graph.preferences(s.prefs.copy(reduced = it)) }
        Toggle("动画网状渐变", s.prefs.coverMesh) {
            graph.preferences(s.prefs.copy(coverMesh = it))
        }
        Section("歌词背景")
        val backgroundValues = listOf("cover", "color", "custom", "mesh")
        Choice(
            listOf("专辑封面", "纯色", "自定义图片", "网状渐变"),
            backgroundValues.indexOf(s.prefs.background),
        ) {
            val value = backgroundValues[it]
            if (value == "custom") background()
            else graph.preferences(s.prefs.copy(background = value))
        }
        Text(
            "封面模糊程度 · ${s.prefs.coverBlur.roundToInt()}",
            Modifier.padding(top = 12.dp),
            fontSize = 14.sp,
        )
        Slider(
            value = s.prefs.coverBlur.coerceIn(0f, 24f),
            onValueChange = { graph.preferences(s.prefs.copy(coverBlur = it)) },
            valueRange = 0f..24f,
            steps = 23,
            modifier =
                Modifier.testTag("cover-blur-slider").semantics { contentDescription = "封面模糊程度" },
        )
        Section("主题文件")
        Text(style?.let { "当前主题：${it.name}" } ?: "当前主题：内置柔和", fontSize = 13.sp)
        Row {
            TextButton(onClick = import) { Text("导入并预览") }
            TextButton(onClick = export) { Text("导出主题") }
            TextButton(onClick = { apply(StyleCodec.parse(StyleCodec.preset())) }) { Text("重置主题") }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun PermissionSettings(s: ScreenState, graph: AppGraph, overlay: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageTitle("播放与悬浮窗")
        SettingRow("播放状态权限") {
            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        val live = !s.demo && !s.browsing && s.playback.track != null
        SettingRow(
            if (live) "已连接 ${playbackAppName(s.playback.packageName)}" else "等待本机播放器",
            if (live)
                "${s.playback.track!!.title} · ${if (s.playback.playing) "正在播放" else "已暂停"}"
            else "开启播放状态权限后播放歌曲",
        ) {
            graph.live()
            graph.playback.connect()
        }
        Section("优先音乐 App")
        val pkgs = listOf("", "com.spotify.music", "com.tencent.qqmusic", "com.netease.cloudmusic")
        Choice(
            listOf("自动", "Spotify", "QQ 音乐", "网易云"),
            pkgs.indexOf(s.prefs.playbackApp).coerceAtLeast(0),
        ) {
            graph.preferences(s.prefs.copy(playbackApp = pkgs[it]))
        }
        Section("桌面悬浮窗")
        Toggle("开启悬浮歌词", s.overlay) { overlay() }
        if (s.overlay)
            SettingRow(if (s.locked) "解锁悬浮窗" else "锁定并穿透悬浮窗") {
                context.startService(
                    Intent(context, LyricsOverlayService::class.java)
                        .setAction(LyricsOverlayService.LOCK)
                )
            }
        Text(
            "悬浮字号 · ${s.prefs.overlaySize.toInt()} sp",
            Modifier.padding(top = 16.dp),
            fontSize = 14.sp,
        )
        Slider(
            value = s.prefs.overlaySize.coerceIn(12f, 48f),
            onValueChange = { graph.preferences(s.prefs.copy(overlaySize = it)) },
            valueRange = 12f..48f,
        )
        Text("背景不透明度 · ${(s.prefs.overlayAlpha*100).toInt()}%", fontSize = 14.sp)
        Slider(
            value = s.prefs.overlayAlpha.coerceIn(0f, 1f),
            onValueChange = { graph.preferences(s.prefs.copy(overlayAlpha = it)) },
            valueRange = 0f..1f,
        )
        OverlayColorSettings(s, graph)
        Toggle("悬浮窗显示译文", s.prefs.overlayTranslation) {
            graph.preferences(s.prefs.copy(overlayTranslation = it))
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun TranslationSettings(s: ScreenState, graph: AppGraph) {
    var url by remember { mutableStateOf(s.prefs.translationUrl) }
    var model by remember { mutableStateOf(s.prefs.model) }
    var key by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(s.prefs.consent) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        PageTitle("在线翻译")
        OutlinedTextField(
            url,
            { url = it },
            label = { Text("OpenAI 兼容 API 地址") },
            placeholder = { Text("https://api.example.com/v1") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        OutlinedTextField(
            model,
            { model = it },
            label = { Text("模型名称") },
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            singleLine = true,
        )
        OutlinedTextField(
            key,
            { key = it },
            label = { Text("API Key（留空保留）") },
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            singleLine = true,
        )
        Toggle("同意发送歌词以翻译和注音，服务可能收费", consent) { consent = it }
        FlowButton(
            onClick = {
                runCatching {
                    require(url.isBlank() || Uri.parse(url).scheme == "https") { "仅支持 HTTPS" }
                    if (key.isNotBlank()) graph.secrets.write(key.trim())
                    graph.preferences(
                        s.prefs.copy(
                            translationUrl = url.trim().trimEnd('/'),
                            model = model.trim(),
                            consent = consent,
                            autoTranslate = consent,
                        )
                    )
                    key = ""
                    graph.message("翻译配置已保存")
                }
                    .onFailure { graph.message(it.message ?: "配置无效") }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("保存并${if(consent)"启用自动翻译" else "关闭翻译授权"}")
        }
        Toggle("自动翻译缺失的译文", s.prefs.autoTranslate) {
            graph.preferences(s.prefs.copy(autoTranslate = it))
        }
        FlowOutlinedButton(
            onClick = {
                val captured = graph.state.value
                val lyrics = captured.lyrics
                val tk = captured.playback.track?.key
                scope.launch {
                    busy = true
                    try {
                        val rows = graph.translate(captured)
                        val applied =
                            lyrics != null &&
                                tk != null &&
                                graph.applyTranslation(rows, lyrics.hash, tk, lyrics.source)
                        graph.message(if (applied) "译文已完成并缓存" else "歌曲或来源已切换，未覆盖当前歌词")
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        graph.message(e.message ?: "翻译失败")
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && s.lyrics != null,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (busy) "正在翻译…" else "翻译当前歌词中的缺失译文")
        }
        TextButton(
            onClick = {
                graph.secrets.write("")
                graph.preferences(s.prefs.copy(consent = false))
                graph.message("API Key 已清除")
            }
        ) {
            Text("清除 API Key 并撤回同意")
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
fun SourceSettings(s: ScreenState, graph: AppGraph, search: () -> Unit) {
    var url by remember { mutableStateOf(s.prefs.gateway) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState())) {
        PageTitle("歌词与评论来源")
        SettingRow("搜索与手动匹配", onClick = search)
        Section("网易云网关")
        OutlinedTextField(
            url,
            { url = it },
            label = { Text("HTTPS 地址") },
            supportingText = { Text("兼容 api-enhanced · 留空直连") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
        )
        Spacer(Modifier.height(16.dp))
        FlowButton(
            onClick = {
                if (url.isBlank() || Uri.parse(url).scheme == "https") {
                    graph.preferences(s.prefs.copy(gateway = url.trim().trimEnd('/')))
                    graph.message("来源配置已保存")
                } else graph.message("仅支持 HTTPS 服务")
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("保存来源设置")
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun DataSettings(
    graph: AppGraph,
    import: () -> Unit,
    restore: () -> Unit,
    backup: () -> Unit,
    export: (Boolean) -> Unit,
) {
    var confirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageTitle("数据与文件")
        SettingRow("导入歌词", "LRC · YRC · TTML · .lflyrics.json", import)
        SettingRow("导出当前歌词包") { export(false) }
        SettingRow("导出当前 LRC") { export(true) }
        SettingRow("导出本地备份", onClick = backup)
        SettingRow("恢复本地备份", onClick = restore)
        SettingRow("清理网络缓存") { confirm = true }
    }
    if (confirm)
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("清理网络缓存？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch(Dispatchers.IO) { graph.store.clearCache() }
                        confirm = false
                        graph.message("网络缓存已清理")
                    }
                ) {
                    Text("清理")
                }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } },
        )
}

@Composable
fun Library(graph: AppGraph, open: (Track, Lyrics) -> Unit) {
    var rows by remember { mutableStateOf(emptyList<Pair<Track, Lyrics>>()) }
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<Track?>(null) }
    LaunchedEffect(Unit) {
        rows =
            withContext(Dispatchers.IO) {
                graph.store.all("saved").mapNotNull { (_, b) ->
                    runCatching {
                        val o = JSONObject(b)
                        readTrack(o.getJSONObject("track")) to readLyrics(o.getJSONObject("lyrics"))
                    }
                        .getOrNull()
                }
            }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item { PageTitle("本地歌词库") }
        if (rows.isEmpty())
            item {
                Text(
                    "暂无已保存歌词",
                    fontSize = 14.sp,
                    lineHeight = 24.sp,
                    modifier = Modifier.padding(vertical = 30.dp),
                )
            }
        items(rows, key = { it.first.key }) { (t, l) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SettingRow(t.title, "${t.artist} · ${l.lines.size} 行 · ${l.source.label}") {
                        open(t, l)
                    }
                }
                FlowOutlinedButton(
                    onClick = { deleting = t },
                    modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                ) { Text("删除", fontSize = 12.sp) }
            }
        }
    }
    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("从歌词库移除「${t.title}」？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch {
                            graph.removeSaved(t)
                            rows = rows.filter { it.first.key != t.key }
                            deleting = null
                        }
                    }
                ) {
                    Text("移除")
                }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("取消") } },
        )
    }
}

@Composable
fun HelpScreen() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        PageTitle("帮助与隐私")
        Section("播放与歌词")
        Text(
            "在「播放与悬浮窗」开启通知使用权后播放歌曲。自动匹配依次查询 QQ 音乐、网易云、AMLL、LRCLIB，优先恢复逐曲选择。",
            fontSize = 14.sp,
            lineHeight = 26.sp,
        )
        Section("数据与隐私")
        Text(
            "播放状态权限用于读取音乐会话的歌曲与进度。授权后，歌词可发送至你配置的服务以生成译文和注音。API Key 和 GitHub Token 加密保存在本机。",
            fontSize = 13.sp,
            lineHeight = 24.sp,
        )
        Section("来源与同步")
        Text(
            "QQ 音乐与网易云使用非官方接口。配置网易云网关后，歌曲查询会发送到该网关。GitHub 同步由你手动确认，资料保存到所选私有仓库。",
            fontSize = 13.sp,
            lineHeight = 24.sp,
        )
        Spacer(Modifier.height(24.dp))
    }
}
