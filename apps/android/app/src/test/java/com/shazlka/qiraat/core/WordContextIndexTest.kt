package com.shazlka.qiraat.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WordContextIndexTest {
    private fun word(id: String, ayah: Int, token: Int, type: CharType = CharType.WORD) =
        MushafWord(id, 3, 1, token, AyahKey(2, ayah), token, type, "x", id)

    private val words = listOf(
        word("a", 13, 11), word("b", 13, 12), word("c", 13, 13), word("end", 13, 14, CharType.END),
        word("d", 14, 1), word("e", 14, 2),
    )

    private fun linked(id: String, data: QiraatPageData) =
        WordContextIndex.linkedWordIDs(words.first { it.id == id }, data, words)

    @Test fun multiWordVariantLinksItsOtherWords() {
        val data = QiraatPageData(3, variants = listOf(QiraatVariant("v", 2, 13, 12, 13)))
        assertEquals(listOf("c"), linked("b", data))
        assertEquals(listOf("b"), linked("c", data))
        assertEquals(emptyList<String>(), linked("a", data))
    }

    @Test fun crossAyahRulingLinksWordsButNotTheAyahMarker() {
        val data = QiraatPageData(3, rulings = listOf(QiraatRuling("r", surah = 2, ayah = 13, startToken = 13, endToken = 1, endAyah = 14)))
        assertEquals(listOf("d"), linked("c", data))
        assertEquals(listOf("c"), linked("d", data))
    }

    @Test fun overlappingSpansJoinWithoutRepeats() {
        val data = QiraatPageData(
            3,
            variants = listOf(QiraatVariant("v", 2, 13, 11, 12)),
            rulings = listOf(QiraatRuling("r", surah = 2, ayah = 13, startToken = 11, endToken = 13)),
        )
        assertEquals(listOf("b", "c"), linked("a", data))
    }

    @Test fun singleWordAndUnanchoredEntriesLinkNothing() {
        val data = QiraatPageData(
            3,
            variants = listOf(QiraatVariant("v", 2, 13, 12)),
            rulings = listOf(QiraatRuling("r", wordAnchored = false, surah = 2, ayah = 13, startToken = 11, endToken = 13)),
        )
        assertEquals(emptyList<String>(), linked("b", data))
    }
}
