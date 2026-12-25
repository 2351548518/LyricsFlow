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

