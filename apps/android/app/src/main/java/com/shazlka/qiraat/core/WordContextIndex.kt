package com.shazlka.qiraat.core

/**
 * The linked-words pass of iOS `WordContextIndex`: the other words of a page that a verified multi-word span
 * (ruling or variant) ties to one word. Marks are not cached here; [QiraatStore] already keeps the page data.
 */
object WordContextIndex {
    fun linkedWordIDs(word: MushafWord, data: QiraatPageData, pageWords: List<MushafWord>): List<String> {
        if (word.charType != CharType.WORD) return emptyList()
        val words = pageWords.filter { it.charType == CharType.WORD }
        val linked = LinkedHashSet<String>()
        fun link(span: List<MushafWord>) {
            if (span.any { it.id == word.id }) span.forEach { linked.add(it.id) }
        }
        data.rulings.filter { it.wordAnchored && (it.endToken > it.startToken || (it.endAyah ?: it.ayah) > it.ayah) }
            .forEach { ruling -> link(words.filter { ruling.touches(it.ayahKey.surah, it.ayahKey.ayah, it.indexInAyah) }) }
        data.variants.filter { it.endToken > it.startToken }.forEach { variant ->
            link(words.filter {
                it.ayahKey.surah == variant.surah && it.ayahKey.ayah == variant.ayah &&
                    it.indexInAyah in variant.startToken..variant.endToken
            })
        }
        linked.remove(word.id)
        return linked.toList()
    }
}
