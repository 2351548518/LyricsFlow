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
import com.example.lyricsflow.playback.ArtworkLoader
import java.util.*
import kotlin.math.roundToInt
import kotlinx.coroutines.*
import org.json.JSONObject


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
        // Preserve the supplied spelling for fallback without using it as the visible search term.
        var originalQuery by rememberSaveable {
            mutableStateOf(current?.let { "${it.title} ${it.artist}" }.orEmpty())
        }
        var query by rememberSaveable { mutableStateOf(SongSearch.primaryQuery(originalQuery)) }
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
            val text = originalQuery.trim()
            val expand = expanded
            val oldRows = if (append) rows else emptyList()
            operation = if (append) SearchOperation.LOAD_MORE else SearchOperation.SEARCH
            searchJob = scope.launch {
                error = ""
                val pending = if (append) cursors else withContext(Dispatchers.Default) {
                    SongSearch.queries(text, current, expand).associateWith { 0 to "" }
                }
                if (!append) query = pending.keys.firstOrNull().orEmpty()
                val collected = oldRows.toMutableList()
                val next = pending.toMutableMap()
                val nextSignatures = signatures.toMutableMap()
                val notices = mutableListOf<String>()
                val failures = mutableListOf<String>()
                try {
                    for ((variant, cursor) in pending) {
                        // Only try the fallback spelling if the primary query needs it. Keep
                        // pagination keyed to the spelling that actually returned a page.
                        if (!append && variant != pending.keys.first() &&
                            SearchChinese.simplified(variant) == pending.keys.first() &&
                            (provider == Provider.AMLL ||
                                collected.any { SongSearch.normalized(it.title) == SongSearch.normalized(text) } ||
                                (current != null && SongSearch.automatic(current, collected) != null))) {
                            next.remove(variant)
                            continue
                        }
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
                            // Keep the first productive query visible while loading extra aliases or pages.
                            if (!append && rows.isEmpty() && result.tracks.isNotEmpty()) {
                                query = variant
                                total = result.total
                            }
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
                                originalQuery = it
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

