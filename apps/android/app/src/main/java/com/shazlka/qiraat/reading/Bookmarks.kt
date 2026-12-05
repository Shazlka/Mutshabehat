package com.shazlka.qiraat.reading

import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.MushafPage

internal const val BOOKMARKS_HINT = "لحفظ فاصل، اضغط مطولاً على رقم الآية في المصحف"

internal enum class BookmarkFilter(val title: String, val type: BookmarkType?) {
    ALL("الكل", null),
    AYAHS("الآيات", BookmarkType.AYAH),
    PAGES("الصفحات", BookmarkType.PAGE),
}

// Fold the two Arabic keyboard digit sets only for numeric lookup. Notes keep their original script.
internal fun bookmarkSearchNumber(query: String): String {
    val digits = query.trim().map { character ->
        when (character) {
            in '٠'..'٩' -> '0' + (character - '٠')
            in '۰'..'۹' -> '0' + (character - '۰')
            else -> character
        }
    }.joinToString("")
    return digits.toLongOrNull()?.toString() ?: "-1"
}

internal enum class BookmarkSwipe { CLOSE, REVEAL, DELETE }

internal fun bookmarkSwipe(distance: Float, actionWidth: Float, rowWidth: Int): BookmarkSwipe = when {
    distance >= maxOf(actionWidth, rowWidth * 0.6f) -> BookmarkSwipe.DELETE
    distance >= actionWidth / 2 -> BookmarkSwipe.REVEAL
    else -> BookmarkSwipe.CLOSE
}

internal fun bookmarkAyahWords(page: MushafPage, bookmark: QuranBookmark) =
    page.lines.asSequence().flatMap { it.words.asSequence() }.filter {
        it.ayahKey.surah == bookmark.surah && it.ayahKey.ayah == bookmark.ayah
    }

internal fun bookmarkPreview(page: MushafPage, bookmark: QuranBookmark): String {
    val words = bookmarkAyahWords(page, bookmark)
        .filter { it.charType == CharType.WORD }
        .take(8)
        .map { it.textUthmani }
        .toList()
    return words.joinToString(" ") + if (words.size == 8) "..." else ""
}
