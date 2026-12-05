package com.shazlka.qiraat.reader

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.LaidOutLineContent
import com.shazlka.qiraat.core.MushafWord
import com.shazlka.qiraat.core.PageLayout
import com.shazlka.qiraat.core.WordBox
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Gesture numbers taken from the iOS reader (`PageController`, `QiraatSheet`, `MutoonView`); pt there, dp here. */
object GestureThresholds {
    const val LONG_PRESS_MILLIS = 450L
    /** Word card: the drag is recognised from this distance and changes the word past [CARD_SWIPE_DP]. */
    const val CARD_MIN_DISTANCE_DP = 25f
    const val CARD_SWIPE_DP = 30f
    const val VERSE_SWIPE_DP = 30f
    const val HORIZONTAL_DOMINANCE = 1.5f
}

/** What lies under the finger. [marked] is non-null only for a Qiraat-marked word while the layer is on. */
data class PressHit(val marked: MushafWord? = null, val ayah: AyahKey? = null)

sealed interface PressEffect {
    data class Tap(val hit: PressHit) : PressEffect
    /** The finger started to travel: the pager (or the system) owns the rest of the touch. */
    data object ReleaseToPager : PressEffect
    /** A firm tick: a long press took effect. */
    data object PressHaptic : PressEffect
    /** A light tick: the held finger reached another marked word. */
    data object SelectionHaptic : PressEffect
    data class ShowPeek(val word: MushafWord) : PressEffect
    data object HidePeek : PressEffect
    data class OpenAyah(val ayah: AyahKey) : PressEffect
}

/**
 * One finger on the page, as iOS reads it: a tap; or a 450 ms hold that either opens the ayah's options or, when it
 * began on a marked word, turns into a peek that follows the finger. Lifting without leaving the first word opens that
 * ayah's options; after sliding away, lifting only ends the peek. The caller owns the clock.
 */
class PagePressMachine(private val touchSlop: Float) {
    private sealed interface State {
        data object Idle : State
        data class Pressing(val x: Float, val y: Float, val hit: PressHit) : State
        data class Scrubbing(val start: MushafWord, val currentId: String?, val movedOff: Boolean) : State
        /** The touch is used up (released to the pager, or a hold already acted). */
        data object Spent : State
    }

    private var state: State = State.Idle

    val isAwaitingLongPress: Boolean get() = state is State.Pressing
    val isScrubbing: Boolean get() = state is State.Scrubbing

    fun down(x: Float, y: Float, hit: PressHit) {
        state = State.Pressing(x, y, hit)
    }

    /** [hitAt] is asked only while peeking. */
    fun move(x: Float, y: Float, hitAt: () -> PressHit): List<PressEffect> = when (val current = state) {
        is State.Pressing ->
            if (abs(x - current.x) > touchSlop || abs(y - current.y) > touchSlop) {
                state = State.Spent
                listOf(PressEffect.ReleaseToPager)
            } else emptyList()
        is State.Scrubbing -> {
            val word = hitAt().marked
            if (word?.id == current.currentId) emptyList()
            else {
                state = current.copy(currentId = word?.id, movedOff = current.movedOff || word?.id != current.start.id)
                if (word == null) listOf(PressEffect.HidePeek)
                else listOf(PressEffect.SelectionHaptic, PressEffect.ShowPeek(word))
            }
        }
        else -> emptyList()
    }

    fun longPress(): List<PressEffect> {
        val current = state as? State.Pressing ?: return emptyList()
        val word = current.hit.marked
        if (word != null) {
            state = State.Scrubbing(word, word.id, movedOff = false)
            return listOf(PressEffect.PressHaptic, PressEffect.ShowPeek(word))
        }
        state = State.Spent
        val ayah = current.hit.ayah ?: return emptyList()
        return listOf(PressEffect.PressHaptic, PressEffect.OpenAyah(ayah))
    }

    fun up(): List<PressEffect> {
        val current = state
        state = State.Idle
        return when (current) {
            is State.Pressing -> listOf(PressEffect.Tap(current.hit))
            is State.Scrubbing ->
                if (current.movedOff) listOf(PressEffect.HidePeek)
                else listOf(PressEffect.HidePeek, PressEffect.OpenAyah(current.start.ayahKey))
            else -> emptyList()
        }
    }

