package com.shazlka.qiraat

import android.view.Window
import android.view.WindowManager

/** The «keep screen awake» setting, applied to the window (iOS `configureScreenAwake`). */
object ScreenAwake {
    fun apply(window: Window, enabled: Boolean) {
        if (enabled) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
}
