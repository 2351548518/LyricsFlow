package com.example.lyricsflow.core

/** Search spelling only. Never rewrite playback metadata, lyric text or storage keys. */
internal object SearchChinese {
    private fun dictionary(name: String): List<Pair<String, String>> =
        checkNotNull(javaClass.getResourceAsStream("/opencc/$name.txt"))
            .bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.map { row ->
                    row.substringBefore('\t') to row.substringAfter('\t').substringBefore(' ')
                }.toList()
            }

    private object Tables {
        val characters = dictionary("TSCharacters").associate { (source, target) ->
            source.codePointAt(0) to target
        }
        // Match the longest phrase first, including exceptions such as 乾坤 vs 乾杯.
        val phrases = dictionary("TSPhrases").sortedByDescending { it.first.length }
            .groupBy { it.first.first() }
    }

    fun simplified(text: String): String {
        if (text.none { it in '\u3400'..'\u9fff' || it.isHighSurrogate() } ||
            text.any { it in '\u3040'..'\u30ff' || it in '\uac00'..'\ud7af' }) return text
        var output: StringBuilder? = null
        var start = 0
        var i = 0
        while (i < text.length) {
            val phrase = Tables.phrases[text[i]]?.firstOrNull { text.startsWith(it.first, i) }
            val code = text.codePointAt(i)
            val replacement = phrase?.second ?: Tables.characters[code]
            if (replacement != null) {
                if (output == null) output = StringBuilder(text.length)
                output.append(text, start, i).append(replacement)
                i += phrase?.first?.length ?: Character.charCount(code)
                start = i
            } else i += Character.charCount(code)
        }
        return output?.append(text, start, text.length)?.toString() ?: text
    }
}
