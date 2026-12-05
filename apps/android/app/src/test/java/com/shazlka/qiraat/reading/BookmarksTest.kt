package com.shazlka.qiraat.reading

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.MushafLine
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.MushafWord
import com.shazlka.qiraat.core.PageMetadata
import org.junit.Assert.assertEquals
import org.junit.Test

class BookmarksTest {
    @Test
    fun filterOptionsMapToBookmarkTypes() {
        assertEquals(listOf("الكل", "الآيات", "الصفحات"), BookmarkFilter.entries.map { it.title })
        assertEquals(listOf(null, BookmarkType.AYAH, BookmarkType.PAGE), BookmarkFilter.entries.map { it.type })
    }

    @Test
    fun numericSearchAcceptsArabicIndicPersianAndWesternDigits() {
        for (query in listOf("42", "٤٢", "۴۲", " ٠4۲\n")) {
            assertEquals("42", bookmarkSearchNumber(query))
        }
        assertEquals("-1", bookmarkSearchNumber("صفحة ٤٢"))
        assertEquals("-1", bookmarkSearchNumber("٤٢%"))
    }

    @Test
    fun trailingSwipeRevealsBeforeItCanDelete() {
        assertEquals(BookmarkSwipe.CLOSE, bookmarkSwipe(35f, 72f, 360))
        assertEquals(BookmarkSwipe.REVEAL, bookmarkSwipe(36f, 72f, 360))
        assertEquals(BookmarkSwipe.REVEAL, bookmarkSwipe(215f, 72f, 360))
        assertEquals(BookmarkSwipe.DELETE, bookmarkSwipe(220f, 72f, 360))
        assertEquals(BookmarkSwipe.REVEAL, bookmarkSwipe(60f, 72f, 70))
    }

    @Test
    fun previewUsesUpToEightWordsAndIgnoresOtherAyahsAndMarkers() {
        val bookmark = QuranBookmark(type = BookmarkType.AYAH, surah = 2, ayah = 255, page = 42)
        val ayah = bookmark.ayahKey
        val nextAyah = AyahKey(2, 256)
        val words = (1..9).map { word(it, ayah, CharType.WORD) }
        val marker = word(10, ayah, CharType.END)
        val neighbor = word(11, nextAyah, CharType.WORD)
        val page = MushafPage(
            42,
            listOf(
                MushafLine(1, words.take(4), null),
                MushafLine(2, words.drop(4) + marker + neighbor, null),
            ),
            PageMetadata(42, ayah, nextAyah, listOf("البقرة"), 3, 5, 1),
        )

        assertEquals("1 2 3 4 5 6 7 8...", bookmarkPreview(page, bookmark))
        assertEquals("11", bookmarkPreview(page, bookmark.copy(type = BookmarkType.PAGE, ayah = 256)))
        assertEquals("", bookmarkPreview(page, bookmark.copy(ayah = 257)))
        assertEquals(words + marker, bookmarkAyahWords(page, bookmark).toList())
    }

    private fun word(index: Int, ayah: AyahKey, kind: CharType) = MushafWord(
        index.toString(), 42, 1, index, ayah, index, kind, "", index.toString(),
    )
}
