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
import androidx.compose.runtime.saveable.rememberSaveable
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
        Modifier.padding(top = 16.dp, bottom = 8.dp).semantics { heading() },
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
internal fun SettingsPage(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        PageTitle(title)
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
internal fun SettingsSection(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null)
                Text(
                    title,
                    Modifier.semantics { heading() },
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            content()
        }
    }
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
            .heightIn(min = 48.dp)
            .padding(vertical = 6.dp),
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
private fun SettingSlider(
    label: String,
    displayValue: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text("$label · $displayValue", fontSize = 14.sp)
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        )
    }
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
        item { SettingRow("AI 模型与功能") { navigate("ai-settings") } }
        item {
            SettingRow(if (s.demo || s.browsing) "返回实时聆听" else "进入交互预览") {
                if (s.demo || s.browsing) live() else preview()
            }
        }
        item { SettingRow("检查更新", "当前版本 v${com.example.lyricsflow.BuildConfig.VERSION_NAME}", checkUpdate) }
        item { SettingRow("帮助与隐私") { navigate("help") } }
    }
}

private enum class SearchOperation { SEARCH, READ_LINK, LOAD_MORE }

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
        var source by rememberSaveable {
            mutableStateOf(
                (initialSource ?: graph.state.value.requestedSource ?: graph.state.value.source)
                    .takeIf { it in providers } ?: providers.first()
            )
        }
        var query by rememberSaveable {
            mutableStateOf(current?.let { "${it.title} ${it.artist}" }.orEmpty())
        }
        var id by rememberSaveable { mutableStateOf("") }
        var manual by rememberSaveable { mutableStateOf(false) }
        var operation by remember { mutableStateOf<SearchOperation?>(null) }
        var error by remember { mutableStateOf("") }
        var rows by remember { mutableStateOf(emptyList<Track>()) }
        var expanded by rememberSaveable { mutableStateOf(true) }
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
            operation = null
            error = ""
            rows = emptyList()
            cursors = emptyMap()
            signatures = emptyMap()
            total = null
            note = ""
        }
        fun request(block: suspend () -> List<Track>) {
            if (operation != null) return
            keyboard?.hide()
            focusManager.clearFocus()
            invalidate()
            val token = requestVersion
            operation = SearchOperation.READ_LINK
            searchJob = scope.launch {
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
                    if (token == requestVersion) operation = null
                }
            }
        }
        fun search(append: Boolean = false) {
            if (operation != null || append && cursors.isEmpty()) return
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
            operation = if (append) SearchOperation.LOAD_MORE else SearchOperation.SEARCH
            searchJob = scope.launch {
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
                            // Publish each successful query while aliases are still being fetched.
                            if (!repeated && result.tracks.isNotEmpty()) {
                                val ranked = withContext(Dispatchers.Default) {
                                    SongSearch.rank(collected, text, current).take(300)
                                }
                                if (token != requestVersion) return@launch
                                rows = ranked
                            }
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
                    cursors = if (rows.size >= 300) emptyMap() else next
                    signatures = nextSignatures
                    note = notices.distinct().joinToString("\n")
                    error = failures.distinct().joinToString("\n")
                    if (rows.isEmpty() && error.isBlank()) error = "未返回候选，可尝试歌名片段、歌手或歌曲链接。"
                } finally {
                    if (token == requestVersion) operation = null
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
            LazyColumn(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(max = 780.dp)
                    .imePadding()
                    .testTag("search-results"),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 28.dp),
            ) {
                item("form") {
                    Column {
                        Text("寻找这首歌", Modifier.padding(bottom = 16.dp).semantics { heading() }, fontSize = 25.sp, fontWeight = FontWeight.SemiBold)
                        FlowProviderRow(providers, source) {
                            if (source != it) {
                                source = it
                                invalidate()
                            }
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
                            enabled = operation == null && query.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                        ) {
                            if (operation == SearchOperation.SEARCH) {
                                CircularProgressIndicator(
                                    Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (operation == SearchOperation.SEARCH) "正在搜索…" else "搜索歌曲")
                        }
                        Toggle("扩展歌名与别名", expanded) {
                            expanded = it
                            invalidate()
                        }
                        FlowOutlinedButton(onClick = { manual = !manual }, modifier = Modifier.fillMaxWidth()) {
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
                                enabled = operation == null && id.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                            ) {
                                Text(if (operation == SearchOperation.READ_LINK) "正在读取…" else "读取歌曲信息")
                            }
                        }
                    }
                }
                if (error.isNotBlank() || note.isNotBlank() || rows.isNotEmpty())
                    item("summary") {
                        Column(
                            Modifier.fillMaxWidth().padding(top = 12.dp, bottom = if (rows.isEmpty()) 0.dp else 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (error.isNotBlank())
                                Text(error, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                            if (note.isNotBlank())
                                Text(note, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                            if (rows.isNotEmpty()) {
                                Text(
                                    "已显示 ${rows.size} 首" +
                                        if (rows.size >= 300) " · 请缩小搜索范围"
                                        else total?.let { " · 原关键词约 $it 首" }.orEmpty(),
                                    fontSize = 12.sp,
                                )
                                if (cursors.isNotEmpty())
                                    FlowOutlinedButton(
                                        onClick = { search(true) },
                                        enabled = operation == null,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Text(
                                            when {
                                                operation == SearchOperation.LOAD_MORE -> "正在加载…"
                                                error.isNotBlank() -> "重试加载"
                                                else -> "加载更多候选"
                                            },
                                        )
                                    }
                            }
                        }
                    }
                items(rows, key = { "track:${SongSearch.identity(it)}" }) { t ->
                    val credit = listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" · ")
                    val recordSource = if (t.duration > 0) "${time(t.duration)} · ${t.provider.label}" else t.provider.label
                    val details = listOf(credit, recordSource, graph.api.lyricHint(t))
                        .filter { it.isNotBlank() }
                        .joinToString("\n")
                    SettingRow(t.title, details) { select(t) }
                }
            }
        }
    }
}

