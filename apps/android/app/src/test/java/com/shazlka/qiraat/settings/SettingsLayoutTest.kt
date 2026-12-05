package com.shazlka.qiraat.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsLayoutTest {
    @Test
    fun `row ids and order match iOS settings RDR-080 to RDR-096`() {
        // Not on Android: show-subcategory (RDR-085, no card setting yet), the data-unavailable message (RDR-087, a
        // load failure stops the whole reader), iCloud (088), page turn (090, slide only), iPad landscape (091),
        // developer rows (097, 098).
        assertEquals(
            listOf(
                "account-and-sync",
                "open-reading-statistics", "open-bookmarks-settings", "keep-screen-awake-toggle", "auto-hide-footer-toggle",
                "qiraat-toggle", "open-qiraat-picker", "qiraat-hide-usul-toggle", "open-qiraat-usul-categories",
                "open-theme-settings", "open-surah-banner-settings", "open-language-settings",
                "memo-setting-banner-mark", "memo-setting-ayah-marker",
                "open-privacy-policy", "open-support", "open-acknowledgements",
                "app-version",
            ),
            settingsSections.dropLast(1).flatMap { section -> section.rows.map { it.id } },
        )
    }

    @Test
    fun `section titles match iOS and Android-only rows come last`() {
        assertEquals(
            listOf(null, "قراءة القرآن والختمة", "القراءات العشر", "التفضيلات", "حفظ القرآن", "الخصوصية والدعم", null, "Android"),
            settingsSections.map { it.title(AppLanguage.ARABIC) },
        )
        assertEquals(
            listOf(null, "Quran Reading & Khatma", "Ten Qira'at", "Preferences", "Memorization", "Privacy & Support", null, "Android"),
            settingsSections.map { it.title(AppLanguage.ENGLISH) },
        )
        assertEquals(
            listOf(
                "android-cloud-card", "android-cloud-account", "android-khatma-sync",
                "android-memorization-history", "android-backup", "android-mutshabehat-database", "android-app-info",
            ),
            settingsSections.last().rows.map { it.id },
        )
        assertEquals(SettingsRowId.entries.toList(), settingsSections.flatMap { it.rows }.sortedBy { it.ordinal })
    }

    @Test
    fun `legal links and version format match iOS`() {
        assertEquals("https://mutshabehat-v2.vercel.app/privacy", LegalLinks.privacyPolicy(AppLanguage.ARABIC))
        assertEquals("https://mutshabehat-v2.vercel.app/privacy/en", LegalLinks.privacyPolicy(AppLanguage.ENGLISH))
        assertEquals("https://mutshabehat-v2.vercel.app/support", LegalLinks.support(AppLanguage.ARABIC))
        assertEquals("https://mutshabehat-v2.vercel.app/support/en", LegalLinks.support(AppLanguage.ENGLISH))
        assertEquals("⁦1.0 (12)⁩", LegalLinks.appVersion("1.0", 12))
    }

    @Test
    fun `theme order is iOS then the Android-only sepia`() {
        assertEquals(
            listOf("system", "light", "dark", "whitePage", "blackPage", "sepia"),
            settingsThemeOrder.map { it.code },
        )
    }
}
