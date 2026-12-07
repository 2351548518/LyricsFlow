package com.example.lyricsflow.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.example.lyricsflow.data.GitHubSync
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.launch

@Composable
private fun SyncCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 14.dp),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
fun GitHubSettings(sync: GitHubSync, export: (String, ByteArray) -> Unit) {
    val s by sync.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var client by rememberSaveable(s.clientId) { mutableStateOf(s.clientId) }
    var repository by rememberSaveable(s.repository) { mutableStateOf(s.repository) }
    var localError by remember { mutableStateOf("") }
    var instructions by rememberSaveable { mutableStateOf(false) }
    var signingOut by remember { mutableStateOf(false) }
    fun open(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (_: Exception) {
            localError = "没有可用浏览器，请安装浏览器后重试"
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        PageTitle("GitHub 同步")
        SyncCard(if (s.login.isBlank()) "连接 GitHub" else "已登录 @${s.login}") {
            if (s.login.isBlank()) {
                OutlinedTextField(
                    client,
                    { client = it },
                    Modifier.fillMaxWidth(),
                    label = { Text("OAuth App Client ID") },
                    singleLine = true,
                    enabled = !s.busy,
                )
                FlowOutlinedButton(
                    onClick = { instructions = !instructions },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (instructions) "收起注册指引" else "还没有 Client ID？查看注册指引")
                }
                if (instructions) {
                    Text(
                        "创建 OAuth App，Homepage URL 和 Callback URL 可填你自己的 HTTPS 主页。启用 Enable Device Flow，再将公开的 Client ID 填到上方。",
                        fontSize = 13.sp,
                        lineHeight = 22.sp,
                    )
                    FlowOutlinedButton(
                        onClick = { open("https://github.com/settings/applications/new") },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("打开 GitHub 注册页面")
                    }
                }
                Text(
                    "GitHub 会授予可访问的公开及私有仓库读写权限。LyricsFlow 用它同步所选私有仓库。",
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowButton(
                    onClick = {
                        runCatching {
                            sync.configure(client, repository)
                            sync.signIn()
                            localError = ""
                        }
                            .onFailure { localError = it.message.orEmpty() }
                    },
                    enabled = !s.busy && client.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("保存并登录 GitHub")
                }
            } else {
                FlowOutlinedButton(
                    onClick = { signingOut = true },
                    enabled = !s.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("退出 GitHub 登录")
                }
                TextButton(
                    onClick = {
                        open("https://github.com/settings/connections/applications/${s.clientId}")
                    },
                    enabled = !s.busy,
                ) {
                    Text("查看或撤销 GitHub 授权")
                }
            }
            if (s.userCode.isNotBlank()) {
                Text("设备验证码", fontSize = 13.sp)
                SelectionContainer {
                    Text(
                        s.userCode,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 3.sp,
                    )
                }
                FlowButton(
                    onClick = {
                        (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("GitHub 设备验证码", s.userCode))
                        open("https://github.com/login/device")
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("复制验证码并打开 GitHub 授权")
                }
            }
            if (s.busy && s.login.isBlank()) {
                FlowOutlinedButton(
                    onClick = sync::cancelSignIn,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("取消本次登录")
                }
            }
        }
        val message = localError.ifBlank { s.message }
        if (s.busy || message.isNotBlank() || s.lastSync > 0) {
            val failed = s.failed || localError.isNotBlank()
            Surface(
                color =
                    if (failed) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor =
                    if (failed) MaterialTheme.colorScheme.onErrorContainer
                    else MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (message.isNotBlank()) Text(message, fontSize = 14.sp, lineHeight = 22.sp)
                    if (s.lastSync > 0)
                        Text(
                            "上次同步 · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(s.lastSync))}",
                            fontSize = 12.sp,
                        )
                }
            }
        }
        if (s.login.isNotBlank()) {
            SyncCard("个人私有仓库") {
                OutlinedTextField(
                    repository,
                    {
                        repository = it
                        sync.repository(it)
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text("仓库名称") },
                    singleLine = true,
                    enabled = !s.busy,
                )
                FlowButton(
                    onClick = sync::connect,
                    enabled = !s.busy && repository.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (s.connected) "重新检查私有仓库" else "连接 / 创建私有仓库")
                }
            }
            SyncCard("同步资料") {
                Toggle("同时上传自定义背景", s.includeBackground) {
                    sync.includeBackground(it)
                }
                FlowButton(
                    onClick = sync::previewUpload,
                    enabled = s.connected && !s.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("预览并上传本机资料")
                }
                FlowOutlinedButton(
                    onClick = sync::download,
                    enabled = s.connected && !s.busy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("下载云端资料并预览")
                }
                TextButton(
                    onClick = { open("https://github.com/${s.login}/${s.repository}") },
                    enabled = s.connected && !s.busy,
                ) {
                    Text("在浏览器查看仓库")
                }
            }
        }
        if (s.hasRecovery) {
            FlowOutlinedButton(
                onClick = {
                    scope.launch {
                        runCatching {
                            export("LyricsFlow-before-GitHub.lfbackup.zip", sync.recoveryBytes())
                        }
                            .onFailure { localError = "读取恢复前备份失败" }
                    }
                },
                enabled = !s.busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("导出恢复前备份")
            }
        }
    }
    if (s.uploadPreview.isNotBlank())
        AlertDialog(
            onDismissRequest = sync::discardPreview,
            title = { Text("上传到私有仓库？") },
            text = {
                Text(
                    "${s.login}/${s.repository}\n\n${s.uploadPreview}\n\n资料以普通文件存入 GitHub，Git 历史会保留旧版本。"
                )
            },
            confirmButton = { TextButton(onClick = sync::publish) { Text("确认上传") } },
            dismissButton = { TextButton(onClick = sync::discardPreview) { Text("取消") } },
        )
    if (s.downloadPreview.isNotBlank())
        AlertDialog(
            onDismissRequest = sync::discardPreview,
            title = { Text("合并云端资料？") },
            text = {
                Text(
                    "${s.downloadPreview}\n\n云端资料将覆盖同 ID 项并恢复显示设置。恢复后需重新授权在线翻译。"
                )
            },
            confirmButton = { TextButton(onClick = sync::restore) { Text("备份本机并合并") } },
            dismissButton = { TextButton(onClick = sync::discardPreview) { Text("取消") } },
        )
    if (signingOut)
        AlertDialog(
            onDismissRequest = { signingOut = false },
            title = { Text("退出 GitHub？") },
            text = { Text("退出将清除本机登录凭证。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        sync.signOut()
                        signingOut = false
                    }
                ) {
                    Text("退出登录")
                }
            },
            dismissButton = { TextButton(onClick = { signingOut = false }) { Text("取消") } },
        )
}
