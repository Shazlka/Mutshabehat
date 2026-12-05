package com.shazlka.qiraat.reader

import com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.QiraatFilter
import com.shazlka.qiraat.core.QiraatMarks

/**
 * Previous / next marked word for the word card (iOS `QiraatNavResolver`): Quran reading order, words that only repeat a
 * multi-word reading are skipped, and the search goes on into up to five neighbouring pages. No wraparound.
 * [markedWords] gives one page's marked words in reading order; it is asked once per page.
 */
class QiraatWordNavigation(private val markedWords: suspend (page: Int) -> List<WordSelection>) {
    private val cache = mutableMapOf<Int, List<WordSelection>>()

    private suspend fun page(number: Int) = cache[number] ?: markedWords(number).also { cache[number] = it }

    suspend fun next(current: WordSelection): WordSelection? {
        val words = page(current.word.page)
        val index = words.indexOfFirst { it.word.id == current.word.id }
        if (index < 0) return words.firstOrNull { !comesBefore(it, current) }
        words.drop(index + 1).firstOrNull { !isSameSpan(current, it) }?.let { return it }
        for (number in current.word.page + 1..minOf(MUSHAF_PAGE_COUNT, current.word.page + SEARCH_PAGES)) {
            page(number).firstOrNull()?.let { return it }
        }
        return null
    }

    suspend fun previous(current: WordSelection): WordSelection? {
        val words = page(current.word.page)
        val index = words.indexOfFirst { it.word.id == current.word.id }
        if (index < 0) return words.lastOrNull { comesBefore(it, current) }
        var candidate = index - 1
        while (candidate >= 0) {
            if (candidate > 0 && isSameSpan(words[candidate - 1], words[candidate])) candidate-- else return words[candidate]
        }
        for (number in current.word.page - 1 downTo maxOf(1, current.word.page - SEARCH_PAGES)) {
            page(number).lastOrNull()?.let { return it }
        }
        return null
    }

    /** The position of [current] among its page's logical words, 1-based, and their count. */
    suspend fun position(current: WordSelection): Pair<Int?, Int> {
        val words = page(current.word.page)
        val logical = mutableListOf<MutableList<WordSelection>>()
        for (word in words) {
            val last = logical.lastOrNull()
            if (last != null && isSameSpan(last.last(), word)) last.add(word) else logical.add(mutableListOf(word))
        }
        val index = logical.indexOfFirst { group -> group.any { it.word.id == current.word.id } }
        return (if (index < 0) null else index + 1) to logical.size
    }

    companion object {
        private const val SEARCH_PAGES = 5

        private val order = compareBy<WordSelection>(
            { it.word.ayahKey.surah }, { it.word.ayahKey.ayah }, { it.word.indexInAyah },
            { it.word.page }, { it.word.line }, { it.word.indexInLine },
        )

        private fun comesBefore(a: WordSelection, b: WordSelection) = order.compare(a, b) < 0

        fun isSameSpan(a: WordSelection, b: WordSelection): Boolean {
            if (a.word.ayahKey != b.word.ayahKey) return false
            val shared = a.selection.variants.any { it.endToken > it.startToken && it in b.selection.variants } ||
                a.selection.rulings.any { it.endToken > it.startToken && it in b.selection.rulings }
            return shared && b.selection.variants.all { it in a.selection.variants } &&
                b.selection.rulings.all { it in a.selection.rulings }
        }

        fun markedWords(page: MushafPage, marks: QiraatMarks, filter: QiraatFilter): List<WordSelection> =
            page.lines.flatMap { it.words }
                .distinctBy { it.id }
                .mapNotNull { word ->
                    if (marks.wordMarks(word, filter) == null) return@mapNotNull null
                    marks.selection(word.ayahKey.surah, word.ayahKey.ayah, word.indexInAyah, filter)
                        ?.let { WordSelection(word, it) }
                }
                .sortedWith(order)
    }
}
