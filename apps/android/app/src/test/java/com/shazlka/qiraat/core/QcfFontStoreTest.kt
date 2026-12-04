package com.shazlka.qiraat.core

import android.content.Context
import android.graphics.Typeface
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
class QcfFontStoreTest {

    @Before
    fun setUp() {
        QcfFontStore.resetUthmanicHafsCacheForTest()
    }

    @After
    fun tearDown() {
        QcfFontStore.resetUthmanicHafsCacheForTest()
    }

    @Test
    fun spaceContainingTokenIsSplitWithoutChangingPageGlyphRuns() {
        assertEquals(listOf("\uFC68", " ", "\uFC69"), QcfFontStore.splitToken("\uFC68 \uFC69"))
    }

    @Test
    fun multiPieceTokenDrawOrderIsReversedForRtl() {
        val pieces = QcfFontStore.splitToken("\uFC68 \uFC69")
        assertEquals(listOf("\uFC68", " ", "\uFC69"), pieces)
        // In Arabic RTL reading order, piece[0] is the rightmost glyph and pieces.last() is the leftmost glyph.
        // Left-to-right drawing on Canvas must draw them in reverse visual order.
        val visualOrder = pieces.indices.reversed().map { pieces[it] }
        assertEquals(listOf("\uFC69", " ", "\uFC68"), visualOrder)
    }

    @Test
    fun prewarmNeighbourhoodMatchesIos() {
        assertEquals(1..5, QcfFontStore.neighbourhood(1))
        assertEquals(602..604, QcfFontStore.neighbourhood(604))
    }

    @Test
    fun neighbourhoodRespectsEdgeBoundsAndClampsOutOfRangePages() {
        assertEquals(1..5, QcfFontStore.neighbourhood(1))
        assertEquals(1..6, QcfFontStore.neighbourhood(2))
        assertEquals(1..7, QcfFontStore.neighbourhood(3))
        assertEquals(48..54, QcfFontStore.neighbourhood(50))
        assertEquals(598..604, QcfFontStore.neighbourhood(600))
        assertEquals(601..604, QcfFontStore.neighbourhood(603))
        assertEquals(602..604, QcfFontStore.neighbourhood(604))

        // Out-of-bounds inputs clamp to [1, MUSHAF_PAGE_COUNT]
        assertEquals(1..5, QcfFontStore.neighbourhood(0))
        assertEquals(1..5, QcfFontStore.neighbourhood(-15))
        assertEquals(602..604, QcfFontStore.neighbourhood(605))
        assertEquals(602..604, QcfFontStore.neighbourhood(9999))
    }

