package com.example.lyricsflow.core

internal enum class LyricFontFamily { SANS_SERIF, SERIF, MONOSPACE, CURSIVE, CONDENSED, WIDE }

/** A null value explicitly returns to the theme color or removes the gradient stop. */
internal data class LyricColor(val argb: Int?)

internal enum class LyricFinish { PLAIN, GLOW, ECHO }

internal enum class LyricMark { NONE, MARKER, CAPSULE }

internal data class LyricPhraseStyle(
    val family: LyricFontFamily? = null,
    val sizeScale: Float? = null,
    val weight: Int? = null,
    val italic: Boolean? = null,
    val trackingEm: Float? = null,
    val gradient: Boolean? = null,
    val outline: Boolean? = null,
    val underline: Boolean? = null,
    val widthScale: Float? = null,
    val color: LyricColor? = null,
    val gradientEnd: LyricColor? = null,
    val finish: LyricFinish? = null,
    val mark: LyricMark? = null,
) {
    fun overlay(rule: LyricPhraseStyle) = LyricPhraseStyle(
        family = rule.family ?: family,
        sizeScale = rule.sizeScale ?: sizeScale,
        weight = rule.weight ?: weight,
        italic = rule.italic ?: italic,
        trackingEm = rule.trackingEm ?: trackingEm,
        gradient = rule.gradient ?: gradient,
        outline = rule.outline ?: outline,
        underline = rule.underline ?: underline,
        widthScale = rule.widthScale ?: widthScale,
        color = rule.color ?: color,
        gradientEnd = rule.gradientEnd ?: gradientEnd,
        finish = rule.finish ?: finish,
        mark = rule.mark ?: mark,
    )
}

internal enum class LyricPhraseEntrance { FADE, RISE, SLIDE, BLOOM, SWAY, REVEAL, WIPE_UP, SETTLE }

internal enum class LyricMotionEasing { LINEAR, EASE_OUT, EASE_IN_OUT }

internal data class LyricMotionEffect(
    val type: LyricPhraseEntrance,
    val durationMs: Int,
    val strength: Float,
    val easing: LyricMotionEasing,
)

internal enum class LyricMotionAlignment { START, CENTER, END }

internal data class LyricPhraseMotion(
    val start: Int,
    val end: Int,
    val style: LyricPhraseStyle,
    val onEnter: List<LyricMotionEffect>,
    val newRow: Boolean,
)

internal data class LyricLineMotion(
    val alignment: LyricMotionAlignment,
    val phrases: List<LyricPhraseMotion>,
) {
    val entranceDurationMs = phrases.maxOf { phrase -> phrase.onEnter.maxOfOrNull { it.durationMs } ?: 0 }
}

internal data class SongMotionPlan(val lines: Map<Int, LyricLineMotion>)

internal data class SongMotionNotes(val genre: String = "", val background: String = "") {
    companion object {
        const val GENRE_LIMIT = 120
        const val BACKGROUND_LIMIT = 1000
    }
}
