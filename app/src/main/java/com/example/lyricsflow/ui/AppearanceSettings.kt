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

