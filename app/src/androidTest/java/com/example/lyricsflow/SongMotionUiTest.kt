package com.example.lyricsflow

import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.width
import com.example.lyricsflow.core.*
import com.example.lyricsflow.data.Secrets
import com.example.lyricsflow.data.SongMotionProtocol
import com.example.lyricsflow.ui.FlowApp
import com.example.lyricsflow.ui.LocalLyricInk
import com.example.lyricsflow.ui.LyricInk
import com.example.lyricsflow.ui.LyricText
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.cancel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SongMotionUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun changingServiceResetsConsentAndCannotReuseThePreviousKey() {
        val graph = AppGraph(compose.activity.application, monitorPlayback = false, secrets = Secrets(compose.activity.application, "qa-model"))
        val old = graph.state.value.prefs
        val first = "https://a.invalid/v1"
        val second = "https://b.invalid/v1"
        try {
            graph.secrets.write("placeholder", first)
            compose.activityRule.scenario.onActivity {
                graph.preferences(Preferences(translationUrl = first, model = "qa", consent = true))
                it.setContent { FlowApp(graph) }
            }
            compose.onNodeWithText("我的", useUnmergedTree = true).performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("AI 模型与功能"))
            compose.onNodeWithText("AI 模型与功能").performClick()
            compose.onNode(hasSetTextAction() and hasText(first)).performTextReplacement(second)
            compose.onNodeWithText("允许向模型发送歌词及所需歌曲资料，服务可能收费").performScrollTo().assertIsOff()
            compose.onNodeWithText("保存模型配置").performScrollTo().performClick()
            compose.waitUntil(5000) { graph.state.value.message.contains("重新填写") }
            assertEquals(first, graph.state.value.prefs.translationUrl)
            assertEquals("placeholder", graph.secrets.read("https://A.invalid:443/v1/"))
            assertEquals("", graph.secrets.read(second))
            assertEquals("", graph.secrets.read("https://a.invalid:8443/v1"))
            assertEquals("", graph.secrets.read("https://a.invalid/other"))
        } finally {
            compose.runOnUiThread { graph.preferences(old) }
            graph.secrets.write("")
            graph.scope.cancel()
        }
    }


    @Test fun coloredAndGradientTextKeepADarkOutlineOnBrightCoverPatches() {
        val text = buildAnnotatedString {
            withStyle(SpanStyle(color = Color(0xffffeece))) { append("防衛") }
            withStyle(SpanStyle(brush = Brush.horizontalGradient(listOf(Color(0xffe6efde), Color(0xffe1e5fd))))) {
                append("本能")
            }
        }
        compose.activityRule.scenario.onActivity {
            it.setContent {
                MaterialTheme {
                    CompositionLocalProvider(LocalLyricInk provides LyricInk(Color.White, Color.Black, overImage = true)) {
                        Box(Modifier.background(Color(0xfffaf2e4)).padding(12.dp)) {
                            LyricText(text, Modifier.testTag("bright-cover-lyrics"), fontSize = 34.sp,
                                fontWeight = FontWeight.Bold, color = Color.White, fillWidth = false)
                        }
                    }
                }
            }
        }
        val pixels = compose.onNodeWithTag("bright-cover-lyrics").captureToImage().toPixelMap()
        val darkPixels = IntArray(2)
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val pixel = pixels[x, y]
            if (pixel.red < .45f && pixel.green < .45f && pixel.blue < .45f) {
                darkPixels[if (x < pixels.width / 2) 0 else 1]++
            }
        }
        assertTrue("Solid and gradient spans both need a dark outline: ${darkPixels.contentToString()}",
            darkPixels.all { it > 20 })
    }

    @Test fun toggleUsesConfiguredModelOnceAndFollowsLineClock() {
        val calls = AtomicInteger()
        val songInfo = AtomicReference<JSONObject>()
        val model = "motion-qa-${UUID.randomUUID()}"
        val graph = AppGraph(compose.activity.application, monitorPlayback = false, secrets = Secrets(compose.activity.application, "qa-model"), songMotionPost = { url, body, key ->
            assertEquals(SongMotionProtocol.DEFAULT_URL + "/responses", url)
            assertEquals("motion-test-credential", key)
            assertEquals(model, body.getString("model"))
            val payload = motionRequestInput(body)
            val inputs = payload.getJSONArray("lyrics")
            songInfo.set(payload.getJSONObject("song"))
            calls.incrementAndGet()
            val rows = JSONArray()
            repeat(inputs.length()) { index ->
                val row = inputs.getJSONObject(index)
                val units = row.optJSONArray("units") ?: return@repeat
                val line = JSONObject().put("id", row.getInt("id")).put("alignment", "center")
                fun end(index: Int) = units.getString(index).substringBefore(':').toInt()
                if (units.length() > 1) line.put("phrases", JSONArray()
                    .put(JSONObject().put("end", end(units.length() / 2 - 1)))
                    .put(JSONObject().put("end", end(units.length() - 1)).put("styles", JSONArray().put("emphasis"))
                        .put("onEnter", JSONArray().put("open")).put("newRow", true)))
                rows.put(line)
            }
            val document = motionDocument(rows)
            val styles = document.getJSONObject("design").getJSONArray("styles")
            styles.getJSONObject(0).put("color", "#5781AA").put("widthScale", .91)
            styles.getJSONObject(1).put("color", "#EC9460").put("gradientEnd", "#B38AE9")
                .put("mark", "capsule").put("finish", "glow").put("sizeScale", 1.45)
            motionStructuredResponse(document)
        })
        val original = graph.state.value.prefs
        var restoreNotes: Pair<String, SongMotionNotes>? = null
        try {
            graph.secrets.write("motion-test-credential", SongMotionProtocol.DEFAULT_URL)
            compose.runOnUiThread {
                graph.preferences(original.copy(songMotion = false, consent = true, autoTranslate = false,
                    romanization = false, free = false, reduced = true,
                    translationUrl = SongMotionProtocol.DEFAULT_URL, model = model))
                graph.preview()
            }
            val track = graph.state.value.playback.track!!
            restoreNotes = track.key to graph.songMotionNotes(track.key)
            graph.saveSongMotionNotes(track.key, SongMotionNotes())
            compose.activityRule.scenario.onActivity { it.setContent { FlowApp(graph) } }
            compose.onNodeWithTag("home-lyrics").assertIsDisplayed()
            assertEquals(0, calls.get())

            compose.onNodeWithText("我的", useUnmergedTree = true).performClick()
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("AI 模型与功能"))
            compose.onNodeWithText("歌词翻译 · 罗马音 · 歌词动效").assertDoesNotExist()
            compose.onNodeWithText("AI 模型与功能").performClick()
            compose.onNodeWithText(SongMotionProtocol.DEFAULT_URL).assertIsDisplayed()
            compose.onNodeWithText(model).assertIsDisplayed()
            compose.onNodeWithText("保存模型配置").performScrollTo().performClick()
            compose.onNodeWithText("自动补全缺失译文").performScrollTo().assertIsOff()
            assertEquals("motion-test-credential", graph.secrets.read())
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("我的", useUnmergedTree = true).assertIsDisplayed()
            compose.onNodeWithText("首页", useUnmergedTree = true).performClick()

            fun changeSwitch(enabled: Boolean) {
                compose.onNodeWithText("我的", useUnmergedTree = true).performClick()
                compose.onNodeWithText("个性化").performClick()
                val toggle = compose.onNodeWithText("歌曲专属歌词动效")
                toggle.performScrollTo()
                if (enabled) toggle.assertIsOff() else toggle.assertIsOn()
                toggle.performClick()
                if (enabled) {
                    toggle.assertIsOn()
                    compose.onNodeWithText("配置动效模型 API").assertDoesNotExist()
                } else toggle.assertIsOff()
                compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                compose.onNodeWithText("首页", useUnmergedTree = true).performClick()
            }

            fun awaitMotion() {
                compose.waitUntil(12_000) { compose.onAllNodesWithTag("song-motion-current").fetchSemanticsNodes().isNotEmpty() }
                val current = compose.onNodeWithTag("song-motion-current").assertIsDisplayed()
                assertTrue("Wide screens keep aligned phrases in the same reading area",
                    current.getUnclippedBoundsInRoot().width.value <= 720.5f)
            }

            changeSwitch(true)
            awaitMotion()
            assertEquals(1, calls.get())
            compose.onNodeWithText("为光，留一点空隙").assertExists()
            compose.runOnUiThread { graph.demoSeek(36_999) }
            compose.onNodeWithText("为光，留一点空隙").assertIsDisplayed()
            compose.runOnUiThread { graph.demoSeek(37_000) }
            awaitMotion()
            compose.onNodeWithText("让整座城市染上金色").assertIsDisplayed()
            assertEquals(1, calls.get())
            compose.onNodeWithTag("lyric-viewport").performClick()
            compose.onNodeWithTag("fullscreen-lyrics").assertIsDisplayed()
            awaitMotion()
            compose.onNodeWithTag("lyric-viewport").performClick()
            compose.runOnUiThread { graph.preferences(graph.state.value.prefs.copy(free = true)) }
            compose.onAllNodesWithTag("song-motion-free-line").onFirst().assertIsDisplayed()
            compose.runOnUiThread { graph.preferences(graph.state.value.prefs.copy(free = false)) }
            awaitMotion()

            changeSwitch(false)
            compose.onNodeWithTag("song-motion-current").assertDoesNotExist()
            changeSwitch(true)
            awaitMotion()
            assertEquals("Re-enabling must reuse the generated plan", 1, calls.get())

            compose.onNodeWithText("我的", useUnmergedTree = true).performClick()
            compose.onNodeWithText("个性化").performClick()
            compose.onNodeWithText("曲风与歌曲背景").performScrollTo().assertIsDisplayed().performClick()
            compose.onNodeWithText("保存歌曲资料").assertExists()
            compose.onNode(hasSetTextAction() and hasText("曲风")).performTextInput("Dream pop")
            compose.onNode(hasSetTextAction() and hasText("歌曲背景")).performTextInput("A walk home before dawn")
            compose.onNodeWithText("保存歌曲资料").performScrollTo().performClick()
            compose.onNodeWithText("个性化").assertIsDisplayed()
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithText("首页", useUnmergedTree = true).performClick()
            awaitMotion()
            assertEquals(2, calls.get())
            assertEquals("Dream pop", songInfo.get().getJSONObject("genre").getString("text"))
            assertEquals("A walk home before dawn", songInfo.get().getJSONObject("background").getString("text"))
            val restarted = AppGraph(compose.activity.application, monitorPlayback = false)
            try { assertTrue(restarted.state.value.prefs.songMotion) }
            finally { restarted.scope.cancel() }
        } finally {
            restoreNotes?.let { (trackKey, notes) -> graph.saveSongMotionNotes(trackKey, notes) }
            compose.runOnUiThread { graph.preferences(original) }
            graph.scope.cancel()
            graph.secrets.write("")
        }
    }

    @Test fun homeShortcutOpensSharedModelSettingsAndReturnsToLyrics() {
        val graph = AppGraph(compose.activity.application, monitorPlayback = false)
        val original = graph.state.value.prefs
        try {
            compose.runOnUiThread {
                graph.preferences(original.copy(songMotion = true, consent = false, translationUrl = "", model = ""))
                graph.preview()
            }
            compose.activityRule.scenario.onActivity { it.setContent { FlowApp(graph) } }
            compose.waitUntil(5_000) { compose.onAllNodesWithText("配置 AI 模型").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText("配置 AI 模型").performClick()
            compose.onNodeWithText("AI 模型与功能").assertIsDisplayed()
            compose.onNodeWithText(SongMotionProtocol.DEFAULT_URL).assertIsDisplayed()
            compose.onNodeWithText(SongMotionProtocol.DEFAULT_MODEL).assertIsDisplayed()
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("home-lyrics").assertIsDisplayed()
        } finally {
            compose.runOnUiThread { graph.preferences(original) }
            graph.scope.cancel()
        }
    }
}
