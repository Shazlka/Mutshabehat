package com.shazlka.qiraat.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/**
 * Watches for a horizontal drag on top of scrolling and tappable content. It takes the touch only once the finger has
 * clearly gone sideways; a vertical drag is left to the scroll view and the sheet. [onSwipe] gets the travel in dp.
 */
@Composable
fun Modifier.horizontalSwipe(onSwipe: (dx: Float, dy: Float) -> Unit): Modifier {
    val latest by rememberUpdatedState(onSwipe)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var locked = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) break
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                val travel = change.position - down.position
                if (!locked && travel.getDistance() > viewConfiguration.touchSlop) {
                    if (abs(travel.x) <= abs(travel.y) * GestureThresholds.HORIZONTAL_DOMINANCE) break
                    locked = true
                }
                if (locked) change.consume()
                if (!change.pressed) {
                    if (locked) latest(travel.x.toDp().value, travel.y.toDp().value)
                    break
                }
            }
        }
    }
}
