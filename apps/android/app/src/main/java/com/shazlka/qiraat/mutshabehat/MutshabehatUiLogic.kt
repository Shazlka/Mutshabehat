package com.shazlka.qiraat.mutshabehat

enum class MagazineCardSize { HERO, TALL, COMPACT }

sealed interface MagazineBlock<out T> {
    data class Hero<T>(val item: T) : MagazineBlock<T>
    data class Pair<T>(val first: T, val second: T) : MagazineBlock<T>
    data class Single<T>(val item: T) : MagazineBlock<T>
}

fun <T> buildMagazineBlocks(items: List<T>): List<MagazineBlock<T>> = buildList {
    var index = 0
    var step = 0
    while (index < items.size) {
        if (step % 3 == 0 || index == items.lastIndex) {
            add(MagazineBlock.Hero(items[index]))
            index += 1
        } else if (index + 1 < items.size) {
            add(MagazineBlock.Pair(items[index], items[index + 1]))
            index += 2
        } else {
            add(MagazineBlock.Single(items[index]))
            index += 1
        }
        step += 1
    }
}

fun filterPersonalGroups(
    groups: List<PersonalGroup>,
    favoritesOnly: Boolean,
): List<PersonalGroup> = if (favoritesOnly) groups.filter(PersonalGroup::favorite) else groups

private val magazinePalette = listOf(
    "#0F5132", "#1D4ED8", "#6D28D9", "#C2410C", "#BE123C", "#B45309",
    "#0F766E", "#4D7C0F", "#3730A3", "#831843", "#78350F", "#0284C7",
)

fun magazineColorHex(id: String, customColor: String): String {
    val trimmed = customColor.trim().lowercase()
    if (trimmed.isNotEmpty() && trimmed != "#55b94f" && trimmed != "55b94f") return customColor
    var hash = 14_695_981_039_346_656_037uL
    id.encodeToByteArray().forEach { byte ->
        hash = (hash xor byte.toUByte().toULong()) * 1_099_511_628_211uL
    }
    return magazinePalette[(hash % magazinePalette.size.toULong()).toInt()]
}

/** Builds an edited group without discarding fields that the editor does not change. */
fun mergeGroupEdits(
    original: PersonalGroup?,
    id: String,
    title: String,
    color: String,
    status: String,
    favorite: Boolean,
    completed: Boolean,
    note: String?,
    unote: String?,
    verses: List<PersonalVerse>,
): PersonalGroup = (original ?: PersonalGroup(id = id)).copy(
    id = id,
    title = title,
    color = color,
    status = status,
    favorite = favorite,
    completed = completed,
    note = note,
    unote = unote,
    verses = verses.mapIndexed { index, verse -> verse.withOrderedParts().copy(groupId = id, sortOrder = index) },
)

/** The editor treats list order as the order of the parts; keep `sortOrder` (used for display) in step. */
fun PersonalVerse.withOrderedParts(): PersonalVerse =
    copy(parts = parts.mapIndexed { index, part -> part.copy(sortOrder = index) })

/** Applies [change] to the verse with [id] only, so a late result never lands on a moved or deleted verse. */
fun updateVerse(verses: List<PersonalVerse>, id: String, change: (PersonalVerse) -> PersonalVerse): List<PersonalVerse> =
    verses.map { if (it.id == id) change(it).withOrderedParts() else it }

fun <T> List<T>.swapped(first: Int, second: Int): List<T> {
    if (first !in indices || second !in indices) return this
    return toMutableList().also { it[first] = this[second]; it[second] = this[first] }
}

/** Replaces the parts of two verses with their word-by-word comparison (iOS `AutoColorPickerView`). */
fun autoColorVerses(verses: List<PersonalVerse>, first: Int, second: Int): List<PersonalVerse> {
    if (first == second || first !in verses.indices || second !in verses.indices) return verses
    if (verses[first].text.isBlank() || verses[second].text.isBlank()) return verses
    val (partsA, partsB) = ArabicDiff.autoColorPair(verses[first].text, verses[second].text)
    return verses.mapIndexed { index, verse ->
        when (index) {
            first -> verse.copy(parts = partsA).withOrderedParts()
            second -> verse.copy(parts = partsB).withOrderedParts()
            else -> verse
        }
    }
}

data class LinkerWord(val text: String, val type: String)

private val whitespace = Regex("\\s+")

fun linkerWords(verse: PersonalVerse): List<LinkerWord> = verse.parts.flatMap { part ->
    part.text.split(whitespace).filter(String::isNotEmpty).map { LinkerWord(it, part.type) }
}

/**
 * Rebuilds the parts of the repainted verses, joining neighbours of one kind (iOS `WordLinkerView`).
 * A verse whose words were not repainted keeps its stored parts untouched.
 */
fun applyLinkerWords(verses: List<PersonalVerse>, words: List<List<LinkerWord>>): List<PersonalVerse> =
    verses.mapIndexed { index, verse ->
        val painted = words.getOrNull(index)
        if (painted == null || painted == linkerWords(verse)) return@mapIndexed verse
        val parts = mutableListOf<PersonalPart>()
        painted.forEach { word ->
            val last = parts.lastOrNull()
            if (last != null && last.type == word.type) {
                parts[parts.lastIndex] = last.copy(text = "${last.text} ${word.text}")
            } else {
                parts += PersonalPart(type = word.type, text = word.text, sortOrder = parts.size)
            }
        }
        verse.copy(parts = parts)
    }

/** A new editor verse holding one plain part, as iOS builds the verses picked from the Quran search. */
fun verseFromAyah(surahName: String, ayah: Int, text: String): PersonalVerse =
    PersonalVerse(surah = surahName, ayah = ayah, parts = listOf(PersonalPart(type = "normal", text = text.trim())))

/** Stored verses name their surah; accept the Mushaf's spelling or the search metadata's. */
fun surahNumberFor(name: String, mushafNames: Map<Int, String>, fallbackNames: Map<Int, String>): Int? {
    val wanted = name.trim()
    return mushafNames.entries.firstOrNull { it.value == wanted }?.key
        ?: fallbackNames.entries.firstOrNull { it.value == wanted }?.key
}

private fun luminance(rgb: Int): Double {
    fun channel(shift: Int): Double {
        val c = ((rgb shr shift) and 0xFF) / 255.0
        return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}

fun contrastRatio(first: Int, second: Int): Double {
    val a = luminance(first)
    val b = luminance(second)
    return (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
}

/** iOS `UIColor.readable()`: darken (light) or lighten (dark) a user colour only until it reads as text. */
fun readableArgb(argb: Int, background: Int, dark: Boolean): Int {
    val target = if (dark) 255 else 0
    var color = argb
    var step = 0
    while (contrastRatio(color, background) < 4.5 && step < 20) {
        fun mix(shift: Int): Int {
            val c = (color shr shift) and 0xFF
            return Math.round(c + (target - c) * 0.08f) shl shift
        }
        color = (color and 0xFF000000.toInt()) or mix(16) or mix(8) or mix(0)
        step += 1
    }
    return color
}
