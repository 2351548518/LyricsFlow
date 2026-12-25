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
                graph.preferences(prefs.copy(overlaySize = it, overlaySizeExplicit = true))
            }
            SettingSlider("背景不透明度", "${(prefs.overlayAlpha * 100).toInt()}%", prefs.overlayAlpha, 0f..1f) {
                graph.preferences(prefs.copy(overlayAlpha = it))
            }
        }
        OverlayColorSettings(s, graph)
    }
}


@Composable
fun AiModelSettings(s: ScreenState, graph: AppGraph) {
    var url by remember { mutableStateOf(s.prefs.translationUrl.ifBlank { SongMotionProtocol.DEFAULT_URL }) }
    var model by remember { mutableStateOf(s.prefs.model.ifBlank { SongMotionProtocol.DEFAULT_MODEL }) }
    val service = remember(url) { modelServiceId(url) }
    val changed = s.prefs.translationUrl.isNotBlank() && service != modelServiceId(s.prefs.translationUrl)
    var key by remember(service) { mutableStateOf("") }
    var consent by remember(service) { mutableStateOf(!changed && s.prefs.consent) }
    var saving by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingsPage("AI 模型与功能") {
        SettingsSection("模型服务") {
            OutlinedTextField(
                url,
                { url = it },
                label = { Text("OpenAI 兼容 API 地址") },
                enabled = !saving,
                placeholder = { Text("https://api.example.com/v1") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                model,
                { model = it },
                label = { Text("模型名称") },
                enabled = !saving,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                key,
                { key = it },
                label = { Text(if (changed) "新服务的 API Key" else "API Key（留空保留）") },
                enabled = !saving,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            val missingStoredKey by produceState(false, s.prefs.translationUrl, s.prefs.consent, s.modelRevision) {
                value = s.prefs.consent && s.prefs.translationUrl.isNotBlank() &&
                    withContext(Dispatchers.IO) { !graph.hasModelKey(s.prefs.translationUrl) }
            }
            if (missingStoredKey && key.isBlank()) {
                Text(
                    "当前服务缺少 API Key（可能是恢复备份后未包含凭证），请重新填写并保存",
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 12.sp,
                )
            }
            Toggle("允许向模型发送歌词及所需歌曲资料，服务可能收费", consent) { if (!saving) consent = it }
            FlowButton(
                enabled = !saving,
                onClick = {
                    saving = true
                    graph.scope.launch {
                        try {
                            graph.saveModelSettings(url, model, key, consent)
                            url = graph.state.value.prefs.translationUrl
                            model = graph.state.value.prefs.model
                            key = ""
                            graph.message("模型配置已保存")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            graph.message(e.message ?: "配置无效")
                        } finally { saving = false }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("保存模型配置") }
            FlowOutlinedButton(
                enabled = !saving,
                onClick = {
                    saving = true
                    graph.scope.launch {
                        try {
                            key = ""
                            consent = false
                            graph.revokeModel()
                            graph.message("API Key 已清除，模型授权已撤回")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            graph.message("无法清除 API Key")
                        } finally { saving = false }
                    }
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
        CacheSettings(graph)
    }
}

private enum class CacheGroup(val label: String, val kind: String?) {
    NETWORK("网络缓存", "cache"),
    COVERS("封面缓存", null),
    MOTION("AI 歌词动效", "motion"),
}

@Composable
private fun CacheSettings(graph: AppGraph) {
    var confirm by remember { mutableStateOf<CacheGroup?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var sizes by remember { mutableStateOf(emptyMap<CacheGroup, Long>()) }
    LaunchedEffect(graph, clearing) {
        if (!clearing) sizes = withContext(Dispatchers.IO) {
            CacheGroup.entries.mapNotNull { group ->
                runCatching {
                    group to (group.kind?.let(graph.store::cacheBytes) ?: ArtworkLoader.cacheBytes(graph.app))
                }.getOrNull()
            }.toMap()
        }
    }
    SettingsSection("缓存管理") {
        CacheGroup.entries.forEach { group ->
            FlowOutlinedButton(
                enabled = !clearing,
                modifier = Modifier.fillMaxWidth(),
                onClick = { confirm = group },
            ) {
                Text("清理${group.label}")
                Spacer(Modifier.weight(1f))
                sizes[group]?.let { Text(android.text.format.Formatter.formatShortFileSize(graph.app, it)) }
            }
        }
    }
    confirm?.let { group ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("清理${group.label}？") },
            text = if (group == CacheGroup.MOTION) {
                { Text("下次开启动效时可能需要重新生成，模型服务可能收费。") }
            } else null,
            confirmButton = {
                TextButton(
                    onClick = {
                        confirm = null
                        clearing = true
                        if (group == CacheGroup.MOTION) graph.cancelMotion()
                        graph.scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    when (group) {
                                        CacheGroup.COVERS -> ArtworkLoader.clearCache(graph.app)
                                        CacheGroup.MOTION -> graph.songMotion.clearCache()
                                        CacheGroup.NETWORK -> graph.store.clearCache()
                                    }
                                }
                                graph.message("${group.label}已清理")
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                graph.message("${group.label}清理失败")
                            } finally { clearing = false }
                        }
                    }
                ) {
                    Text("清理")
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("取消") } },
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
