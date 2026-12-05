package com.shazlka.qiraat.reader

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.pager.PagerState

/**
 * A turn asked for by the app (index, search, bookmark, card), as the iOS slide pager does it: one page-wide slide from
 * the page on screen however far the target is, and no animation at all with Reduce Motion. A finger drag is the
 * pager's own and always follows the finger.
 */
object PageTurn {
    const val DURATION_MILLIS = 300

    sealed interface Plan {
        data object Stay : Plan
        data class Jump(val target: Int) : Plan
        /** Slide into [target]; [start] is where to stand first so the slide is a single page wide. */
        data class Slide(val start: Int?, val target: Int) : Plan
    }

    fun plan(current: Int, target: Int, reduceMotion: Boolean): Plan = when {
        current == target -> Plan.Stay
        reduceMotion -> Plan.Jump(target)
        target > current + 1 -> Plan.Slide(target - 1, target)
        target < current - 1 -> Plan.Slide(target + 1, target)
        else -> Plan.Slide(null, target)
    }

    /** Android's «Remove animations» sets the animator scale to zero. */
    fun reduceMotion(context: Context): Boolean =
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}

suspend fun PagerState.turnToPage(index: Int, reduceMotion: Boolean) {
    val target = index.coerceIn(0, maxOf(pageCount - 1, 0))
    when (val plan = PageTurn.plan(currentPage, target, reduceMotion)) {
        PageTurn.Plan.Stay -> if (currentPageOffsetFraction != 0f) scrollToPage(target)
        is PageTurn.Plan.Jump -> scrollToPage(plan.target)
        is PageTurn.Plan.Slide -> {
            plan.start?.let { scrollToPage(it) }
            animateScrollToPage(plan.target, animationSpec = tween(PageTurn.DURATION_MILLIS, easing = FastOutSlowInEasing))
        }
    }
}
