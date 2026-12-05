package com.shazlka.qiraat.reader

/** The seven horizontal fallbacks in iOS ReaderTopBar.ViewThatFits order. */
internal enum class ReaderHeaderVariant(
    val showsKhatmaPercent: Boolean,
    val memorizationForm: MemorizationMarkForm,
    val stacksSection: Boolean,
    val usesLargeTextCap: Boolean = false,
    val tight: Boolean = false,
) {
    FULL(true, MemorizationMarkForm.FULL, false),
    LABELED(true, MemorizationMarkForm.LABELED, false),
    STACKED(true, MemorizationMarkForm.LABELED, true),
    RING_ONLY(false, MemorizationMarkForm.LABELED, true),
    MINIMAL(false, MemorizationMarkForm.MINIMAL, true),
    LARGE_CAP(false, MemorizationMarkForm.MINIMAL, true, usesLargeTextCap = true),
    TIGHT(false, MemorizationMarkForm.MINIMAL, true, usesLargeTextCap = true, tight = true),
}

internal enum class MemorizationMarkForm { FULL, LABELED, MINIMAL }

internal const val IOS_XXX_LARGE_FONT_SCALE_CAP = 1.35f
internal const val IOS_LARGE_FONT_SCALE_CAP = 1.0f
private const val MIN_TITLE_RESERVE_DP = 56f
private const val MAX_TITLE_RESERVE_DP = 80f

internal fun cappedReaderFontScale(fontScale: Float, largeOnly: Boolean = false): Float {
    val cap = if (largeOnly) IOS_LARGE_FONT_SCALE_CAP else IOS_XXX_LARGE_FONT_SCALE_CAP
    return fontScale.coerceAtLeast(1f).coerceAtMost(cap)
}

/**
 * Mirrors the iOS adaptive ladder using conservative width budgets. The selected row still uses weighted,
 * bounded children, so this chooser controls detail rather than relying on clipping as a fallback.
 */
internal fun readerHeaderVariant(
    widthDp: Float,
    fontScale: Float,
    surahTitleLength: Int,
    hasMemorizationMark: Boolean,
    hasQiraatFilter: Boolean,
): ReaderHeaderVariant {
    val scale = cappedReaderFontScale(fontScale)
    // Widths measured on 384 dp and 411 dp phones. The title shrinks or wraps, so it reserves a readable minimum.
    fun titleReserve(textScale: Float) = (surahTitleLength * 8.5f * textScale).coerceIn(MIN_TITLE_RESERVE_DP, MAX_TITLE_RESERVE_DP)
    val fixed = 114f + titleReserve(scale) // outer padding, gaps, page number, bookmark, surah title
    val filter = if (hasQiraatFilter) 80f * scale else 0f
    val markFull = if (hasMemorizationMark) 80f * scale else 0f
    val markLabeled = if (hasMemorizationMark) 58f * scale else 0f
    val markMinimal = if (hasMemorizationMark) 48f * scale else 0f

    val budgets = listOf(
        ReaderHeaderVariant.FULL to fixed + filter + markFull + 72f + 112f,
        ReaderHeaderVariant.LABELED to fixed + filter + markLabeled + 72f + 112f,
        ReaderHeaderVariant.STACKED to fixed + filter + markLabeled + 72f + 58f,
        ReaderHeaderVariant.RING_ONLY to fixed + filter + markLabeled + 48f + 58f,
        ReaderHeaderVariant.MINIMAL to fixed + filter + markMinimal + 48f + 58f * scale,
        // Same row drawn at the smaller text cap, so every text budget is taken at scale 1.
        ReaderHeaderVariant.LARGE_CAP to 114f + titleReserve(1f) + filter / scale + markMinimal / scale + 48f + 58f,
    )
    return budgets.firstOrNull { (_, required) -> required <= widthDp }?.first ?: ReaderHeaderVariant.TIGHT
}

internal fun rubSweepAngle(quarter: Int): Float = (quarter.coerceIn(0, 4) / 4f) * 360f

internal fun khatmaSweepAngle(fraction: Double): Float {
    return maxOf(360f * fraction.coerceIn(0.0, 1.0).toFloat(), 5.4f)
}