    @Test
    fun concurrentCacheHitsLoadEachPageOnceAndReturnSameTypeface() {
        val expectedFont = Typeface.DEFAULT_BOLD
        val loadCount = AtomicInteger(0)
        val store = QcfFontStore(capacity = 12) { page ->
            assertEquals(50, page)
            loadCount.incrementAndGet()
            Thread.sleep(20)
            expectedFont
        }

        val workers = 8
        val startGate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(workers)
        try {
            val futures = (1..workers).map {
                pool.submit(Callable {
                    assertTrue(startGate.await(5, TimeUnit.SECONDS))
                    store.font(50)
                })
            }
            startGate.countDown()
            val results = futures.map { it.get(5, TimeUnit.SECONDS) }

            assertEquals(1, loadCount.get())
            results.forEach { loaded -> assertSame(expectedFont, loaded) }
            assertEquals(listOf(50), store.cachedPages())

            // Subsequent sequential access hits cache without reloading
            assertSame(expectedFont, store.font(50))
            assertEquals(1, loadCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun cacheHitDoesNotBlockWhileAnotherPageLoads() {
        val page50Font = Typeface.DEFAULT
        val page51Font = Typeface.DEFAULT_BOLD
        val page51Started = CountDownLatch(1)
        val allowPage51ToFinish = CountDownLatch(1)

        val store = QcfFontStore(capacity = 12) { page ->
            when (page) {
                50 -> page50Font
                51 -> {
                    page51Started.countDown()
                    assertTrue(allowPage51ToFinish.await(5, TimeUnit.SECONDS))
                    page51Font
                }
                else -> throw RuntimeException("Unexpected page $page")
            }
        }

        // Warm page 50 first
        assertSame(page50Font, store.font(50))

        val pool = Executors.newSingleThreadExecutor()
        try {
            val page51Future = pool.submit(Callable { store.font(51) })
            assertTrue("Expected page 51 loader to begin", page51Started.await(5, TimeUnit.SECONDS))

            // Page 50 is already cached and must return immediately without waiting for page 51's load
            assertSame(page50Font, store.font(50))

            allowPage51ToFinish.countDown()
            assertSame(page51Font, page51Future.get(5, TimeUnit.SECONDS))
            assertEquals(setOf(50, 51), store.cachedPages().toSet())
        } finally {
            allowPage51ToFinish.countDown()
            pool.shutdownNow()
        }
    }

    @Test
    fun lruEvictionPrewarmBoundsAndMissingFontFailureBehavior() {
        val fontsByPage = mapOf(
            1 to Typeface.DEFAULT,
            2 to Typeface.DEFAULT_BOLD,
            3 to Typeface.create(Typeface.DEFAULT, Typeface.ITALIC),
            4 to Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC),
        )
        val loads = AtomicInteger(0)
        val store = QcfFontStore(capacity = 3) { page ->
            loads.incrementAndGet()
            fontsByPage[page] ?: throw RuntimeException("Missing test font for page $page")
        }

        // Prewarm skips out-of-range pages and swallows missing-font errors
        store.prewarm(listOf(-5, 0, 1, 2, 3, 99, 605))
        assertEquals(listOf(1, 2, 3), store.cachedPages())
        assertEquals(4, loads.get()) // 1, 2, 3, and attempted 99

        // Touch page 1 so page 2 becomes the least-recently-used entry
        assertSame(fontsByPage[1], store.font(1))
        assertEquals(4, loads.get())

        // Loading page 4 evicts page 2 while keeping 3, 1, 4
        assertSame(fontsByPage[4], store.font(4))
        assertEquals(listOf(3, 1, 4), store.cachedPages())
        assertFalse(2 in store.cachedPages())

        // Direct font() on a missing page throws Failure.Missing and never caches a fallback
        try {
            store.font(99)
            fail("Expected QcfFontStore.Failure.Missing for page 99")
        } catch (expected: QcfFontStore.Failure.Missing) {
            assertFalse(99 in store.cachedPages())
        }
    }

    @Test
    fun uthmanicHafsTypefaceIsCachedProcessWideAcrossThreadsAndStores() {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        val expected = Typeface.SERIF
        val loadCount = AtomicInteger(0)

        assertNull(QcfFontStore.cachedUthmanicHafsTypeface())
        QcfFontStore.resetUthmanicHafsCacheForTest {
            loadCount.incrementAndGet()
            Thread.sleep(20)
            expected
        }

        val workers = 8
        val startGate = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(workers)
        try {
            val futures = (1..workers).map {
                pool.submit(Callable {
                    assertTrue(startGate.await(5, TimeUnit.SECONDS))
                    QcfFontStore.uthmanicHafsTypeface(assets)
                })
            }
            startGate.countDown()
            val results = futures.map { it.get(5, TimeUnit.SECONDS) }

            assertEquals(1, loadCount.get())
            results.forEach { loaded -> assertSame(expected, loaded) }
            assertSame(expected, QcfFontStore.cachedUthmanicHafsTypeface())

            // Separate QcfFontStore instances share the exact same process-wide typeface
            val storeA = QcfFontStore(assets)
            val storeB = QcfFontStore(assets)
            assertSame(expected, storeA.uthmanicHafsTypeface())
            assertSame(expected, storeB.uthmanicHafsTypeface())
            assertEquals(1, loadCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun uthmanicHafsTypefaceOffMainLoadsOffCallerThreadAndPrewarmPopulatesCache() = runBlocking {
        val assets = ApplicationProvider.getApplicationContext<Context>().assets
        // Verify the bundled asset path exists and is readable
        assets.open(QcfFontStore.UTHMANIC_HAFS_ASSET_PATH).use { stream ->
            assertTrue("Expected bundled uthmanic_hafs.otf to be readable", stream.read() >= 0)
        }

        val expected = Typeface.MONOSPACE
        val loadCount = AtomicInteger(0)
        val loaderThreadName = AtomicReference<String?>(null)
        QcfFontStore.resetUthmanicHafsCacheForTest {
            loadCount.incrementAndGet()
            loaderThreadName.set(Thread.currentThread().name)
            expected
        }

        val callerThreadName = Thread.currentThread().name
        val loaded = QcfFontStore.uthmanicHafsTypefaceOffMain(assets)
        assertSame(expected, loaded)
        assertEquals(1, loadCount.get())
        assertNotNull(loaderThreadName.get())
        assertNotEquals("Expected off-main IO load", callerThreadName, loaderThreadName.get())

        // Second call returns cached typeface without reloading
        assertSame(expected, QcfFontStore.uthmanicHafsTypefaceOffMain(assets))
        assertEquals(1, loadCount.get())

        // Reset and verify prewarm() populates both page cache and process-wide Uthmanic HAFS cache
        loadCount.set(0)
        QcfFontStore.resetUthmanicHafsCacheForTest {
            loadCount.incrementAndGet()
            expected
        }
        val pageFont = Typeface.DEFAULT
        val store = QcfFontStore(capacity = 12, assets = assets) { pageFont }
        store.prewarm(listOf(1))
        assertEquals(listOf(1), store.cachedPages())
        assertSame(expected, QcfFontStore.cachedUthmanicHafsTypeface())
        assertEquals(1, loadCount.get())
    }
}
