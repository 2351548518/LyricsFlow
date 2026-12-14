package com.example.lyricsflow

import android.graphics.Bitmap
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.lyricsflow.core.*
import com.example.lyricsflow.ui.*
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SearchLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun providersAndBothActionsShareOneRowAndLabelsStayShort() {
        val f = ChoiceFixture()
        try {
            val t = f.song()
            f.seed(t, Provider.QQ)
            f.play(t)
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent { FlowApp(f.graph) }
            }
            compose.onNodeWithText("QQ 音乐").performClick()
            assertProviderRow()
            val auto = compose.onNodeWithTag("source-rematch").getUnclippedBoundsInRoot()
            val manual = compose.onNodeWithTag("source-open-match").getUnclippedBoundsInRoot()
            assertEquals(auto.top.value, manual.top.value, .5f)
            assertEquals(
                auto.bottom.value - auto.top.value,
                manual.bottom.value - manual.top.value,
                .5f,
            )
            assertTrue(auto.right <= manual.left)
            capture("source-dialog")
            compose.onNodeWithTag("source-open-match").performClick()
            compose.onNodeWithText("寻找这首歌").assertIsDisplayed()
            assertProviderRow()
            capture("matching-sheet")
        } finally {
            f.clean()
        }
    }

    @Test
    fun visibleQueryMatchesSearchAndPaginationWithoutAliasExpansion() {
        val fixture = ChoiceFixture()
        val requests = mutableListOf<Pair<String, Int>>()
        try {
            val current = Track("後來", "劉若英")
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        SearchSheet(fixture.graph, current, {}, initialSource = Provider.NETEASE,
                            loadPage = { provider, query, page, _, _ ->
                                requests += query to page
                                when (query) {
                                    "原词" -> SearchPage(emptyList())
                                    "原詞", "偏爱 张芸京" -> SearchPage(listOf(Track(query, sourceId = query)))
                                    else -> {
                                        val row = Track(if (page == 0) "后来" else "后来 (Live)", "刘若英",
                                            provider = provider, sourceId = "match-$page")
                                        SearchPage(listOf(row), more = page == 0)
                                    }
                                }
                            }) {}
                    }
                }
            }
            val input = compose.onNode(hasSetTextAction())
            input.assertTextContains("后来 刘若英")
            compose.onNodeWithText("扩展歌名与别名").performScrollTo().performClick().assertIsOff()
            compose.onNodeWithText("搜索歌曲").performScrollTo().performClick()
            compose.waitUntil(5000) { compose.onAllNodesWithText("加载更多候选").fetchSemanticsNodes().isNotEmpty() }
            input.assertTextContains("后来 刘若英")
            compose.onNodeWithText("加载更多候选").performScrollTo().performClick()
            compose.onNodeWithText("后来 (Live)").performScrollTo().assertIsDisplayed()
            compose.runOnIdle { assertEquals(listOf("后来 刘若英" to 0, "后来 刘若英" to 1), requests) }
            for ((typed, visible) in listOf("偏愛 張芸京" to "偏爱 张芸京", "原詞" to "原詞")) {
                compose.onNodeWithTag("search-results").performScrollToIndex(0)
                input.performTextReplacement(typed)
                input.assertTextContains(typed)
                compose.onNodeWithText("搜索歌曲").performScrollTo().performClick()
                compose.waitUntil(5000) {
                    compose.onAllNodesWithText("已显示 1 首").fetchSemanticsNodes().isNotEmpty()
                }
                input.assertTextContains(visible)
                compose.runOnIdle { assertEquals(visible, requests.last().first) }
            }
            compose.runOnIdle { assertEquals(listOf("原词" to 0, "原詞" to 0), requests.takeLast(2)) }
        } finally {
            fixture.clean()
        }
    }

    @Test
    fun initialSearchFailureHasNoPaginationAndTheSearchButtonCanRetry() {
        val f = ChoiceFixture()
        val failing = AtomicBoolean(true)
        try {
            val t = f.song()
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        SearchSheet(
                            f.graph,
                            t,
                            {},
                            initialSource = Provider.AMLL,
                            loadPage = { provider, _, _, _, _ ->
                                if (failing.get())
                                    throw IllegalArgumentException("Failed requirement.")
                                SearchPage(
                                    listOf(
                                        t.copy(
                                            title = "重试后的候选",
                                            provider = provider,
                                            sourceId = "result-1",
                                        )
                                    )
                                )
                            },
                        ) {}
                    }
                }
            }
            compose.onNodeWithText("搜索歌曲").performScrollTo().performClick()
            compose.waitUntil(5000) {
                compose
                    .onAllNodesWithText("请求未完成，请检查输入后重试，或切换来源。")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
            compose.onAllNodesWithText("加载更多候选").assertCountEquals(0)
            compose.onAllNodesWithText("重试加载").assertCountEquals(0)
            compose.onNodeWithText("请求未完成，请检查输入后重试，或切换来源。").performScrollTo().assertIsDisplayed()
            capture("first-failure")
            failing.set(false)
            compose.onNodeWithText("搜索歌曲").performScrollTo().performClick()
            compose.onNodeWithText("重试后的候选").performScrollTo().assertIsDisplayed()
            compose.onAllNodesWithText("加载更多候选").assertCountEquals(0)
        } finally {
            f.clean()
        }
    }

    @Test
    fun restoresSearchDraftAfterConfigurationChange() {
        val fixture = ChoiceFixture()
        val song = fixture.song()
        val restore = StateRestorationTester(compose)
        val query = "待搜索的歌名"
        val songId = "123456789"
        try {
            compose.activityRule.scenario.onActivity { activity ->
                activity.findViewById<android.view.ViewGroup>(android.R.id.content).removeAllViews()
            }
            restore.setContent {
                MaterialTheme {
                    SearchSheet(fixture.graph, song, {}, initialSource = Provider.QQ) {}
                }
            }
            compose.onNodeWithTag("provider-choice-NETEASE").performClick().assertIsSelected()
            compose.onNode(hasSetTextAction()).performTextReplacement(query)
            compose.onNodeWithText("扩展歌名与别名").performScrollTo().performClick().assertIsOff()
            compose.onNodeWithText("使用歌曲链接／ID 绑定").performScrollTo().performClick()
            compose.onNode(hasSetTextAction() and !hasText(query)).performScrollTo().performTextReplacement(songId)

            restore.emulateSavedInstanceStateRestore()

            compose.onNodeWithTag("provider-choice-NETEASE").assertIsSelected()
            compose.onNode(hasSetTextAction() and hasText(query)).assertExists()
            compose.onNodeWithText("扩展歌名与别名").assertIsOff()
            compose.onNodeWithText("收起手动绑定").assertExists()
            compose.onNode(hasSetTextAction() and hasText(songId)).assertExists()
        } finally {
            fixture.clean()
        }
    }

    @Test
    fun pageFailureKeepsExistingResultsAndOffersExactlyOneRetry() {
        val f = ChoiceFixture()
        val failNext = AtomicBoolean(true)
        try {
            val t = f.song()
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        SearchSheet(
                            f.graph,
                            t,
                            {},
                            initialSource = Provider.QQ,
                            loadPage = { provider, _, page, _, _ ->
                                if (page > 0 && failNext.get())
                                    throw IllegalStateException("HTTP 503")
                                SearchPage(
                                    listOf(
                                        t.copy(
                                            title = if (page == 0) "第一条候选" else "第二条候选",
                                            provider = provider,
                                            sourceId = "id-$page",
                                        )
                                    ),
                                    more = page == 0,
                                    total = 2,
                                )
                            },
                        ) {}
                    }
                }
            }
            compose.onNodeWithText("搜索歌曲").performScrollTo().performClick()
            compose.onNodeWithText("第一条候选").performScrollTo().assertIsDisplayed()
            compose.onNodeWithTag("search-results").performScrollToIndex(0)
            compose.onNodeWithTag("provider-choice-QQ").assertIsSelected().performClick()
            compose.onNodeWithText("第一条候选").performScrollTo().assertIsDisplayed()
            compose.onAllNodesWithText("加载更多候选").assertCountEquals(1)
            compose.onNodeWithText("加载更多候选").performScrollTo().performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("重试加载").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onAllNodesWithText("加载更多候选").assertCountEquals(0)
            compose.onAllNodesWithText("重试加载").assertCountEquals(1)
            compose.onNodeWithText("第一条候选").assertExists()
            compose.onNodeWithText("重试加载").performScrollTo()
            capture("page-retry")
            failNext.set(false)
            compose.onNodeWithText("重试加载").performClick()
            compose.onNodeWithText("第二条候选").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText("第一条候选").assertExists()
            compose.onAllNodesWithText("重试加载").assertCountEquals(0)
            compose.onAllNodesWithText("加载更多候选").assertCountEquals(0)
        } finally {
            f.clean()
        }
    }

    @Test
    fun longSearchResultsAreComposedAsTheyScrollIntoView() {
        val f = ChoiceFixture()
        val selected = AtomicReference<Track?>()
        try {
            val song = f.song()
            val candidates = (1..80).map { index ->
                song.copy(
                    title = "候选曲目 $index",
                    artist = "",
                    album = "",
                    duration = 0,
                    provider = Provider.AMLL,
                    sourceId = "candidate-$index",
                )
            }
            compose.activityRule.scenario.onActivity { activity ->
                activity.setContent {
                    MaterialTheme {
                        SearchSheet(
                            f.graph,
                            song,
                            {},
                            initialSource = Provider.AMLL,
                            loadPage = { _, _, _, _, _ -> SearchPage(candidates) },
                        ) { selected.set(it) }
                    }
                }
            }
            compose.onNodeWithText("搜索歌曲").performClick()
            // Preparing search variants and ranking run outside Compose's idling resources.
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("已显示 80 首").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("已显示 80 首").assertExists()
            val list = compose.onNodeWithTag("search-results")
            list.performScrollToIndex(2)
            val composed = compose.onAllNodesWithText("候选曲目", substring = true).fetchSemanticsNodes().size
            assertTrue("Expected a visible subset of candidate rows", composed in 1 until candidates.size)
            list.performScrollToNode(hasText("候选曲目 80"))
            compose.onAllNodesWithText("00:00", substring = true).assertCountEquals(0)
            compose.onNodeWithText("候选曲目 80").performClick()
            assertEquals("candidate-80", selected.get()?.sourceId)
        } finally {
            f.clean()
        }
    }

    private fun assertProviderRow() {
        val bounds = LYRIC_PROVIDERS.map { provider ->
            compose
                .onNodeWithTag("provider-choice-${provider.name}")
                .assertIsDisplayed()
                .getUnclippedBoundsInRoot()
        }
        bounds.forEach { assertEquals(bounds.first().top.value, it.top.value, .5f) }
        bounds.zipWithNext().forEach { (a, b) -> assertTrue(a.right <= b.left) }
        compose.onNodeWithText("网易云").assertExists()
        compose.onAllNodesWithText("网易云音乐").assertCountEquals(0)
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        android.os.SystemClock.sleep(350)
        val image =
            androidx.test.platform.app.InstrumentationRegistry.getInstrumentation()
                .uiAutomation
                .takeScreenshot()!!
        File(compose.activity.externalCacheDir, "search-layout-$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
