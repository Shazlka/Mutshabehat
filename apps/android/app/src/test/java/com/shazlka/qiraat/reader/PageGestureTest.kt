package com.shazlka.qiraat.reader

import com.shazlka.qiraat.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

private fun word(id: String, page: Int = 2, ayah: Int = 1, token: Int = 1) =
    MushafWord(id, page, 1, token, AyahKey(2, ayah), token, CharType.WORD, "x", id)

class PageGestureTest {
    private val first = word("a")
    private val second = word("b", ayah = 2)

    private fun machine() = PagePressMachine(touchSlop = 8f)

    @Test fun thresholdsMatchIos() {
        assertEquals(450L, GestureThresholds.LONG_PRESS_MILLIS)
        assertEquals(25f, GestureThresholds.CARD_MIN_DISTANCE_DP)
        assertEquals(30f, GestureThresholds.VERSE_SWIPE_DP)
    }

    @Test fun liftBeforeTheHoldIsATap() {
        val press = machine()
        val hit = PressHit(first, first.ayahKey)
        press.down(0f, 0f, hit)
        assertEquals(emptyList<PressEffect>(), press.move(5f, 5f) { hit })
        assertEquals(listOf(PressEffect.Tap(hit)), press.up())
    }

    @Test fun travelBeyondSlopGivesTheTouchToThePager() {
        val press = machine()
        press.down(0f, 0f, PressHit(first, first.ayahKey))
        assertEquals(listOf(PressEffect.ReleaseToPager), press.move(9f, 0f) { PressHit() })
        assertEquals(emptyList<PressEffect>(), press.longPress())
        assertEquals(emptyList<PressEffect>(), press.up())
    }

    @Test fun holdOnAnAyahOpensItsOptionsAndTheLiftDoesNothing() {
        val press = machine()
        press.down(0f, 0f, PressHit(ayah = first.ayahKey))
        assertEquals(listOf(PressEffect.PressHaptic, PressEffect.OpenAyah(first.ayahKey)), press.longPress())
        assertEquals(emptyList<PressEffect>(), press.up())
    }

    @Test fun holdOnNothingSwallowsTheTap() {
        val press = machine()
        press.down(0f, 0f, PressHit())
        assertEquals(emptyList<PressEffect>(), press.longPress())
        assertEquals(emptyList<PressEffect>(), press.up())
    }

    @Test fun holdOnAMarkedWordPeeksAndAStillLiftOpensTheAyah() {
        val press = machine()
        press.down(0f, 0f, PressHit(first, first.ayahKey))
        assertEquals(listOf(PressEffect.PressHaptic, PressEffect.ShowPeek(first)), press.longPress())
        assertEquals(emptyList<PressEffect>(), press.move(40f, 0f) { PressHit(first) })
        assertEquals(listOf(PressEffect.HidePeek, PressEffect.OpenAyah(first.ayahKey)), press.up())
    }

    @Test fun slidingPeeksEachWordWithATickAndTheLiftOnlyCloses() {
        val press = machine()
        press.down(0f, 0f, PressHit(first, first.ayahKey))
        press.longPress()
        assertEquals(listOf(PressEffect.SelectionHaptic, PressEffect.ShowPeek(second)), press.move(50f, 0f) { PressHit(second) })
        assertEquals(listOf(PressEffect.HidePeek), press.move(70f, 0f) { PressHit() })
        press.move(0f, 0f) { PressHit(first) }
        assertEquals(listOf(PressEffect.HidePeek), press.up())
    }

    @Test fun cancelEndsAPeekWithoutOpeningAnything() {
        val press = machine()
        press.down(0f, 0f, PressHit(first, first.ayahKey))
        press.longPress()
        assertEquals(listOf(PressEffect.HidePeek), press.cancel())
        assertEquals(emptyList<PressEffect>(), press.up())
    }

    @Test fun wordCardSwipeRightIsNextAndNeedsAHorizontalDrag() {
        assertEquals(SwipeStep.NEXT, SwipeNavigation.wordCard(31f, 0f))
        assertEquals(SwipeStep.PREVIOUS, SwipeNavigation.wordCard(-31f, 10f))
        assertNull(SwipeNavigation.wordCard(24f, 0f))
        assertNull(SwipeNavigation.wordCard(30f, 0f))
        assertNull(SwipeNavigation.wordCard(60f, 41f))
    }

    @Test fun verseSwipeLeftIsNext() {
        assertEquals(SwipeStep.NEXT, SwipeNavigation.verse(-31f, 0f))
        assertEquals(SwipeStep.PREVIOUS, SwipeNavigation.verse(31f, 0f))
        assertNull(SwipeNavigation.verse(-30f, 0f))
        assertNull(SwipeNavigation.verse(-60f, 45f))
    }

    @Test fun peekSitsAboveTheWordOrBelowItAtTheTopAndStaysOnScreen() {
        assertEquals(125f to 172f, PeekPlacement.position(200f, 300f, 250f, 330f, 200f, 100f, 400f, 800f, 12f, 28f))
        val (x, y) = PeekPlacement.position(380f, 40f, 398f, 70f, 200f, 100f, 400f, 800f, 12f, 28f)
        assertEquals(188f, x)
        assertEquals(98f, y)
    }

    @Test fun longPressEndsAStoredRange() {
        assertEquals(AyahLongPress.Options(AyahKey(2, 3)), AyahLongPress.route(null, AyahKey(2, 3)))
        assertEquals(AyahLongPress.Range(AyahKey(2, 1), AyahKey(2, 3)), AyahLongPress.route(AyahKey(2, 1), AyahKey(2, 3)))
    }

    @Test fun programmaticTurnsSlideOnePageAndJumpWithReduceMotion() {
        assertEquals(PageTurn.Plan.Stay, PageTurn.plan(4, 4, false))
        assertEquals(PageTurn.Plan.Slide(null, 5), PageTurn.plan(4, 5, false))
        assertEquals(PageTurn.Plan.Slide(299, 300), PageTurn.plan(4, 300, false))
        assertEquals(PageTurn.Plan.Slide(5, 4), PageTurn.plan(300, 4, false))
        assertEquals(PageTurn.Plan.Jump(300), PageTurn.plan(4, 300, true))
    }

    private fun variant(id: String, start: Int, end: Int) = QiraatVariant(id = id, surah = 2, ayah = 1, startToken = start, endToken = end)

    @Test fun wordNavigationSkipsRepeatedSpansAndCrossesPages() = runBlocking {
        val span = variant("span", 1, 2)
        val a = WordSelection(word("a", token = 1), QiraatSelection(listOf(span)))
        val b = WordSelection(word("b", token = 2), QiraatSelection(listOf(span)))
        val c = WordSelection(word("c", token = 3), QiraatSelection(listOf(variant("c", 3, 3))))
        val d = WordSelection(word("d", page = 4, ayah = 9), QiraatSelection(listOf(variant("d", 1, 1))))
        val pages = mapOf(2 to listOf(a, b, c), 4 to listOf(d))
        val navigation = QiraatWordNavigation { pages[it].orEmpty() }
        assertEquals(c, navigation.next(a))
        assertEquals(a, navigation.previous(c))
        assertEquals(d, navigation.next(c))
        assertEquals(c, navigation.previous(d))
        assertNull(navigation.previous(a))
        assertNull(navigation.next(d))
        assertEquals(1 to 2, navigation.position(b))
    }
}
