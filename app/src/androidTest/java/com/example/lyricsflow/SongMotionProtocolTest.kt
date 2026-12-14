package com.example.lyricsflow

import android.app.Application
import android.media.MediaMetadata
import androidx.compose.ui.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.lyricsflow.core.*
import com.example.lyricsflow.data.ApiFailure
import com.example.lyricsflow.data.Secrets
import com.example.lyricsflow.data.SongMotionFailure
import com.example.lyricsflow.data.SongMotionProtocol
import com.example.lyricsflow.data.SongMotionResult
import com.example.lyricsflow.data.Store
import com.example.lyricsflow.data.readTrack
import com.example.lyricsflow.data.trackJson
import com.example.lyricsflow.playback.PlayerMetadata
import com.example.lyricsflow.ui.LyricInk
import com.example.lyricsflow.ui.motionStyledText
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SongMotionProtocolTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val protocol = SongMotionProtocol(app)
    private val uri = URI(SongMotionProtocol.DEFAULT_URL)
    private val lyrics = Lyrics(listOf(
        Line(null, null, "Subtitle without timing"),
        Line(5700, 9200, "Soft light moves"),
        Line(9200, 13000, "朝が来る"),
        Line(13000, 15000, "♪"),
    ), Provider.LOCAL)
    private val inputs = SongMotionProtocol.inputs(lyrics)

    @Test fun firstRequestReadsWholeSongWithContextAndStableOffsets() {
        assertEquals(listOf(1, 2), inputs.map { it.id })
        val track = PlayerMetadata.track("player", MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Lights")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist")
            .putString(MediaMetadata.METADATA_KEY_ALBUM, "River songs")
            .putString(MediaMetadata.METADATA_KEY_GENRE, "Folk")
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION, "A river crossing at dusk")
            .build())!!
        assertEquals(track, readTrack(trackJson(track)))
        val song = SongMotionProtocol.song(track, SongMotionNotes(genre = "Dream pop"))
        val body = protocol.request(uri, SongMotionProtocol.DEFAULT_MODEL, song, lyrics, inputs.take(1))
        assertEquals("deepseek-flash", body.getString("model"))
        assertEquals("disabled", body.getJSONObject("thinking").getString("type"))
        assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
        val structured = protocol.request(uri, SongMotionProtocol.DEFAULT_MODEL, song, lyrics, inputs.take(1), structured = true)
        assertFalse(structured.getBoolean("store"))
        assertEquals("none", structured.getJSONObject("reasoning").getString("effort"))
        val format = structured.getJSONObject("text").getJSONObject("format")
        assertEquals("json_schema", format.getString("type"))
        assertTrue(format.getBoolean("strict"))
        val schema = format.getJSONObject("schema")
        assertEquals("[\"design\",\"lines\"]", schema.getJSONArray("required").toString())
        assertFalse(schema.getJSONObject("properties").has("version"))
        assertEquals(motionRequestInput(body).toString(), motionRequestInput(structured).toString())
        val input = motionRequestInput(body)
        assertEquals("[1]", input.getJSONArray("targetIds").toString())
        val context = input.getJSONObject("song")
        assertEquals("River songs", context.getString("album"))
        assertEquals("Dream pop", context.getJSONObject("genre").getString("text"))
        assertEquals("listener-note", context.getJSONObject("genre").getString("source"))
        assertEquals("A river crossing at dusk", context.getJSONObject("background").getString("text"))
        assertEquals("player-metadata", context.getJSONObject("background").getString("source"))
        assertFalse(SongMotionProtocol.song(Track("Unknown"), SongMotionNotes()).has("genre"))
        val rows = input.getJSONArray("lyrics")
        assertEquals("Subtitle without timing", rows.getJSONObject(0).getString("text"))
        val row = rows.getJSONObject(1)
        assertEquals(1, row.getInt("id"))
        assertEquals("11:light ", row.getJSONArray("units").getString(1))
        assertFalse(row.has("start"))
        assertFalse(row.has("end"))
        assertEquals("朝が来る", rows.getJSONObject(2).getString("text"))
        assertFalse(rows.getJSONObject(2).has("units"))
        val japanese = "夜の川に灯りが揺れる"
        val units = SongMotionProtocol.inputs(Lyrics(listOf(Line(0, 1000, japanese)), Provider.LOCAL)).single().units
        assertEquals(japanese, units.joinToString(""))
        assertFalse(units.any { it in listOf("の", "に", "が") })
    }

    @Test fun resolvesStylesByScopeAndComposesEntrances() {
        val row = JSONObject("""
            {"id":1,"styles":["emphasis"],"phrases":[
              {"end":11,"styles":["shimmer"],"onEnter":["quick","open"]},
              {"end":16,"styles":["soft"],"onEnter":[],"newRow":true}
            ]}
        """)
        val decoded = protocol.decode(motionDocument(JSONArray().put(row)), inputs, lyrics.lines.size)
        val line = decoded.lines.getValue(1)
        assertEquals(LyricMotionAlignment.CENTER, line.alignment)
        val phrases = line.phrases
        assertEquals("Soft light moves", phrases.joinToString("") { inputs.first().text.substring(it.start, it.end) })
        assertEquals(LyricFontFamily.SERIF, phrases.first().style.family)
        assertEquals(780, phrases.first().style.weight)
        assertEquals(1.25f, phrases.first().style.sizeScale!!, 0f)
        assertEquals(true, phrases.first().style.gradient)
        assertEquals(listOf(LyricPhraseEntrance.FADE, LyricPhraseEntrance.RISE, LyricPhraseEntrance.BLOOM),
            phrases.first().onEnter.map { it.type })
        assertEquals(420, phrases.first().onEnter.first { it.type == LyricPhraseEntrance.RISE }.durationMs)
        assertEquals(720, line.entranceDurationMs)
        assertEquals(LyricFontFamily.SANS_SERIF, phrases.last().style.family)
        assertTrue(phrases.last().newRow)
        assertTrue(phrases.last().onEnter.isEmpty())
        val saved = SongMotionProtocol.document(decoded.design, decoded.rows)
        assertEquals(decoded.lines, protocol.decode(saved, inputs, lyrics.lines.size).lines)
        assertEquals(decoded.lines, protocol.decode(saved.put("version", 1), inputs, lyrics.lines.size).lines)
    }

    @Test fun rendersChromaticStylesWithIndependentResets() {
        val rows = JSONArray().put(JSONObject("""
            {"id":1,"styles":["colorful"],"phrases":[
              {"end":11,"onEnter":["wipe"]}, {"end":16,"styles":["plain"]}
            ]}
        """))
        val document = motionDocument(rows)
        val design = document.getJSONObject("design")
        design.getJSONArray("styles")
            .put(JSONObject("""{"id":"colorful","family":"wide","color":"#8C2D8E","gradientEnd":"#136571",
                "widthScale":1.17,"sizeScale":1.52,"mark":"marker","finish":"glow"}"""))
            .put(JSONObject("""{"id":"plain","color":"auto","gradientEnd":"none","mark":"none","finish":"plain"}"""))
        design.getJSONArray("motions").put(JSONObject("""{"id":"wipe","type":"wipe-up","durationMs":620}"""))
        val batch = protocol.decode(document, inputs, lyrics.lines.size)
        val line = batch.lines.getValue(1)
        assertEquals(0xff8c2d8e.toInt(), line.phrases.first().style.color?.argb)
        assertEquals(LyricMark.MARKER, line.phrases.first().style.mark)
        assertEquals(LyricPhraseEntrance.WIPE_UP, line.phrases.first().onEnter.last().type)
        assertEquals(line, protocol.decode(SongMotionProtocol.document(batch.design, batch.rows), inputs, lyrics.lines.size).lines[1])

        val ink = LyricInk(Color.Black, Color.White, background = Color(0xfff4ece2))
        val styled = motionStyledText(inputs.first().text, line, 24f, Color.Black, ink, 1f, maxSize = 32f)
        val first = styled.spanStyles.first().item
        assertNotNull(first.brush)
        assertNotNull(first.shadow)
        assertEquals(1.12f, first.textGeometricTransform!!.scaleX, .001f)
        assertEquals(32f, first.fontSize.value, .001f)
        assertEquals(1, styled.getStringAnnotations(0, styled.length).size)
        val last = styled.spanStyles.last().item
        assertNull(last.brush)
        assertNull(last.shadow)
        assertEquals(Color.Black, last.color)

        design.getJSONArray("styles").getJSONObject(3).put("color", "url(example)")
        assertTrue(runCatching { protocol.decode(document, inputs, lyrics.lines.size) }.isFailure)
    }

    @Test fun earlierDesignRemainsReadableWhenTheUpgradedRequestFails() = runBlocking {
        val graph = AppGraph(app, monitorPlayback = false, secrets = Secrets(app, "qa-model"), songMotionPost = { _, _, _ -> throw ApiFailure("Offline", 403) })
        val track = Track("Cached motion ${UUID.randomUUID()}")
        val notes = SongMotionNotes()
        val url = "https://model.example/v1"
        val model = "visual-qa"
        val legacy = motionDocument(JSONArray().put(JSONObject().put("id", 1))).put("version", 1)
        val contextHash = digest(SongMotionProtocol.song(track, notes).toString())
        val cacheId = digest("song-motion:1:${track.key}:$contextHash:${lyrics.source}:${lyrics.hash}:$url:$model")
        graph.store.put("motion", cacheId, legacy.toString())
        try {
            val offline = graph.songMotion.load(track, lyrics, notes, url, model, consent = false)
            assertTrue(offline is SongMotionResult.Ready)
            graph.secrets.write("local-motion-test-key", url)
            val rejected = graph.songMotion.load(track, lyrics, notes, url, model, consent = true)
            assertEquals(SongMotionFailure.AUTH, (rejected as SongMotionResult.Failed).reason)
            assertEquals((offline as SongMotionResult.Ready).plan, rejected.plan)
        } finally {
            graph.secrets.write("")
            graph.scope.cancel()
        }
    }

    @Test fun rejectsUnsafeOrMismatchedRowsWhileKeepingOtherRows() {
        val valid = JSONObject("""{"id":1}""")
        val invalid = JSONObject("""{"id":2,"phrases":[{"end":99}]}""")
        val script = JSONObject("""{"id":2,"script":"console.log(1)"}""")
        val unknownStyle = JSONObject("""{"id":2,"styles":["missing"]}""")
        for (row in listOf(invalid, script, unknownStyle)) {
            val decoded = protocol.decode(motionDocument(JSONArray().put(valid).put(row)), inputs, lyrics.lines.size)
            assertEquals(setOf(1, 2), decoded.lines.keys)
            assertEquals("""{"id":2}""", decoded.rows.last().toString())
            val fallback = decoded.lines.getValue(2).phrases.single()
            assertEquals(inputs.last().text.length, fallback.end)
            assertEquals(listOf(LyricPhraseEntrance.FADE, LyricPhraseEntrance.RISE), fallback.onEnter.map { it.type })
        }
        val splitInsideWord = motionDocument(JSONArray().put(JSONObject("""{"id":1,"phrases":[{"end":3},{"end":16}]}""")))
        assertEquals("""{"id":1}""", protocol.decode(splitInsideWord, inputs, 4).rows.first().toString())
        val conflicting = JSONObject("""{"id":1,"styles":["emphasis"]}""")
        val duplicates = protocol.decode(motionDocument(JSONArray().put(conflicting).put(valid)), inputs, 4)
        assertEquals(LyricFontFamily.SANS_SERIF, duplicates.lines.getValue(1).phrases.single().style.family)
        val wrongVersion = motionDocument(JSONArray().put(valid)).put("version", SongMotionProtocol.FORMAT_VERSION + 1)
        assertTrue(runCatching { protocol.decode(wrongVersion, inputs, 4) }.isFailure)
        val tooLarge = motionDocument(JSONArray().put(valid))
        tooLarge.getJSONObject("design").getJSONArray("styles").getJSONObject(0).put("sizeScale", 4)
        assertTrue(runCatching { protocol.decode(tooLarge, inputs, 4) }.isFailure)
    }

    @Test fun continuationUsesTheSameDesignAndAChangedContextHasItsOwnCache() = runBlocking {
        var calls = 0
        val longSong = Lyrics(List(101) { id ->
            Line(id * 1000L, (id + 1) * 1000L, if (id == 100) "Last verse changes the story" else "Verse $id")
        }, Provider.LOCAL)
        val graph = AppGraph(app, monitorPlayback = false, secrets = Secrets(app, "qa-model"), songMotionPost = { url, body, _ ->
            assertEquals(SongMotionProtocol.DEFAULT_URL + "/responses", url)
            val request = motionRequestInput(body)
            val rows = request.getJSONArray("lyrics")
            val beginning = calls++ % 2 == 0
            if (beginning) {
                assertEquals(101, rows.length())
                assertEquals("Last verse changes the story", rows.getJSONObject(100).getString("text"))
                assertFalse(rows.getJSONObject(100).has("units"))
            } else {
                val format = body.getJSONObject("text").getJSONObject("format").getJSONObject("schema")
                assertEquals("[\"lines\"]", format.getJSONArray("required").toString())
                assertFalse(motionMessages(body).getJSONObject(0).getString("content").contains("moodArc"))
                assertEquals("Folk: gentle pulse", request.getJSONObject("design").getJSONObject("analysis").getString("genreUse"))
                assertEquals(1, rows.length())
                assertEquals(100, rows.getJSONObject(0).getInt("id"))
            }
            val assignments = JSONArray()
            repeat(rows.length()) { index ->
                if (rows.getJSONObject(index).has("units"))
                    assignments.put(JSONObject().put("id", rows.getJSONObject(index).getInt("id")))
            }
            motionStructuredResponse(motionDocument(assignments, withDesign = beginning))
        })
        val track = Track("Long form test ${UUID.randomUUID()}")
        try {
            graph.secrets.write("song-motion-test-key", SongMotionProtocol.DEFAULT_URL)
            suspend fun load(notes: SongMotionNotes) = graph.songMotion.load(track, longSong, notes,
                SongMotionProtocol.DEFAULT_URL, SongMotionProtocol.DEFAULT_MODEL, consent = true) as SongMotionResult.Ready
            val first = load(SongMotionNotes())
            assertEquals(101, first.plan.lines.size)
            assertEquals(first, load(SongMotionNotes()))
            assertEquals(2, calls)
            assertEquals(first, load(SongMotionNotes(genre = "Dream pop")))
            assertEquals(4, calls)
        } finally {
            graph.secrets.write("")
            graph.scope.cancel()
        }
    }

    @Test fun manualRetryContinuesFromTheFirstUnfinishedBatch() = runBlocking {
        val song = Lyrics(List(101) { Line(it * 1000L, null, "Verse $it") }, Provider.LOCAL)
        val track = Track("Resume ${UUID.randomUUID()}")
        val url = "https://qa.invalid/v1"
        val batches = mutableListOf<Int>()
        val name = "resume-test-${UUID.randomUUID()}.db"
        val graph = AppGraph(app, monitorPlayback = false, store = Store(app, name),
            secrets = Secrets(app, "qa-model"), songMotionPost = { _, body, _ ->
            val request = motionRequestInput(body)
            val ids = request.getJSONArray("targetIds")
            batches.add(ids.getInt(0))
            if (batches.size == 2 || batches.size == 5) throw ApiFailure("limit", httpStatus = 429)
            val rows = JSONArray()
            repeat(ids.length()) { rows.put(JSONObject().put("id", ids.getInt(it))) }
            motionCompletion(motionDocument(rows, withDesign = !request.has("design")))
        })
        try {
            graph.secrets.write("test-key", url)
            suspend fun load() = graph.songMotion.load(track, song, SongMotionNotes(), url, "qa", true)
            assertEquals(SongMotionFailure.RATE_LIMIT, (load() as SongMotionResult.Failed).reason)
            val ready = load() as SongMotionResult.Ready
            assertEquals(101, ready.plan.lines.size)
            graph.store.clearCache()
            assertEquals(ready, load())
            assertEquals(listOf(0, 100, 100), batches)
            graph.songMotion.clearCache()
            assertEquals(SongMotionFailure.RATE_LIMIT, (load() as SongMotionResult.Failed).reason)
            graph.songMotion.clearCache()
            assertTrue(load() is SongMotionResult.Ready)
            assertEquals("Clearing motion removes both completed and incomplete plans",
                listOf(0, 100, 100, 0, 100, 0, 100), batches)
        } finally {
            graph.secrets.write("")
            graph.scope.cancel()
            graph.store.close()
            app.deleteDatabase(name)
        }
    }

    @Test fun retriesBlankOrInvalidJsonOnceAndKeepsAUsefulFailureReason() = runBlocking {
        val valid = motionDocument(JSONArray().put(JSONObject().put("id", 1)))
        for (content in listOf("   ", "{\"format\":")) {
            var calls = 0
            val result = loadTestSong { body ->
                if (++calls == 1) completion(content) else {
                    assertEquals(.25, body.getDouble("temperature"), 0.0)
                    assertTrue(body.getJSONArray("messages").getJSONObject(0).getString("content")
                        .contains("previous response was incomplete or unusable"))
                    motionCompletion(valid)
                }
            }
            assertTrue(result is SongMotionResult.Ready)
            assertEquals(2, calls)
        }
        var emptyCalls = 0
        val repeatedEmpty = loadTestSong {
            emptyCalls++
            completion("   ")
        }
        assertEquals(SongMotionResult.Failed(SongMotionFailure.EMPTY), repeatedEmpty)
        assertEquals(2, emptyCalls)
    }

    @Test fun retriesTruncatedResultsInSmallerBatches() = runBlocking {
        val allTimed = Lyrics(List(4) { Line(it * 2000L, (it + 1) * 2000L, "Timed verse $it") }, Provider.LOCAL)
        val requested = mutableListOf<List<Int>>()
        val result = loadTestSong(allTimed) { body ->
            val request = motionRequestInput(body)
            val lyrics = request.getJSONArray("lyrics")
            val targets = (0 until lyrics.length()).map { lyrics.getJSONObject(it) }.filter { it.has("units") }
            requested += targets.map { it.getInt("id") }
            if (requested.size == 1) completion("{", finishReason = "length") else {
                assertEquals(requested.size > 2, request.has("design"))
                val rows = JSONArray(targets.map { JSONObject().put("id", it.getInt("id")) })
                motionCompletion(motionDocument(rows, withDesign = requested.size == 2))
            }
        }
        assertEquals(listOf(listOf(0, 1, 2, 3), listOf(0, 1), listOf(2, 3)), requested)
        assertEquals(4, (result as SongMotionResult.Ready).plan.lines.size)
    }

    @Test fun normalizesObservedProviderResponseBeforeSavingCanonicalRules() {
        val allRows = JSONArray(List(4) { id -> JSONObject().put("id", id) })
        val response = motionDocument(allRows)
        val analysis = response.getJSONObject("design").getJSONObject("analysis")
        analysis.put("mood", analysis.remove("moodArc"))
        assertTrue(runCatching { protocol.decode(response, inputs.take(1), lyrics.lines.size) }.isFailure)
        val first = protocol.decodeCompletion(motionCompletion(response), inputs.take(1), lyrics.lines.size, null)
        assertEquals(setOf(1), first.lines.keys)
        val normalized = first.design.json.getJSONObject("analysis")
        assertEquals("Doubt turns into resolve", normalized.getString("moodArc"))
        assertFalse(normalized.has("mood"))

        val second = protocol.decodeCompletion(motionCompletion(response), inputs.drop(1), lyrics.lines.size, first.design)
        assertEquals(setOf(2), second.lines.keys)
        assertSame(first.design, second.design)
    }

    @Test fun distinguishesRateLimitAndAuthenticationFromTransientFailure() = runBlocking {
        for ((status, reason) in listOf(429 to SongMotionFailure.RATE_LIMIT, 401 to SongMotionFailure.AUTH)) {
            var calls = 0
            val result = loadTestSong {
                calls++
                throw ApiFailure("test response", httpStatus = status)
            }
            assertEquals(SongMotionResult.Failed(reason), result)
            assertEquals(1, calls)
        }
        var calls = 0
        val result = loadTestSong {
            if (++calls == 1) throw ApiFailure("test response", httpStatus = 503)
            motionCompletion(motionDocument(JSONArray().put(JSONObject().put("id", 1))))
        }
        assertTrue(result is SongMotionResult.Ready)
        assertEquals(2, calls)
    }

    @Test fun fallsBackToChatCompletionsWhenStructuredOutputIsUnavailable() = runBlocking {
        val requests = mutableListOf<String>()
        val result = loadTestSong(baseUrl = SongMotionProtocol.DEFAULT_URL) { body ->
            if (body.has("input")) {
                requests += "responses"
                throw ApiFailure("unsupported endpoint", httpStatus = 404)
            }
            requests += "chat"
            assertEquals("json_object", body.getJSONObject("response_format").getString("type"))
            motionCompletion(motionDocument(JSONArray().put(JSONObject().put("id", 1))))
        }
        assertTrue(result is SongMotionResult.Ready)
        assertEquals(listOf("responses", "chat"), requests)
    }

    @Test fun preservesValidDesignWhenTheRemainingBatchFails() = runBlocking {
        val allTimed = Lyrics(List(4) { Line(it * 2000L, (it + 1) * 2000L, "Timed verse $it") }, Provider.LOCAL)
        var calls = 0
        val result = loadTestSong(allTimed) {
            when (++calls) {
                1 -> completion("{", finishReason = "length")
                2 -> motionCompletion(motionDocument(JSONArray().put(JSONObject("""{"id":0,"styles":["emphasis"]}"""))))
                else -> completion(" ")
            }
        } as SongMotionResult.Failed
        assertEquals(4, calls)
        assertEquals(SongMotionFailure.EMPTY, result.reason)
        val lines = result.plan!!.lines
        assertEquals(setOf(0, 1, 2, 3), lines.keys)
        assertEquals(LyricFontFamily.SERIF, lines.getValue(0).phrases.single().style.family)
        assertEquals(LyricFontFamily.SANS_SERIF, lines.getValue(3).phrases.single().style.family)
    }

    private suspend fun loadTestSong(
        lyrics: Lyrics = this.lyrics, baseUrl: String = "https://model.example/v1", reply: (JSONObject) -> JSONObject,
    ): SongMotionResult {
        val graph = AppGraph(app, monitorPlayback = false, secrets = Secrets(app, "qa-model"), songMotionPost = { _, body, _ -> reply(body) })
        try {
            graph.secrets.write("song-motion-test-key", baseUrl)
            return graph.songMotion.load(Track("Motion recovery ${UUID.randomUUID()}"), lyrics, SongMotionNotes(),
                baseUrl, SongMotionProtocol.DEFAULT_MODEL, consent = true)
        } finally {
            graph.secrets.write("")
            graph.scope.cancel()
        }
    }
}

