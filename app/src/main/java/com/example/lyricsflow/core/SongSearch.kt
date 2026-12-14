package com.example.lyricsflow.core

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

data class SearchPage(
    val tracks: List<Track>,
    val more: Boolean = false,
    val total: Int? = null,
    val channel: String = "",
    val note: String = "",
)

object SongSearch {
    private val brackets = Regex("\\([^)]*\\)|（[^）]*）|【[^】]*】|\\[[^]]*]")
    private val versionSpelling =
        Regex(
            "\\b(movie|english|japanese|korean|original|album|single|tv)\\s+ver(?:sion)?\\.?(?=$|[\\s)\\]）】-])",
            RegexOption.IGNORE_CASE,
        )
    private val discoverySuffix =
        Regex(
            "\\s*(?:[-–—]\\s*|[（(\\[【])(?:movie|english|japanese|korean|original|album|single|tv)\\s+ver(?:sion)?\\.?\\s*[)）\\]】]?\\s*$",
            RegexOption.IGNORE_CASE,
        )
    private val versions =
        Regex(
            "live|remix|cover|acoustic|instrumental|karaoke|sped|slowed|version|edit|english|japanese|korean|现场|演唱会|翻唱|伴奏|纯音乐|重制|混音|合唱|独唱|国语|粤语|日语|韩语|英文|版",
            RegexOption.IGNORE_CASE,
        )

    fun normalized(text: String): String {
        val value = SearchChinese.simplified(Normalizer.normalize(text, Normalizer.Form.NFKC))
            .lowercase(Locale.ROOT)
        return buildString(value.length) {
            var i = 0
            while (i < value.length) {
                val code = value.codePointAt(i)
                if (Character.isLetterOrDigit(code)) appendCodePoint(code)
                i += Character.charCount(code)
            }
        }
    }

    /** Normalize equivalent version spellings without discarding recording qualifiers. */
    fun recordingTitle(text: String): String =
        normalized(versionSpelling.replace(withoutAliases(text)) { "${it.groupValues[1]} version" })

    /** Broader discovery only; acceptance must still compare the complete recording title. */
    fun discoveryTitle(text: String): String {
        val title = withoutAliases(text)
        return discoverySuffix.replace(title, "").trim().ifBlank { title }
    }

    /** Only remove translated aliases; keep performance/version qualifiers significant. */
    fun withoutAliases(text: String): String =
        brackets
            .replace(text) { match ->
                val inner = match.value.drop(1).dropLast(1)
                if (
                    versions.containsMatchIn(SearchChinese.simplified(inner)) ||
                        inner.none {
                            it in '\u3400'..'\u9fff' ||
                                it in '\u3040'..'\u30ff' ||
                                it in '\uac00'..'\ud7af'
                        }
                )
                    match.value
                else " "
            }
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun cleanQuery(query: String) =
        Normalizer.normalize(query.trim(), Normalizer.Form.NFKC).replace(Regex("\\s+"), " ").trim()

    fun primaryQuery(query: String) = SearchChinese.simplified(cleanQuery(query))

    fun queries(query: String, current: Track? = null, expand: Boolean = true): List<String> {
        val q = cleanQuery(query)
        if (q.isBlank()) return emptyList()
        val primary = SearchChinese.simplified(q)
        val result = linkedSetOf(primary, q)
        if (!expand) return result.toList()
        result += withoutAliases(primary)
        if (current != null && normalized(q) == normalized("${current.title} ${current.artist}")) {
            val title = withoutAliases(SearchChinese.simplified(current.title))
            val artist = SearchChinese.simplified(current.artist)
            result += "$title ${withoutAliases(artist)}".trim()
            val lead = artist.split(Regex("\\s*[,，/、;&]\\s*")).first().trim()
            if (lead != artist.trim()) result += "$title $lead"
            result += title
        }
        return result.filter { it.isNotBlank() }.take(3)
    }

    fun identity(t: Track): String =
        "${t.provider}:${t.sourceId.ifBlank { t.mid.ifBlank { t.key } }}"

    fun similarity(left: String, right: String): Double {
        val a = normalized(left).take(256)
        val b = normalized(right).take(256)
        if (a == b) return if (a.isEmpty()) 0.0 else 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0
        if (a.contains(b) || b.contains(a))
            return .72 + .28 * minOf(a.length, b.length) / max(a.length, b.length)
        var previous = IntArray(b.length + 1) { it }
        a.forEachIndexed { i, ac ->
            val next = IntArray(b.length + 1)
            next[0] = i + 1
            b.forEachIndexed { j, bc ->
                next[j + 1] =
                    minOf(next[j] + 1, previous[j + 1] + 1, previous[j] + if (ac == bc) 0 else 1)
            }
            previous = next
        }
        return 1.0 - previous.last().toDouble() / max(a.length, b.length)
    }

