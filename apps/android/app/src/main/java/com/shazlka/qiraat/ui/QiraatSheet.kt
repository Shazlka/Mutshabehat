package com.shazlka.qiraat.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/** The two heights of a SwiftUI sheet (`presentationDetents`). */
enum class SheetDetent { MEDIUM, LARGE }

/** The shape and motion of an iOS sheet. */
object SheetSpec {
    const val CORNER_DP = 12
    const val HANDLE_WIDTH_DP = 36
    const val HANDLE_HEIGHT_DP = 5
    const val LARGE_FRACTION = 0.94f
    const val DURATION_MS = Tokens.STATE_CHANGE_MS

    /** Only a sheet that offers the medium detent rests half open; a large-only sheet opens fully. */
    fun skipsMedium(detents: Set<SheetDetent>): Boolean = SheetDetent.MEDIUM !in detents

    /** A large-only sheet is full height; one with a medium detent takes the height of its content. */
    fun fillsHeight(detents: Set<SheetDetent>): Boolean = detents == setOf(SheetDetent.LARGE)

    fun dimAlpha(dark: Boolean): Float = if (dark) 0.48f else 0.2f
}

/**
 * The shared draggable bottom sheet: iOS corner radius, medium/large detents, drag handle and dim.
 * The slide itself is Material's: its motion scheme is internal in material3 1.4, so iOS's 220 ms cannot be set.
 * System back and a tap on the dim close it (from large, back first drops to medium where there is one);
 * [gesturesEnabled] false turns the drag off, [canDismiss] false keeps the sheet open altogether.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QiraatBottomSheet(
    onDismiss: () -> Unit,
    detents: Set<SheetDetent> = setOf(SheetDetent.LARGE),
    containerColor: Color = MaterialTheme.colorScheme.surface,
    gesturesEnabled: Boolean = true,
    canDismiss: () -> Boolean = { true },
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val mayDismiss by rememberUpdatedState(canDismiss)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = SheetSpec.skipsMedium(detents),
            confirmValueChange = { it != SheetValue.Hidden || mayDismiss() },
        ),
        sheetGesturesEnabled = gesturesEnabled,
        shape = RoundedCornerShape(topStart = SheetSpec.CORNER_DP.dp, topEnd = SheetSpec.CORNER_DP.dp),
        containerColor = containerColor,
        scrimColor = Color.Black.copy(alpha = SheetSpec.dimAlpha(colors.surface.luminance() < 0.5f)),
        dragHandle = {
            BottomSheetDefaults.DragHandle(width = SheetSpec.HANDLE_WIDTH_DP.dp, height = SheetSpec.HANDLE_HEIGHT_DP.dp)
        },
    ) {
        val height = if (SheetSpec.fillsHeight(detents)) Modifier.fillMaxHeight(SheetSpec.LARGE_FRACTION) else Modifier
        Column(Modifier.fillMaxWidth().then(height), content = content)
    }
}
