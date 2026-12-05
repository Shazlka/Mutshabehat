package com.shazlka.qiraat

import android.app.Activity
import android.content.Context
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.settings.SettingsPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ScreenAwakeTest {
    @Test
    fun applySetsAndClearsKeepScreenOnFlag() {
        val controller = Robolectric.buildActivity(Activity::class.java).create()
        val window = controller.get().window
        val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON

        ScreenAwake.apply(window, enabled = true)
        assertTrue((window.attributes.flags and flag) != 0)

        ScreenAwake.apply(window, enabled = false)
        assertFalse((window.attributes.flags and flag) != 0)

        ScreenAwake.apply(window, enabled = true)
        assertTrue((window.attributes.flags and flag) != 0)
    }

    @Test
    fun keepScreenAwakeSettingDefaultsTrueAndPersistsChanges() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("screen_awake_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val settings = SettingsPreferences(prefs)
        assertTrue(settings.keepScreenAwake)

        settings.keepScreenAwake = false
        assertFalse(SettingsPreferences(prefs).keepScreenAwake)

        settings.keepScreenAwake = true
        assertTrue(SettingsPreferences(prefs).keepScreenAwake)
    }
}