    fun cancel(): List<PressEffect> {
        val current = state
        state = State.Idle
        return if (current is State.Scrubbing) listOf(PressEffect.HidePeek) else emptyList()
    }
}

/** The iOS page view's hit tests (`markedWord(at:)`, `ayahKey(at:)`). */
object PageHitTest {
    private const val MARKED_SLOP_EM = 0.2f
    private const val END_SLOP_EM = 0.45f

    private fun boxes(layout: PageLayout): List<WordBox> =
        layout.lines.flatMap { (it.content as? LaidOutLineContent.Words)?.boxes.orEmpty() }

    private fun WordBox.contains(x: Float, y: Float, slop: Float) =
        x >= frame.left - slop && x <= frame.right + slop && y >= frame.top - slop && y <= frame.bottom + slop

    fun markedWord(layout: PageLayout, x: Float, y: Float, isMarked: (MushafWord) -> Boolean): MushafWord? {
        val slop = layout.fontSize * MARKED_SLOP_EM
        return boxes(layout).firstOrNull { it.contains(x, y, slop) && isMarked(it.word) }?.word
    }

    /** The ayah end marker first, then a word box, then the nearest word of the line; headers and basmala answer nothing. */
    fun ayahKey(layout: PageLayout, x: Float, y: Float): AyahKey? {
        val slop = layout.fontSize * END_SLOP_EM
        val all = boxes(layout)
        all.firstOrNull { it.word.charType == CharType.END && it.contains(x, y, slop) }?.let { return it.word.ayahKey }
        all.firstOrNull { it.contains(x, y, slop * 0.3f) }?.let { return it.word.ayahKey }
        val line = layout.lines.firstOrNull { y >= it.rect.top && y < it.rect.bottom } ?: return null
        val inLine = (line.content as? LaidOutLineContent.Words)?.boxes ?: return null
        return inLine.minByOrNull {
            if (x < it.frame.left) it.frame.left - x else if (x > it.frame.right) x - it.frame.right else 0f
        }?.word?.ayahKey
    }

    fun frameOf(layout: PageLayout, wordId: String) = boxes(layout).firstOrNull { it.word.id == wordId }?.frame
}

enum class SwipeStep { PREVIOUS, NEXT }

/** Finished horizontal drags, in dp; positive [dx] is a finger moving right on the screen. */
object SwipeNavigation {
    private fun isHorizontal(dx: Float, dy: Float) = abs(dx) > abs(dy) * GestureThresholds.HORIZONTAL_DOMINANCE

    /** Word card: finger right is the next marked word, like turning a page of a right-to-left book. */
    fun wordCard(dx: Float, dy: Float): SwipeStep? = when {
        abs(dx) < GestureThresholds.CARD_MIN_DISTANCE_DP || !isHorizontal(dx, dy) -> null
        dx > GestureThresholds.CARD_SWIPE_DP -> SwipeStep.NEXT
        dx < -GestureThresholds.CARD_SWIPE_DP -> SwipeStep.PREVIOUS
        else -> null
    }

    /** Mutoon verse: as iOS, dragging left advances. */
    fun verse(dx: Float, dy: Float): SwipeStep? = when {
        !isHorizontal(dx, dy) -> null
        dx < -GestureThresholds.VERSE_SWIPE_DP -> SwipeStep.NEXT
        dx > GestureThresholds.VERSE_SWIPE_DP -> SwipeStep.PREVIOUS
        else -> null
    }
}

/** Where the peek bubble goes: above the word and clear of the finger, below it when the top has no room. */
object PeekPlacement {
    const val MARGIN_DP = 12f
    const val GAP_DP = 28f
    const val MAX_WIDTH_DP = 320f

    fun position(
        wordLeft: Float, wordTop: Float, wordRight: Float, wordBottom: Float,
        width: Float, height: Float, containerWidth: Float, containerHeight: Float,
        margin: Float, gap: Float,
    ): Pair<Float, Float> {
        var y = wordTop - gap - height
        if (y < margin) y = wordBottom + gap
        y = min(max(y, margin), max(margin, containerHeight - height - margin))
        val x = min(max((wordLeft + wordRight) / 2f - width / 2f, margin), max(margin, containerWidth - width - margin))
        return x to y
    }
}
