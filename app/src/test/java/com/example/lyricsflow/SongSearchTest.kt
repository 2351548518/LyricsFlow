package com.example.lyricsflow

import com.example.lyricsflow.core.*
import org.junit.Assert.*
import org.junit.Test

class SongSearchTest {
    @Test
    fun simplifiedSearchKeepsOriginalFallbackAndPlaybackIdentity() {
        val track = Track("我不難過", "孫燕姿", "未完成", 320000)
        val key = track.key
        val input = "${track.title} ${track.artist}"
        val queries = SongSearch.queries(input, track)
        assertEquals(queries.first(), SongSearch.primaryQuery(input))
        assertEquals("偏爱 张芸京", SongSearch.primaryQuery(" 偏愛　張芸京 "))
        assertEquals(listOf("我不难过 孙燕姿", input, "我不难过"), queries)
        assertEquals(listOf("聆听", "聆聽"), SongSearch.queries("聆聽", expand = false))
        assertEquals(listOf("我不难过"), SongSearch.queries("我不难过"))
        assertEquals("我不難過", track.title)
        assertEquals(key, track.key)
        assertEquals(emptyList<String>(), SongSearch.queries("   "))
    }

    @Test
    fun scriptEquivalenceAppliesToRankingCreditsAndAlbumButKeepsRecordingChecks() {
        val current = song("後來", "劉若英", album = "我等你來")
        val target = song("后来", "刘若英", album = "我等你来")
        val other = target.copy(sourceId = "alternate", album = "另一张")
        assertEquals(target, SongSearch.automatic(current, listOf(other, target)))
        assertEquals(current, SongSearch.automatic(target, listOf(current)))
        assertEquals(target, SongSearch.rank(listOf(song("后天"), target), "後來").first())
        assertEquals(1.0, SongSearch.similarity("愛與誠", "爱与诚"), 0.0)
        for (version in listOf("現場", "粵語", "演唱會", "純音樂", "伴奏", "Live")) {
            assertNull(version, SongSearch.automatic(current, listOf(target.copy(title = "後來（$version）"))))
        }
        assertNull(SongSearch.automatic(current, listOf(target.copy(artist = "刘若英 / 别人"))))
        assertNull(SongSearch.automatic(current, listOf(target.copy(duration = current.duration + 5001))))
    }

    @Test
    fun phrasesAndNonChineseQueriesKeepTheirSpelling() {
        assertEquals("乾坤与干杯", SongSearch.queries("乾坤與乾杯").first())
        assertEquals("愛を知る", SongSearch.queries("愛を知る").single())
        assertEquals("愛してる", SongSearch.queries("愛してる").single())
        assertEquals("사랑", SongSearch.queries("사랑").single())
        assertEquals("Love Story", SongSearch.queries("Love Story").single())
        assertEquals("雨天", SongSearch.queries("雨天").single())
        assertEquals("听见 Love 2026", SongSearch.queries("聽見 Love 2026").first())
    }

    @Test
    fun versionAbbreviationsMatchWithoutAcceptingDifferentRecordings() {
        val current = Track("Sparkle - movie ver.", "RADWIMPS", duration = 537000)
        val native = current.copy(title = "Sparkle (Movie Version)", duration = 534000)
        assertNotNull(SongSearch.automatic(current, listOf(native)))
        for (wrong in
            listOf(
                "Sparkle (Original Version)",
                "Sparkle (English Version)",
                "Sparkle (Live)",
                "Sparkle",
            )) {
            assertNull(wrong, SongSearch.automatic(current, listOf(native.copy(title = wrong))))
        }
        assertNull(SongSearch.automatic(current, listOf(native.copy(duration = 410000))))
        assertNull(SongSearch.automatic(current, listOf(native.copy(artist = "Cover singer"))))
    }

    @Test
    fun discoveryCanOmitVersionWhileAcceptanceRetainsIt() {
        assertEquals("Sparkle", SongSearch.discoveryTitle("Sparkle - movie ver."))
        assertEquals("Sparkle", SongSearch.discoveryTitle("Sparkle (Movie Version)"))
        assertEquals("Dream Lantern", SongSearch.discoveryTitle("Dream Lantern"))
        assertEquals("Song (Live)", SongSearch.discoveryTitle("Song (Live)"))
        assertNotEquals(
            SongSearch.recordingTitle("Song"),
            SongSearch.recordingTitle("Song (English ver.)"),
        )
    }

