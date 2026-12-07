package com.example.lyricsflow.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.lyricsflow.core.*

private val overlaySwatchRows =
    listOf(
        "跟随主题" to "",
        "白色" to "#FFFFFF",
        "黑色" to "#000000",
        "暖金" to "#FFD479",
        "薄荷" to "#A8E6CF",
        "天蓝" to "#A8D8FF",
        "粉色" to "#FFC1D6",
        "自定义颜色" to null,
    ).chunked(4)

@Composable
private fun ColorPreview(color: Int, background: Color, showTranslation: Boolean) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = background,
        contentColor = Color(color),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("流动的歌词", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (showTranslation) Text("中文译文", fontSize = 13.sp)
        }
    }
}

@Composable
internal fun OverlayColorSettings(s: ScreenState, graph: AppGraph) {
    var showPicker by remember { mutableStateOf(false) }
    val prefs = s.prefs
    val theme =
        remember(s.overlayStyleRaw) {
            s.overlayStyleRaw
                .takeIf { it.isNotBlank() }
                ?.let { runCatching { ThemeSpec.from(it, "overlay") }.getOrNull() }
        }
    val color = OverlayColors.resolve(prefs.overlayColor, theme?.original?.color)
    val opacity = (prefs.overlayAlpha.takeIf { it.isFinite() } ?: .85f).coerceIn(0f, 1f)
    val background = Color(theme?.backgroundColor?.toInt() ?: OverlayColors.defaultBackground)
    val previewBackground =
        background.copy(alpha = background.alpha * opacity).compositeOver(MaterialTheme.colorScheme.surfaceContainerLow)
    val custom = overlaySwatchRows.none { row -> row.any { it.second == prefs.overlayColor } }
    SettingsSection("悬浮歌词颜色") {
        Column {
            overlaySwatchRows.forEach { row ->
                val selected = row.indexOfFirst { (_, hex) -> hex == prefs.overlayColor || (hex == null && custom) }
                FlowChoiceRow(row.map { it.first }, selected) { index ->
                    val hex = row[index].second
                    if (hex == null) showPicker = true
                    else graph.preferences(prefs.copy(overlayColor = hex))
                }
            }
        }
        if (custom) Text(prefs.overlayColor, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        ColorPreview(color, previewBackground, prefs.overlayTranslation)
    }
    if (showPicker) {
        var draft by remember { mutableStateOf("#%06X".format(color and 0xffffff)) }
        val parsed = OverlayColors.normalize(draft)?.takeIf { it.isNotBlank() }
        val preview = parsed?.let { OverlayColors.resolve(it) } ?: color
        AlertDialog(
            onDismissRequest = { showPicker = false },
            title = { Text("自定义悬浮歌词颜色") },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ColorPreview(preview, previewBackground, prefs.overlayTranslation)
                    OutlinedTextField(
                        draft,
                        { draft = it },
                        Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("颜色值 #RRGGBB") },
                        isError = parsed == null,
                        supportingText = if (parsed == null) ({ Text("请输入 6 位十六进制颜色") }) else null,
                    )
                    listOf("红" to 16, "绿" to 8, "蓝" to 0).forEach { (name, shift) ->
                        val value = preview ushr shift and 255
                        Text("$name · $value", fontSize = 13.sp)
                        Slider(
                            value.toFloat(),
                            onValueChange = { next ->
                                val rgb =
                                    (preview and 0xffffff and (255 shl shift).inv()) or
                                        (next.toInt().coerceIn(0, 255) shl shift)
                                draft = "#%06X".format(rgb)
                            },
                            valueRange = 0f..255f,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsed != null,
                    onClick = {
                        parsed?.let { graph.preferences(prefs.copy(overlayColor = it)) }
                        showPicker = false
                    },
                ) {
                    Text("应用颜色")
                }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("取消") } },
        )
    }
}
