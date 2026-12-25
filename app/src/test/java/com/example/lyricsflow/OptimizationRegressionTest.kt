package com.example.lyricsflow

import com.example.lyricsflow.core.LyricParser
import com.example.lyricsflow.data.Transfer
import org.junit.Assert.assertEquals
import org.junit.Test

class OptimizationRegressionTest {
    @Test
    fun utf8ByteLengthMatchesActualEncoding() {
        val samples = listOf(
            "",
            "hello world",
            "café résumé naïve",
            "偏愛 張芸京 君の声",
            "🎵✨🌊LyricsFlow🎧",
            "mixed A é 歌 🎶 end",
        )
        for (sample in samples) {
            assertEquals(
                "Mismatch for: $sample",
                sample.toByteArray(Charsets.UTF_8).size.toLong(),
                Transfer.utf8ByteLength(sample),
            )
        }
    }

    @Test
    fun lyricParserHandlesPrecompiledFormats() {
        val lrc = "[offset:100]\n[00:01.00]<00:01.00>Hello <00:01.50>world"
        val parsedLrc = LyricParser.parse(lrc, 5000)
        assertEquals(1, parsedLrc.size)
        assertEquals(1100L, parsedLrc[0].start)
        assertEquals(2, parsedLrc[0].words.size)

        val yrc = "[1000,2000](1000,500,0)La(1500,500,0)la"
        val parsedYrc = LyricParser.parse(yrc, 5000)
        assertEquals("Lala", parsedYrc.single().text)
        assertEquals(2, parsedYrc.single().words.size)

        val qrc = "[1000,2000]He(1000,500)llo(1500,500)"
        val parsedQrc = LyricParser.parse(qrc, 5000)
        assertEquals("Hello", parsedQrc.single().text)
        assertEquals(2, parsedQrc.single().words.size)
    }
}