private data class CommentLoadFailure(val message: String, val reset: Boolean)

@Composable
fun CommentsScreen(
    graph: AppGraph,
    pinned: Track?,
    initial: Track?,
    loadComments: suspend (Track, Boolean, Int, String, Boolean) -> CommentPage = graph.api::comments,
) {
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
    var failure by remember { mutableStateOf<CommentLoadFailure?>(null) }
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
            failure = null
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
                if (token != version) return@launch
                binding = t
                if (t == null) return@launch
                val result =
                    loadComments(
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
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                if (token == version)
                    failure = CommentLoadFailure(e.message?.takeIf { it.isNotBlank() } ?: "评论加载失败", reset)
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
    val failedRequest = failure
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
            Choice(listOf("QQ 音乐", "网易云"), if (provider == Provider.QQ) 0 else 1) {
                val selectedProvider = if (it == 0) Provider.QQ else Provider.NETEASE
                if (provider != selectedProvider) {
                    provider = selectedProvider
                    binding = null
                }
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
                FlowOutlinedButton(
                    onClick = { search = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                ) { Text("匹配此来源", fontSize = 12.sp) }
                IconButton(
                    onClick = { fetch(true, true) },
                    enabled = !busy && (pinned != null || binding != null),
                    modifier = Modifier.semantics { contentDescription = "刷新评论" },
                ) {
                    Glyph("refresh", Modifier.size(18.dp))
                }
            }
        }
        items(comments, key = { provider.name + it.id }) { c -> FlowCommentCard(c) }
        when {
            busy ->
                item {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.size(25.dp), strokeWidth = 2.dp)
                    }
                }
            failedRequest != null ->
                item {
                    SettingsSection {
                        Text(failedRequest.message, color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                        FlowOutlinedButton(
                            onClick = { fetch(failedRequest.reset, force = true) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (failedRequest.reset) "重试" else "重试加载") }
                    }
                }
            comments.isEmpty() ->
                item {
                    SettingsSection {
                        Text(
                            when {
                                binding == null -> "该来源尚未匹配歌曲"
                                hot -> "暂无热门评论"
                                else -> "暂无最新评论"
                            },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                        )
                    }
                }
            more ->
                item {
                    FlowOutlinedButton(onClick = { fetch() }, modifier = Modifier.fillMaxWidth()) {
                        Text("加载更多")
                    }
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
    motionContext: () -> Unit = {},
) {
    val prefs = s.prefs
    SettingsPage("个性化") {
        SettingsSection {
            if (prefs.romanization)
                Text(
                    "hikari o mukaete",
                    Modifier.testTag("size-preview-romanization"),
                    fontSize = prefs.romanizationSize.sp,
                    lineHeight = (prefs.romanizationSize * 1.3f).sp,
                )
            Text(
                "光を迎えて",
                Modifier.testTag("size-preview-original"),
                fontSize = prefs.fontSize.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = (prefs.fontSize * 1.3f).sp,
            )
            if (prefs.translation)
                Text(
                    "迎接微光",
                    Modifier.testTag("size-preview-translation"),
                    fontSize = prefs.translationSize.sp,
                    lineHeight = (prefs.translationSize * 1.4f).sp,
                )
        }
        SettingsSection("歌词排版") {
            Choice(listOf("经典滚动", "自由排版"), if (prefs.free) 1 else 0) {
                graph.preferences(prefs.copy(free = it == 1))
            }
            SettingSlider(
                "原文字号",
                "${prefs.fontSize.roundToInt()} sp",
                prefs.fontSize,
                16f..48f,
                Modifier.testTag("original-size"),
            ) {
                graph.preferences(prefs.copy(fontSize = it))
            }
            SettingSlider(
                "翻译字号",
                "${prefs.translationSize.roundToInt()} sp",
                prefs.translationSize,
                8f..48f,
                Modifier.testTag("translation-size"),
            ) {
                graph.preferences(prefs.copy(translationSize = it))
            }
            SettingSlider(
                "罗马音字号",
                "${prefs.romanizationSize.roundToInt()} sp",
                prefs.romanizationSize,
                8f..40f,
                Modifier.testTag("romanization-size"),
            ) {
                graph.preferences(prefs.copy(romanizationSize = it))
            }
            HorizontalDivider()
            Column {
                Toggle("显示中文译文", prefs.translation) { graph.preferences(prefs.copy(translation = it)) }
                Toggle("显示罗马音", prefs.romanization) { graph.preferences(prefs.copy(romanization = it)) }
            }
            HorizontalDivider()
            Toggle("歌曲专属歌词动效", prefs.songMotion) {
                graph.preferences(prefs.copy(songMotion = it))
            }
            if (prefs.songMotion && s.playback.track != null) {
                FlowOutlinedButton(onClick = motionContext, modifier = Modifier.fillMaxWidth()) {
                    Text("曲风与歌曲背景")
                }
            }
        }
        SettingsSection("色彩与显示") {
            val paletteValues = listOf(4, 0, 1, 2, 3)
            Choice(listOf("跟随封面", "苔绿", "陶土", "雾紫", "海蓝"), paletteValues.indexOf(prefs.palette)) {
                graph.preferences(prefs.copy(palette = paletteValues[it]))
            }
            val displayModes = listOf("system", "light", "dark")
            Choice(listOf("跟随系统", "浅色", "深色"), displayModes.indexOf(prefs.dark)) {
                graph.preferences(prefs.copy(dark = displayModes[it]))
            }
            HorizontalDivider()
            Column {
                Toggle("减少动态效果", prefs.reduced) { graph.preferences(prefs.copy(reduced = it)) }
                Toggle("动画网状渐变", prefs.coverMesh) { graph.preferences(prefs.copy(coverMesh = it)) }
            }
        }
        SettingsSection("歌词背景") {
            val backgroundValues = listOf("cover", "color", "custom", "mesh")
            Choice(listOf("专辑封面", "纯色", "自定义图片", "网状渐变"), backgroundValues.indexOf(prefs.background)) {
                val value = backgroundValues[it]
                if (value == "custom") background()
                else graph.preferences(prefs.copy(background = value))
            }
            SettingSlider(
                "封面模糊程度",
                prefs.coverBlur.roundToInt().toString(),
                prefs.coverBlur,
                0f..24f,
                Modifier.testTag("cover-blur-slider"),
                steps = 23,
            ) {
                graph.preferences(prefs.copy(coverBlur = it))
            }
        }
        SettingsSection("主题文件") {
            Text(
                "当前主题 · ${style?.name ?: "内置柔和"}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
            FlowButton(onClick = import, modifier = Modifier.fillMaxWidth()) {
                Text("导入并预览")
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowOutlinedButton(onClick = export, modifier = Modifier.weight(1f)) {
                    Text("导出主题")
                }
                FlowOutlinedButton(
                    onClick = { apply(StyleCodec.parse(StyleCodec.preset())) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("重置主题")
                }
            }
        }
    }
}

@Composable
fun PermissionSettings(s: ScreenState, graph: AppGraph, overlay: () -> Unit) {
    val context = LocalContext.current
    val prefs = s.prefs
    SettingsPage("播放与悬浮窗") {
        Column {
            SettingRow("播放状态权限") {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }
            val track = s.playback.track?.takeUnless { s.demo || s.browsing }
            SettingRow(
                if (track != null) "已连接 ${playbackAppName(s.playback.packageName)}" else "等待本机播放器",
                if (track != null)
                    "${track.title} · ${if (s.playback.playing) "正在播放" else "已暂停"}"
                else "开启播放状态权限后播放歌曲",
            ) {
                graph.live()
                graph.playback.connect()
            }
        }
        SettingsSection("优先音乐 App") {
            val packages = listOf("", "com.spotify.music", "com.tencent.qqmusic", "com.netease.cloudmusic")
            Choice(
                listOf("自动", "Spotify", "QQ 音乐", "网易云"),
                packages.indexOf(prefs.playbackApp).coerceAtLeast(0),
            ) {
                graph.preferences(prefs.copy(playbackApp = packages[it]))
            }
        }
        SettingsSection("桌面悬浮窗") {
            Column {
                Toggle("开启悬浮歌词", s.overlay, onChange = { overlay() })
                Toggle("悬浮窗显示译文", prefs.overlayTranslation) {
                    graph.preferences(prefs.copy(overlayTranslation = it))
                }
            }
            if (s.overlay)
                FlowOutlinedButton(
                    onClick = {
                        context.startService(
                            Intent(context, LyricsOverlayService::class.java).setAction(LyricsOverlayService.LOCK)
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (s.locked) "解锁悬浮窗" else "锁定并穿透悬浮窗")
                }
            HorizontalDivider()
            SettingSlider("悬浮字号", "${prefs.overlaySize.toInt()} sp", prefs.overlaySize, 12f..48f) {
                graph.preferences(prefs.copy(overlaySize = it))
            }
            SettingSlider("背景不透明度", "${(prefs.overlayAlpha * 100).toInt()}%", prefs.overlayAlpha, 0f..1f) {
                graph.preferences(prefs.copy(overlayAlpha = it))
            }
        }
        OverlayColorSettings(s, graph)
    }
}

@Composable
internal fun SongMotionContextSettings(track: Track?, graph: AppGraph, close: () -> Unit) {
    val trackKey = rememberSaveable { track?.key.orEmpty() }
    val title = rememberSaveable {
        track?.let { listOf(it.title, it.artist).filter(String::isNotBlank).joinToString(" · ") }.orEmpty()
    }
    val playerGenre = rememberSaveable { track?.genre.orEmpty() }
    val playerBackground = rememberSaveable { track?.description.orEmpty() }
    val notes = remember(trackKey) { graph.songMotionNotes(trackKey) }
    var genre by rememberSaveable { mutableStateOf(notes.genre) }
    var background by rememberSaveable { mutableStateOf(notes.background) }
    SettingsPage("曲风与歌曲背景") {
        if (trackKey.isEmpty()) {
            SettingsSection { Text("当前没有歌曲") }
        } else SettingsSection(title) {
            OutlinedTextField(
                genre, { genre = it.take(SongMotionNotes.GENRE_LIMIT) }, label = { Text("曲风") },
                placeholder = { Text(playerGenre.ifBlank { "选填" }) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                background, { background = it.take(SongMotionNotes.BACKGROUND_LIMIT) },
                label = { Text("歌曲背景") }, placeholder = { Text(playerBackground.ifBlank { "选填" }) },
                minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth(),
            )
            FlowButton(
                onClick = {
                    graph.saveSongMotionNotes(trackKey, SongMotionNotes(genre, background))
                    close()
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存歌曲资料") }
        }
    }
}

@Composable
fun AiModelSettings(s: ScreenState, graph: AppGraph) {
    var url by remember { mutableStateOf(s.prefs.translationUrl.ifBlank { SongMotionProtocol.DEFAULT_URL }) }
    var model by remember { mutableStateOf(s.prefs.model.ifBlank { SongMotionProtocol.DEFAULT_MODEL }) }
    var key by remember { mutableStateOf("") }
    var consent by remember { mutableStateOf(s.prefs.consent) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingsPage("AI 模型与功能") {
        SettingsSection("模型服务") {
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
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                key,
                { key = it },
                label = { Text("API Key（留空保留）") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            Toggle("允许向模型发送歌词及所需歌曲资料，服务可能收费", consent) { consent = it }
            FlowButton(
                onClick = {
                    runCatching {
                        val baseUrl = url.trim().trimEnd('/')
                        val modelName = model.trim()
                        require(modelApiUri(baseUrl) != null) { "请输入有效的 HTTPS API 地址" }
                        require(modelName.isNotEmpty()) { "请输入模型名称" }
                        if (key.isNotBlank()) graph.secrets.write(key.trim())
                        graph.preferences(
                            graph.state.value.prefs.copy(
                                translationUrl = baseUrl,
                                model = modelName,
                                consent = consent,
                            )
                        )
                        url = baseUrl
                        model = modelName
                        key = ""
                        graph.message("模型配置已保存")
                    }.onFailure { graph.message(it.message ?: "配置无效") }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存模型配置") }
            FlowOutlinedButton(
                onClick = {
                    runCatching {
                        graph.secrets.write("")
                        graph.preferences(graph.state.value.prefs.copy(consent = false))
                        key = ""
                        consent = false
                        graph.message("API Key 已清除，模型授权已撤回")
                    }.onFailure { graph.message("无法清除 API Key") }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("清除 API Key 并撤回授权") }
        }
        SettingsSection("歌词翻译") {
            Toggle("自动补全缺失译文", s.prefs.autoTranslate) {
                graph.preferences(graph.state.value.prefs.copy(autoTranslate = it))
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
        }
    }
}

@Composable
fun SourceSettings(s: ScreenState, graph: AppGraph, search: () -> Unit) {
    var url by remember { mutableStateOf(s.prefs.gateway) }
    SettingsPage("歌词与评论来源") {
        SettingRow("搜索与手动匹配", onClick = search)
        SettingsSection("网易云网关") {
            OutlinedTextField(
                url,
                { url = it },
                label = { Text("HTTPS 地址") },
                supportingText = { Text("兼容 api-enhanced · 留空直连") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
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
        }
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
    SettingsPage("数据与文件") {
        SettingsSection("歌词文件") {
            Text(
                "LRC · YRC · TTML · .lflyrics.json",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
            )
            FlowButton(onClick = import, modifier = Modifier.fillMaxWidth()) { Text("导入歌词") }
            FlowOutlinedButton(onClick = { export(false) }, modifier = Modifier.fillMaxWidth()) {
                Text("导出当前歌词包")
            }
            FlowOutlinedButton(onClick = { export(true) }, modifier = Modifier.fillMaxWidth()) {
                Text("导出当前 LRC")
            }
        }
        SettingsSection("本地备份") {
            FlowOutlinedButton(onClick = backup, modifier = Modifier.fillMaxWidth()) {
                Text("导出本地备份")
            }
            FlowOutlinedButton(onClick = restore, modifier = Modifier.fillMaxWidth()) {
                Text("恢复本地备份")
            }
        }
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
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { PageTitle("本地歌词库") }
        if (rows.isEmpty())
            item {
                SettingsSection {
                    Text("暂无已保存歌词", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                }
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
    SettingsPage("帮助与隐私") {
        SettingsSection("播放与歌词") {
            Text(
                "在「播放与悬浮窗」开启通知使用权后播放歌曲。自动匹配依次查询 QQ 音乐、网易云、AMLL、LRCLIB，优先恢复逐曲选择。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SettingsSection("数据与隐私") {
            Text(
                "播放状态权限用于读取音乐会话的歌曲与进度。授权后，歌词可发送至你配置的服务以生成译文、注音和歌曲动效。API Key 和 GitHub Token 加密保存在本机。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        SettingsSection("来源与同步") {
            Text(
                "QQ 音乐与网易云使用非官方接口。配置网易云网关后，歌曲查询会发送到该网关。GitHub 同步由你手动确认，资料保存到所选私有仓库。",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}
