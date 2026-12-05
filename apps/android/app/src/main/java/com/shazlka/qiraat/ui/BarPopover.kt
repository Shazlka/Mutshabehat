package com.shazlka.qiraat.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** The shape and motion of a footer menu (iOS `BarGlassMenu`). */
object PopoverSpec {
    const val CORNER_DP = 26
    const val ELEVATION_DP = 16
    const val SHADOW_ALPHA = 0.22f
    const val DURATION_MS = Tokens.STATE_CHANGE_MS
}

/** The shared popover surface: rounded, lifted off the page; the caller draws its own fill inside. */
@Composable
fun BarPopoverSurface(modifier: Modifier = Modifier, border: BorderStroke? = null, content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(PopoverSpec.CORNER_DP.dp)
    Surface(
        modifier = modifier.shadow(
            elevation = PopoverSpec.ELEVATION_DP.dp,
            shape = shape,
            spotColor = Color.Black.copy(alpha = PopoverSpec.SHADOW_ALPHA),
        ),
        shape = shape,
        color = Color.Transparent,
        border = border,
        content = content,
    )
}
