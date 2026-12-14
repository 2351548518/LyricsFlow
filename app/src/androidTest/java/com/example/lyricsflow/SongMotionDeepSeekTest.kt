package com.example.lyricsflow

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.example.lyricsflow.core.*
import com.example.lyricsflow.data.ApiFailure
import com.example.lyricsflow.data.Secrets
import com.example.lyricsflow.data.SongMotionProtocol
import com.example.lyricsflow.data.SongMotionResult
import com.example.lyricsflow.ui.FlowApp
import java.io.File
import java.util.UUID
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class SongMotionDeepSeekTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun officialApiGeneratesAndRendersTimedPhrases() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("songMotionLive") == "true")
        val injectTruncation = args.getString("songMotionTruncation") == "true"
        var requests = 0
        var structuredRequests = 0
        var firstFinishReason = ""
        val responseSummary = mutableListOf<String>()
        lateinit var graph: AppGraph
        graph = AppGraph(compose.activity.application, monitorPlayback = false, secrets = Secrets(compose.activity.application, "qa-model"),
            songMotionPost = { url, body, key ->
                val first = ++requests == 1
                val structured = url.endsWith("/responses")
                if (structured) structuredRequests++
                if (first && injectTruncation) body.put(if (structured) "max_output_tokens" else "max_tokens", 32)
                try {
                    graph.api.request(url, body, key, readTimeoutMs = 120_000).also { response ->
                        val finish = if (structured) response.optJSONObject("incomplete_details")?.optString("reason").orEmpty()
                        else response.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason").orEmpty()
                        if (first) firstFinishReason = finish
                        responseSummary += "structured=$structured status=${response.optString("status")} finish=$finish"
                    }
                } catch (e: ApiFailure) {
                    responseSummary += "http=${e.httpStatus} cause=${e.cause?.javaClass?.simpleName}"
                    throw e
                }
            })
        val keyFile = File(graph.app.cacheDir, "song-motion-live-key")
        val key = try { keyFile.readText().trim() } finally { keyFile.delete() }
        require(key.isNotBlank()) { "Live QA requires a test credential" }
        val original = graph.state.value.prefs
        val track = Track("夜渡", "LyricsFlow 示例曲", "动效验证 ${UUID.randomUUID()}", duration = 36_000,
            genre = "Acoustic folk ballad", description = "A solitary walk home across a river at night.")
        val lyrics = Lyrics(listOf(
            Line(0, 4200, "夜の川に灯りが揺れる", "灯火在夜晚的河面上摇曳"),
            Line(4200, 8500, "街は静かに息をしている", "城市静静地呼吸"),
            Line(8500, 13_450, "星の光を窓辺に残して", "把星光留在窗边"),
            Line(13_450, 18_000, "その灯りをたどって帰ろう", "沿着这点亮光回家"),
            Line(18_000, 23_000, "星の光を窓辺に残して", "把星光留在窗边"),
            Line(23_000, 36_000, "風の音が遠くなる", "风声渐渐远去"),
        ), Provider.LOCAL)
        try {
            graph.secrets.write(key, SongMotionProtocol.DEFAULT_URL)
            val result = runBlocking {
                graph.songMotion.load(track, lyrics, SongMotionNotes(), SongMotionProtocol.DEFAULT_URL,
                    SongMotionProtocol.DEFAULT_MODEL, consent = true)
            }
            if (result !is SongMotionResult.Ready) fail("Live result $result, responses=$responseSummary")
            assertTrue(requests > 0)
            assertEquals("Responses API must serve this test", requests, structuredRequests)
            if (injectTruncation) {
                assertEquals("max_output_tokens", firstFinishReason)
                assertTrue("The shorter retry must be followed by the remaining lines", requests >= 3)
            }
            val plan = (result as SongMotionResult.Ready).plan
            assertTrue("The provider must style the first line", plan.lines.containsKey(0))
            assertTrue("The provider must vary style within at least one line",
                plan.lines.values.any { row -> row.phrases.map { it.style }.distinct().size > 1 })
            val phrases = plan.lines.values.flatMap { it.phrases }
            val palette = phrases.flatMap { listOfNotNull(it.style.color?.argb, it.style.gradientEnd?.argb) }.toSet()
            assertTrue("The provider must use multiple colors in the resolved plan: $palette", palette.size >= 2)
            val styledPhrases = phrases.count {
                it.style.gradientEnd?.argb != null || it.style.finish in listOf(LyricFinish.GLOW, LyricFinish.ECHO) ||
                    it.style.mark in listOf(LyricMark.MARKER, LyricMark.CAPSULE)
            }
            assertTrue("The provider must use a visible color treatment", styledPhrases > 0)
            val combined = phrases.count { it.onEnter.size > 1 }
            assertTrue("The provider must produce at least one entrance",
                plan.lines.values.any { row -> row.phrases.any { it.onEnter.isNotEmpty() } })
            assertEquals(lyrics.lines.size, plan.lines.size)
            graph.secrets.write("")
            compose.runOnUiThread {
                graph.preferences(original.copy(songMotion = true, consent = true, autoTranslate = false,
                    romanization = false, translation = true, free = false, reduced = false,
                    dark = "dark", palette = 3, background = "color",
                    translationUrl = SongMotionProtocol.DEFAULT_URL, model = SongMotionProtocol.DEFAULT_MODEL))
                graph.browseLocal(track, lyrics)
            }
            compose.activityRule.scenario.onActivity { it.setContent { FlowApp(graph) } }
            compose.waitUntil(12_000) { compose.onAllNodesWithTag("song-motion-current").fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithTag("song-motion-current").assertIsDisplayed()
            compose.onNodeWithText("灯火在夜晚的河面上摇曳").assertIsDisplayed()
            compose.onNodeWithTag("lyric-viewport").performClick()
            compose.onNodeWithTag("fullscreen-lyrics").assertIsDisplayed()
            compose.onNodeWithTag("song-motion-current").assertIsDisplayed()
            compose.waitForIdle()
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val screenshot = instrumentation.uiAutomation.takeScreenshot()
            try {
                File(graph.app.cacheDir, "song-motion-live.png").outputStream().use {
                    screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            } finally { screenshot.recycle() }
            instrumentation.sendStatus(2, Bundle().apply {
                putString("song_motion", "liveRows=${plan.lines.size}; phrases=${phrases.size}; colors=${palette.size}; treatments=$styledPhrases; combined=$combined; fullscreen=true; cache=true")
                putString("structured_output", "requests=$structuredRequests")
                if (injectTruncation) putString("truncation_recovery", "finish=$firstFinishReason requests=$requests")
            })
        } finally {
            compose.runOnUiThread { graph.preferences(original) }
            graph.scope.cancel()
            graph.secrets.write("")
        }
    }
}
