package com.shazlka.qiraat.core

import com.shazlka.qiraat.search.QuranSearchNormalizer

/** One-based position. Extra words come before this position or after the last word. */
internal data class RecitationDifference(val position: Int, val expected: String?, val heard: String?)

private data class Word(val text: String, val keys: Set<String>)

private fun words(text: String) = text.split(Regex("[\\s\\p{P}\\p{Z}]+")).mapNotNull { token ->
    val key = QuranSearchNormalizer.canonical(token)
    if (key.none(Char::isLetter)) return@mapNotNull null
    // Dictation can spell out the dagger alef. Keep the original text for corrections.
    val expanded = QuranSearchNormalizer.canonical(token.replace('ٰ', 'ا'))
    Word(token, setOf(key, expanded, QuranSearchNormalizer.imlai(key)))
}

/** Null means no usable comparison. An empty result means the words matched. */
internal fun compareRecitation(reference: String, transcript: String): List<RecitationDifference>? {
    val target = words(reference)
    // Dictation splits the vocative that the Mushaf prints as one word.
    val heard = mutableListOf<Word>()
    for (word in words(transcript)) {
        val previous = heard.lastOrNull()
        if (previous != null && "يا" in previous.keys && "ايها" in word.keys) {
            heard[heard.lastIndex] = Word(previous.text + " " + word.text, setOf("يايها"))
        } else {
            heard.add(word)
        }
    }
    val n = target.size
    val m = heard.size
    if (n !in 1..512 || m !in 1..512) return null

    // Word edit distance keeps later words aligned after an omission or repetition.
    val cost = Array(n + 1) { i -> IntArray(m + 1) { j -> if (j == 0) i else j } }
    for (i in 1..n) for (j in 1..m) {
        val same = target[i - 1].keys.any { it in heard[j - 1].keys }
        cost[i][j] = if (same) cost[i - 1][j - 1]
            else 1 + minOf(cost[i - 1][j - 1], cost[i - 1][j], cost[i][j - 1])
    }
    val result = mutableListOf<RecitationDifference>()
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        when {
            j > 0 && cost[i][j] == cost[i][j - 1] + 1 -> {
                j--
                result.add(RecitationDifference(i + 1, null, heard[j].text))
            }
            i > 0 && cost[i][j] == cost[i - 1][j] + 1 -> {
                i--
                result.add(RecitationDifference(i + 1, target[i].text, null))
            }
            else -> {
                i--
                j--
                if (cost[i + 1][j + 1] != cost[i][j]) {
                    result.add(RecitationDifference(i + 1, target[i].text, heard[j].text))
                }
            }
        }
    }
    return result.asReversed()
}
