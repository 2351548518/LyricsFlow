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


private data class SavedSummary(val track: Track, val lines: Int, val source: Provider)

@Composable
fun Library(graph: AppGraph, open: (Track, Lyrics) -> Unit) {
    var ids by remember(graph) { mutableStateOf<List<String>?>(null) }
    var error by remember(graph) { mutableStateOf(false) }
    val summaries = remember(graph) { mutableStateMapOf<String, SavedSummary>() }
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf<Track?>(null) }
    LaunchedEffect(graph) {
        ids = withContext(Dispatchers.IO) { runCatching { graph.store.savedIds() }.getOrNull() }
        error = ids == null
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { PageTitle("本地歌词库") }
        if (ids.isNullOrEmpty())
            item {
                SettingsSection {
                    when {
                        error -> Text("歌词库读取失败")
                        ids == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        else -> Text("暂无已保存歌词", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                    }
                }
            }
        items(ids.orEmpty(), key = { it }) { id ->
            val summary = summaries[id]
            if (summary == null) {
                var failed by remember(id) { mutableStateOf(false) }
                LaunchedEffect(id) {
                    val row = withContext(Dispatchers.IO) {
                        runCatching {
                            val data = JSONObject(requireNotNull(graph.store.get("saved", id)))
                            val lyrics = data.getJSONObject("lyrics")
                            SavedSummary(readTrack(data.getJSONObject("track")), lyrics.getJSONArray("lines").length(),
                                Provider.valueOf(lyrics.optString("source", "LOCAL")))
                        }.getOrNull()
                    }
                    if (row == null) failed = true else summaries[id] = row
                }
                Box(Modifier.fillMaxWidth().height(76.dp), contentAlignment = Alignment.CenterStart) {
                    if (failed) Text("无法读取这首歌词")
                }
                return@items
            }
            val t = summary.track
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    SettingRow(t.title, "${t.artist} · ${summary.lines} 行 · ${summary.source.label}") {
                        scope.launch {
                            val lyrics = withContext(Dispatchers.IO) {
                                runCatching {
                                    readLyrics(JSONObject(requireNotNull(graph.store.get("saved", id))).getJSONObject("lyrics"))
                                }.getOrNull()
                            }
                            if (lyrics != null) open(t, lyrics) else graph.message("无法读取这首歌词")
                        }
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
                            ids = ids.orEmpty() - t.key
                            summaries.remove(t.key)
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

