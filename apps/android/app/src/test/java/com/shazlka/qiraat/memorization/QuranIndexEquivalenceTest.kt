package com.shazlka.qiraat.memorization

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.AyahLayoutRow
import com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT
import com.shazlka.qiraat.core.MushafDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * Verifies that [QuranIndex.ayatOnPage] returns the exact same [AyahKey] list (in the exact same
 * order) and first bookmark ayah as `MushafDatabase.ayahLayout().filter { it.page == page }`, so
 * replacing the per-swipe full-table SQLite scan in `ReaderViewModel` preserves behavior identically.
 */
@RunWith(RobolectricTestRunner::class)
class QuranIndexEquivalenceTest {
    private lateinit var mushafDbFile: File
    private lateinit var mushafDb: MushafDatabase
    private lateinit var layout: List<AyahLayoutRow>
    private lateinit var index: QuranIndex

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        mushafDbFile = File(context.cacheDir, "test-mushaf-index-${System.nanoTime()}.sqlite")
        context.assets.open("data/mushaf.sqlite").use { input ->
            mushafDbFile.outputStream().use(input::copyTo)
        }
        mushafDb = MushafDatabase.open(mushafDbFile)
        layout = mushafDb.ayahLayout()
        index = QuranIndex(layout, mushafDb.pageJuzMap())
    }

    @After
    fun tearDown() {
        mushafDb.close()
        mushafDbFile.delete()
    }

    @Test
    fun ayatOnPageMatchesAyahLayoutForBoundaryPages() {
        for (page in listOf(1, 2, 50, 604)) {
            val expected = layout.filter { it.page == page }.map { it.key }
            val actual = index.ayatOnPage(page)

            assertTrue("Expected page $page to have ayahs", expected.isNotEmpty())
            assertEquals("Page $page ayah list mismatch", expected, actual)
            assertEquals(
                "Page $page first bookmark ayah mismatch",
                layout.firstOrNull { it.page == page }?.key,
                actual.firstOrNull(),
            )
        }
    }

    @Test
    fun ayatOnPageMatchesAyahLayoutAcrossAll604PagesAndOutOfRange() {
        val expectedByPage = layout.groupBy { it.page }.mapValues { (_, rows) -> rows.map { it.key } }

        for (page in 1..MUSHAF_PAGE_COUNT) {
            val expected = expectedByPage[page].orEmpty()
            val actual = index.ayatOnPage(page)
            assertEquals("Page $page ayah list mismatch", expected, actual)
            assertEquals("Page $page first ayah mismatch", expected.firstOrNull(), actual.firstOrNull())
        }

        // Out-of-range pages must fall back to AyahKey(1, 1) identically to ayahLayout().firstOrNull()
        for (invalidPage in listOf(0, -1, MUSHAF_PAGE_COUNT + 1)) {
            assertEquals(emptyList<AyahKey>(), index.ayatOnPage(invalidPage))
            assertEquals(
                layout.firstOrNull { it.page == invalidPage }?.key ?: AyahKey(1, 1),
                index.ayatOnPage(invalidPage).firstOrNull() ?: AyahKey(1, 1),
            )
        }
    }

    @Test
    fun pureQuranIndexPreservesRowOrderAcrossMultiSurahPages() {
        val syntheticRows = listOf(
            AyahLayoutRow(AyahKey(112, 1), page = 604, wordCount = 4),
            AyahLayoutRow(AyahKey(112, 4), page = 604, wordCount = 5),
            AyahLayoutRow(AyahKey(113, 1), page = 604, wordCount = 4),
            AyahLayoutRow(AyahKey(114, 1), page = 604, wordCount = 4),
        )
        val syntheticIndex = QuranIndex(syntheticRows, mapOf(604 to 30))

        assertEquals(
            syntheticRows.filter { it.page == 604 }.map { it.key },
            syntheticIndex.ayatOnPage(604),
        )
        assertEquals(AyahKey(112, 1), syntheticIndex.ayatOnPage(604).firstOrNull())
    }
}