    fun rank(rows: List<Track>, query: String, current: Track? = null): List<Track> {
        val contextualTitle = current?.takeIf {
            normalized(query) in setOf(normalized(it.title), normalized("${it.title} ${it.artist}"))
        }?.let { withoutAliases(it.title) }
        val queryWithoutAliases = withoutAliases(query)
        return rows.distinctBy(::identity)
            .map { track ->
                val title = withoutAliases(track.title)
                val score = maxOf(
                    similarity(query, track.title),
                    similarity(query, track.artist),
                    similarity(queryWithoutAliases, "$title ${track.artist}"),
                )
                val contextualScore = contextualTitle?.let { .25 * similarity(it, title) } ?: 0.0
                track to (score + contextualScore)
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }

    data class MatchDecision(val track: Track?, val reason: String, val candidates: Int)

    /** Keep aliases supplied by the same credit together: 瑞葵(mizuki) is one artist. */
    fun artistGroups(raw: String): List<Set<String>> =
        raw.split(
                Regex(
                    "\\s*(?:,|，|/|、|;|；|&|\\+|\\bfeat\\.?|\\bft\\.?)\\s*",
                    RegexOption.IGNORE_CASE,
                )
            )
            .filter { it.isNotBlank() }
            .map { credit ->
                val parens = Regex("\\(([^)]*)\\)|（([^）]*)）")
                val aliases =
                    parens
                        .findAll(credit)
                        .map { it.groupValues[1].ifBlank { it.groupValues[2] } }
                        .filter { !versions.containsMatchIn(SearchChinese.simplified(it)) }
                        .toList()
                (listOf(credit, parens.replace(credit, " ")) + aliases)
                    .map(::normalized)
                    .filter { it.isNotBlank() }
                    .toSet()
            }

    private fun creditsAgree(left: String, right: String): Boolean {
        if (normalized(left).isNotBlank() && normalized(left) == normalized(right)) return true
        val a = artistGroups(left)
        val b = artistGroups(right)
        // A primary-artist substring alone must not silently accept a different guest vocalist.
        return a.isNotEmpty() &&
            a.size == b.size &&
            a.all { x -> b.any { y -> x.intersect(y).isNotEmpty() } } &&
            b.all { y -> a.any { x -> x.intersect(y).isNotEmpty() } }
    }

    fun decide(current: Track, candidates: List<Track>): MatchDecision {
        fun title(t: Track) = recordingTitle(t.title)
        val all = candidates.distinctBy(::identity)
        fun rejected(reason: String) = MatchDecision(null, reason, all.size)
        if (all.isEmpty()) return rejected("没有返回歌曲候选")
        val wanted = title(current)
        val titles = all.filter { wanted.isNotBlank() && wanted == title(it) }
        if (titles.isEmpty()) return rejected("歌名或录音版本不一致")
        val artists = titles.filter { creditsAgree(current.artist, it.artist) }
        if (artists.isEmpty()) return rejected("歌手名称或别名无法确认")
        val eligible = artists.filter {
            current.duration <= 0 || it.duration <= 0 || abs(current.duration - it.duration) <= 5000
        }
        if (eligible.isEmpty()) return rejected("歌曲时长相差超过 5 秒")
        if (eligible.size == 1) return MatchDecision(eligible.single(), "歌名、歌手与时长符合", all.size)
        val album = eligible.filter {
            current.album.isNotBlank() &&
                normalized(withoutAliases(current.album)) == normalized(withoutAliases(it.album))
        }
        if (album.size == 1) return MatchDecision(album.single(), "专辑唯一对应", all.size)
        val recording = album.ifEmpty { eligible }
        if (
            current.duration > 0 &&
                recording.all { it.duration > 0 } &&
                recording.maxOf { it.duration } - recording.minOf { it.duration } <= 2000
        ) {
            val closest = recording.minBy { abs(it.duration - current.duration) }
            return MatchDecision(closest, "相同歌手、版本与近似时长的多专辑发行", all.size)
        }
        return rejected("存在多个不同录音，需确认版本")
    }

    fun automatic(current: Track, candidates: List<Track>): Track? =
        decide(current, candidates).track
}
