package com.shazlka.qiraat.mutshabehat

import com.shazlka.qiraat.reading.ArabicDigits
import kotlin.math.pow
import kotlin.math.roundToInt

/** Pure presentation rules of the Mutashabihat screens, copied from iOS `Sources/Mutshabehat`. Colours are 0xRRGGBB. */

sealed interface MagazineBlock<out T> {
    data class Hero<T>(val item: T) : MagazineBlock<T>
    data class Pair<T>(val first: T, val second: T) : MagazineBlock<T>
}

/** Hero, pair, pair, repeated (`buildMagazineBlocks`); a last item on its own takes the full width. */
fun <T> magazineBlocks(items: List<T>): List<MagazineBlock<T>> = buildList {
    var index = 0
    var step = 0
    while (index < items.size) {
        if (step % 3 == 0 || index == items.lastIndex) add(MagazineBlock.Hero(items[index++]))
        else { add(MagazineBlock.Pair(items[index], items[index + 1])); index += 2 }
        step++
    }
}

val magazinePalette = listOf(
    0x0F5132, 0x1D4ED8, 0x6D28D9, 0xC2410C, 0xBE123C, 0xB45309,
    0x0F766E, 0x4D7C0F, 0x3730A3, 0x831843, 0x78350F, 0x0284C7,
)

private const val DEFAULT_GROUP_RGB = 0x55B94F

/** `MutshabehatMagazineTheme.color` before the contrast adjustment: the picked colour, else a stable one by id. */
fun magazineBaseColor(id: String, custom: String): Int {
    val trimmed = custom.trim().lowercase()
    if (trimmed.isNotEmpty() && trimmed != "#55b94f" && trimmed != "55b94f") return parseHexRgb(trimmed)
    var hash = 14_695_981_039_346_656_037UL
    id.encodeToByteArray().forEach { hash = (hash xor it.toUByte().toULong()) * 1_099_511_628_211UL }
    return magazinePalette[(hash % magazinePalette.size.toULong()).toInt()]
}

private fun parseHexRgb(value: String): Int {
    val hex = value.trim { !it.isLetterOrDigit() }
    val number = hex.toLongOrNull(16) ?: return DEFAULT_GROUP_RGB
    return when (hex.length) {
        3 -> (((number shr 8) * 17 shl 16) or (((number shr 4) and 0xF) * 17 shl 8) or ((number and 0xF) * 17)).toInt()
        6, 8 -> (number and 0xFFFFFF).toInt()
        else -> DEFAULT_GROUP_RGB
    }
}

private fun channels(rgb: Int) = doubleArrayOf(((rgb shr 16) and 0xFF) / 255.0, ((rgb shr 8) and 0xFF) / 255.0, (rgb and 0xFF) / 255.0)

private fun luminance(c: DoubleArray): Double {
    fun linear(v: Double) = if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    return 0.2126 * linear(c[0]) + 0.7152 * linear(c[1]) + 0.0722 * linear(c[2])
}

private fun contrast(a: DoubleArray, b: DoubleArray): Double {
    val first = luminance(a)
    val second = luminance(b)
    return (maxOf(first, second) + 0.05) / (minOf(first, second) + 0.05)
}

fun contrast(a: Int, b: Int): Double = contrast(channels(a), channels(b))

/** iOS `UIColor.readable()`: moved toward black (light) or white (dark) only until it reads 4.5:1 on a card. */
fun readableRgb(rgb: Int, dark: Boolean): Int {
    val background = channels(if (dark) 0x1C1C1E else 0xFFFFFF)
    val target = if (dark) 1.0 else 0.0
    var color = channels(rgb)
    var step = 0
    while (contrast(color, background) < 4.5 && step < 20) {
        color = DoubleArray(3) { color[it] + (target - color[it]) * 0.08 }
        step++
    }
    // Round away from the background so the 8-bit colour keeps the ratio.
    fun byte(v: Double) = (if (step == 0) (v * 255).roundToInt() else if (dark) kotlin.math.ceil(v * 255).toInt() else (v * 255).toInt()).coerceIn(0, 255)
    return (byte(color[0]) shl 16) or (byte(color[1]) shl 8) or byte(color[2])
}