    private fun song(
        title: String,
        artist: String = "rionos",
        id: String = title,
        album: String = "Original",
        duration: Long = 286000,
    ) = Track(title, artist, album, duration, Provider.QQ, id, "001CNiOJ3VyAHu")

    @Test
    fun expandedQueriesHandleFullWidthAndTranslatedAliases() {
        val t = song("ウィアートル（旅人）")
        val queries = SongSearch.queries("${t.title} ${t.artist}", t)
        assertTrue(queries.contains("ウィアートル rionos"))
        assertTrue(queries.contains("ウィアートル"))
        assertTrue(queries.size <= 3)
        assertEquals("ウィアートル", SongSearch.withoutAliases("ウィアートル (旅人)"))
        assertEquals("fullwidth", SongSearch.normalized("ＦＵＬＬ－ＷＩＤＴＨ"))
    }

    @Test
    fun fuzzyRankingKeepsCandidatesAndDeduplicatesByProviderId() {
        val a = song("Love Story", "Taylor Swift", "1")
        val b = song("Another Song", "Someone", "2")
        val ranked = SongSearch.rank(listOf(b, a, a.copy(album = "Duplicate")), "Love Stroy")
        assertEquals("1", ranked.first().sourceId)
        assertEquals(2, ranked.size)
        assertTrue(ranked.contains(b))
        assertTrue(SongSearch.similarity("Love Stroy", "Love Story") > .7)
    }

    @Test
    fun translatedAliasesMatchButWrongArtistDurationAndVersionsDoNotBind() {
        val current = song("ウィアートル (旅人)")
        val correct = song("ウィアートル", id = "1")
        assertEquals(correct, SongSearch.automatic(current, listOf(correct)))
        assertNull(SongSearch.automatic(current, listOf(correct.copy(artist = "A cover singer"))))
        assertNull(SongSearch.automatic(current, listOf(correct.copy(duration = 310000))))
        assertNull(SongSearch.automatic(current, listOf(correct.copy(title = "ウィアートル (Live)"))))
        assertNull(SongSearch.automatic(song("Song"), listOf(song("Song (中文版)"))))
    }

    @Test
    fun ambiguousEditionsNeedAlbumOrManualConfirmation() {
        val first = song("Song", id = "1", album = "First")
        val second = song("Song", id = "2", album = "Second", duration = 289000)
        assertNull(SongSearch.automatic(song("Song", album = "Unknown"), listOf(first, second)))
        assertEquals(
            second,
            SongSearch.automatic(song("Song", album = "Second"), listOf(first, second)),
        )
        assertNull(SongSearch.automatic(song("Song", artist = ""), listOf(first)))
    }

    @Test
    fun avidCreditsUseAliasesAndCommasWithoutAcceptingDifferentVocalists() {
        val current = song("Avid", "SawanoHiroyuki[nZk], mizuki", duration = 249000)
        val candidate = song("Avid", "SawanoHiroyuki[nZk] / 瑞葵(mizuki)", duration = 250293)
        assertNotNull(SongSearch.automatic(current, listOf(candidate)))
        assertNull(
            SongSearch.automatic(
                current,
                listOf(candidate.copy(artist = "SawanoHiroyuki[nZk] / Laco")),
            )
        )
        assertNull(
            SongSearch.automatic(current, listOf(candidate.copy(artist = "SawanoHiroyuki[nZk]")))
        )
        assertTrue(
            SongSearch.queries("${current.title} ${current.artist}", current)
                .contains("Avid SawanoHiroyuki[nZk]")
        )
    }

    @Test
    fun sameRecordingReleasesNeedNotFailOnAlbumAliases() {
        val current =
            song("Avid", "SawanoHiroyuki[nZk], mizuki", album = "Unknown", duration = 249000)
        val one =
            song(
                "Avid",
                "SawanoHiroyuki[nZk] / 瑞葵(mizuki)",
                id = "1",
                album = "Single",
                duration = 250293,
            )
        val two = one.copy(sourceId = "2", album = "V", duration = 249000)
        assertEquals(two, SongSearch.automatic(current, listOf(one, two)))
        val hol = song("ホロネス", "美波", album = "カワキヲアメク", duration = 317000)
        assertNotNull(
            SongSearch.automatic(
                hol,
                listOf(song("ホロネス (空虚)", "美波 (みなみ)", album = "カワキヲアメク (声嘶力竭)", duration = 317000)),
            )
        )
    }
}