private fun motionMessages(body: JSONObject) = body.optJSONArray("input") ?: body.getJSONArray("messages")

internal fun motionRequestInput(body: JSONObject) = JSONObject(motionMessages(body).getJSONObject(1).getString("content"))

internal fun motionDocument(lines: JSONArray, withDesign: Boolean = true): JSONObject = JSONObject()
    .put("format", "lyricsflow.song-motion").put("version", SongMotionProtocol.FORMAT_VERSION).put("lines", lines).apply {
        if (withDesign) put("design", JSONObject("""
            {
              "analysis":{"theme":"Coming home","moodArc":"Doubt turns into resolve","imagery":["light"],
                "genreUse":"Folk: gentle pulse","backgroundUse":"Night crossing","direction":"Soft base with strong peaks"},
              "styles":[{"id":"soft","family":"sans-serif","sizeScale":0.9,"weight":400},
                {"id":"emphasis","family":"serif","sizeScale":1.25,"weight":780},{"id":"shimmer","gradient":true}],
              "motions":[{"id":"fade","type":"fade","durationMs":480},{"id":"lift","type":"rise","durationMs":620},
                {"id":"quick","type":"rise","durationMs":420},{"id":"open","type":"bloom","durationMs":720}],
              "defaults":{"styles":["soft"],"onEnter":["fade"]},
              "sections":[{"fromLine":0,"throughLine":2,"mood":"Quiet","alignment":"center","onEnter":["lift"]}]
            }
        """))
    }

internal fun motionCompletion(document: JSONObject) = completion(document.toString())

internal fun motionStructuredResponse(document: JSONObject): JSONObject {
    val generated = JSONObject(document.toString()).apply {
        remove("format")
        remove("version")
    }
    return JSONObject().put("status", "completed").put("output", JSONArray().put(JSONObject()
        .put("type", "message").put("role", "assistant").put("content", JSONArray().put(JSONObject()
            .put("type", "output_text").put("text", generated.toString())))))
}

private fun completion(content: String, finishReason: String = "stop") = JSONObject().put("choices", JSONArray().put(JSONObject()
    .put("finish_reason", finishReason).put("message", JSONObject().put("content", content))))