enum class PartUnderline { NONE, SOLID, DASH, DOT }

/** iOS `MutshabehatPartStyle`. A dark background is [darkFill] at 35%. */
enum class PartStyle(
    val title: String,
    val spokenKind: String?,
    val underline: PartUnderline,
    val lightInk: Int,
    val darkInk: Int,
    val lightFill: Int,
    val darkFill: Int,
) {
    SHARED("مشترك", null, PartUnderline.NONE, 0x1D6835, 0x4ADE80, 0xE0FAE4, 0x1D6835),
    DIFF("اختلاف", "اختلاف", PartUnderline.SOLID, 0x8A6000, 0xFACC15, 0xFFF0C5, 0x8A6000),
    DIFF2("اختلاف ٢", "اختلاف ٢", PartUnderline.SOLID, 0x6549A3, 0xC084FC, 0xF3EDFF, 0x6549A3),
    DIFF3("اختلاف ٣", "اختلاف ٣", PartUnderline.SOLID, 0x157171, 0x2DD4BF, 0xDCF9F8, 0x157171),
    ADDITION("زيادة", "زيادة", PartUnderline.DASH, 0x0C60A3, 0x60A5FA, 0xDEF5FF, 0x0C60A3),
    UNIQUE("فريد", "فريد", PartUnderline.DOT, 0xAB413E, 0xF87171, 0xFFE8E4, 0xAB413E),
    BLANK("فراغ", null, PartUnderline.NONE, 0x173485, 0x93C5FD, 0xD8E8FF, 0x173485);

    companion object {
        val legend = listOf(SHARED, DIFF, DIFF2, DIFF3, ADDITION, UNIQUE)

        fun of(type: String): PartStyle? = when (type) {
            "shared" -> SHARED
            "diff", "difference" -> DIFF
            "diff2", "difference2" -> DIFF2
            "diff3", "difference3" -> DIFF3
            "addition", "added" -> ADDITION
            "unique", "removed" -> UNIQUE
            "blank" -> BLANK
            else -> null
        }
    }
}

data class DiffRun(val start: Int, val end: Int, val style: PartStyle)
data class DiffText(val text: String, val runs: List<DiffRun>)

/** The verse as one string; a space is added between two parts only when neither side already has one. */
fun diffText(parts: List<PersonalPart>): DiffText {
    val text = StringBuilder()
    val runs = mutableListOf<DiffRun>()
    parts.forEachIndexed { index, part ->
        val start = text.length
        text.append(part.text)
        PartStyle.of(part.type)?.let { runs += DiffRun(start, text.length, it) }
        val next = parts.getOrNull(index + 1)
        if (next != null && !part.text.endsWith(" ") && !next.text.startsWith(" ")) text.append(' ')
    }
    return DiffText(text.toString(), runs)
}

/** What a screen reader says: each differing part is followed by its kind. */
fun spokenDiff(parts: List<PersonalPart>): String = parts.mapNotNull { part ->
    val text = part.text.trim()
    if (text.isEmpty()) null else PartStyle.of(part.type)?.spokenKind?.let { "$text، $it" } ?: text
}.joinToString(" ")

fun visibleGroups(groups: List<PersonalGroup>, favoritesOnly: Boolean): List<PersonalGroup> =
    if (favoritesOnly) groups.filter { it.favorite } else groups

fun surahLine(group: PersonalGroup): String = group.verses.map { it.surah }.distinct().joinToString(" • ")

fun verseHeading(verse: PersonalVerse): String = "${verse.surah} - آية ${ArabicDigits.formatWhole(verse.ayah.toLong())}"
