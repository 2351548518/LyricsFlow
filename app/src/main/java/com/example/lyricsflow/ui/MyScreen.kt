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

