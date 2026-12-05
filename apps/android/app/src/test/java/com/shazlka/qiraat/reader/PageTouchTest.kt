package com.shazlka.qiraat.reader

import android.content.Context
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.MushafDatabase
import com.shazlka.qiraat.core.MushafWord
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.memorization.MemorizationStore
import com.shazlka.qiraat.memorization.QuranIndex
import com.shazlka.qiraat.memorization.SQLiteMemorizationDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.io.File
import java.time.Duration

/** Real touch events on the page view, and the ayah sheet's changes against a real memorization database. */
@RunWith(RobolectricTestRunner::class)
class PageTouchTest {
    private val ayah = AyahKey(2, 3)
    private val marked = MushafWord("w", 2, 1, 1, ayah, 1, CharType.WORD, "x", "w")
    private val events = mutableListOf<String>()
    private val intercept = mutableListOf<Boolean>()
    private lateinit var view: MushafPageCanvas
    private var slop = 0

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val parent = object : FrameLayout(activity) {
            override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {
                intercept.add(disallow)
                super.requestDisallowInterceptTouchEvent(disallow)
            }
        }
        view = MushafPageCanvas(activity)
        parent.addView(view, 400, 800)
        activity.setContentView(parent)
        shadowOf(Looper.getMainLooper()).idle()
        slop = ViewConfiguration.get(activity).scaledTouchSlop
        // Left half: the marked word. Right half: plain ayah text.
        view.hitTestOverride = { x, _ -> PressHit(if (x < 200) marked else null, ayah) }
        view.onPageTap = { events.add("page") }
        view.onWordTap = { events.add("word") }
        view.onAyahOptions = { events.add("ayah $it") }
        view.onPeek = { word, _ -> events.add("peek ${word?.id}") }
    }

    private fun touch(action: Int, x: Float, y: Float = 100f) {
        val event = MotionEvent.obtain(0, 0, action, x, y, 0)
        view.dispatchTouchEvent(event)
        event.recycle()
    }

    private fun hold(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))

    @Test
    fun tapsOpenTheMarkedWordOrToggleTheChrome() {
        touch(MotionEvent.ACTION_DOWN, 100f); touch(MotionEvent.ACTION_UP, 100f)
        touch(MotionEvent.ACTION_DOWN, 300f); touch(MotionEvent.ACTION_UP, 300f)
        hold(1_000)
        assertEquals(listOf("word", "page"), events)
    }

    @Test
    fun holdOpensTheAyahAt450Milliseconds() {
        touch(MotionEvent.ACTION_DOWN, 300f)
        hold(449)
        assertEquals(emptyList<String>(), events)
        hold(1)
        touch(MotionEvent.ACTION_UP, 300f)
        assertEquals(listOf("ayah 2:3"), events)
    }

    @Test
    fun aSwipeIsReleasedToThePagerWithoutTapOrHold() {
        touch(MotionEvent.ACTION_DOWN, 300f)
        touch(MotionEvent.ACTION_MOVE, 300f + slop + 5)
        hold(1_000)
        touch(MotionEvent.ACTION_UP, 300f + slop + 5)
        assertEquals(emptyList<String>(), events)
        assertEquals(false, intercept.last())
    }

    @Test
    fun slidingAHeldWordKeepsTheTouchFromThePager() {
        touch(MotionEvent.ACTION_DOWN, 100f)
        hold(450)
        touch(MotionEvent.ACTION_MOVE, 300f)
        touch(MotionEvent.ACTION_UP, 300f)
        // Sliding off the marked word hides the bubble; the lift ends the peek and opens nothing.
        assertEquals(listOf("peek w", "peek null", "peek null"), events)
        assertEquals(listOf(true), intercept)
    }

    @Test
    fun aCancelFromTheSystemStopsTheHold() {
        touch(MotionEvent.ACTION_DOWN, 300f)
        touch(MotionEvent.ACTION_CANCEL, 300f)
        hold(1_000)
        assertEquals(emptyList<String>(), events)
    }

    @Test
    fun ayahSheetChangesOnlyWhatWasAskedAndCanBeUndone() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val memoFile = File(context.cacheDir, "ayah-actions-${System.nanoTime()}.sqlite")
        val mushafFile = File(context.cacheDir, "ayah-actions-mushaf-${System.nanoTime()}.sqlite")
        context.assets.open("data/mushaf.sqlite").use { input -> mushafFile.outputStream().use(input::copyTo) }
        val memo = SQLiteMemorizationDatabase.open(memoFile)
        val mushaf = MushafDatabase.open(mushafFile)
        try {
            val store = MemorizationStore(memo, QuranIndex.load(mushaf))
            val plan = AyahMemorizationActions.statusPlan(store, ayah, "x", MemorizationStatus.MASTERED)
            assertNotNull(plan)
            store.apply(plan!!)
            assertNull(AyahMemorizationActions.statusPlan(store, ayah, "x", MemorizationStatus.MASTERED))

            val learning = store.apply(AyahMemorizationActions.learningPlan(store, ayah, "x", true)!!)
            assertEquals(MemorizationStatus.MASTERED, store.status(ayah))
            assertEquals(true, store.record(ayah)?.isCurrentlyLearning)
            store.undo(learning.batch.id)
            assertEquals(false, store.record(ayah)?.isCurrentlyLearning)
            assertEquals(MemorizationStatus.MASTERED, store.status(ayah))
            assertEquals(1, store.allRecords.size)
        } finally {
            memo.close(); mushaf.close(); memoFile.delete(); mushafFile.delete()
        }
    }
}
