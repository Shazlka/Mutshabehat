package com.shazlka.qiraat.settings

/** Arabic or English text, picked by the app language exactly as iOS Settings does. */
internal fun AppLanguage.pick(ar: String, en: String): String = if (this == AppLanguage.ENGLISH) en else ar

/** One Settings row. `id` equals the iOS accessibility identifier; `android-*` ids exist only on Android. */
internal enum class SettingsRowId(val id: String) {
    ACCOUNT("account-and-sync"),
    READING_STATISTICS("open-reading-statistics"),
    BOOKMARKS("open-bookmarks-settings"),
    KEEP_SCREEN_AWAKE("keep-screen-awake-toggle"),
    AUTO_HIDE_FOOTER("auto-hide-footer-toggle"),
    QIRAAT_TOGGLE("qiraat-toggle"),
    QIRAAT_PICKER("open-qiraat-picker"),
    QIRAAT_HIDE_USUL("qiraat-hide-usul-toggle"),
    QIRAAT_SHOW_SUBCATEGORY("qiraat-show-subcategory-toggle"),
    QIRAAT_USUL_CATEGORIES("open-qiraat-usul-categories"),
    THEME("open-theme-settings"),
    SURAH_BANNER("open-surah-banner-settings"),
    LANGUAGE("open-language-settings"),
    MEMO_BANNER_MARK("memo-setting-banner-mark"),
    MEMO_AYAH_MARKER("memo-setting-ayah-marker"),
    PRIVACY_POLICY("open-privacy-policy"),
    SUPPORT("open-support"),
    ACKNOWLEDGEMENTS("open-acknowledgements"),
    APP_VERSION("app-version"),
    ANDROID_CLOUD_CARD("android-cloud-card"),
    ANDROID_CLOUD_ACCOUNT("android-cloud-account"),
    ANDROID_KHATMA_SYNC("android-khatma-sync"),
    ANDROID_MEMORIZATION_HISTORY("android-memorization-history"),
    ANDROID_BACKUP("android-backup"),
    ANDROID_MUTSHABEHAT_DATABASE("android-mutshabehat-database"),
    ANDROID_APP_INFO("android-app-info"),
}

internal data class SettingsSection(val titleAr: String?, val titleEn: String?, val rows: List<SettingsRowId>) {
    fun title(language: AppLanguage): String? = titleAr?.let { language.pick(it, titleEn ?: it) }
}

/** Sections in iOS `SettingsView` order (RDR-080..096), followed by the Android-only rows. */
internal val settingsSections: List<SettingsSection> = listOf(
    SettingsSection(null, null, listOf(SettingsRowId.ACCOUNT)),
    SettingsSection(
        "قراءة القرآن والختمة", "Quran Reading & Khatma",
        listOf(
            SettingsRowId.READING_STATISTICS,
            SettingsRowId.BOOKMARKS,
            SettingsRowId.KEEP_SCREEN_AWAKE,
            SettingsRowId.AUTO_HIDE_FOOTER,
        ),
    ),
    SettingsSection(
        "القراءات العشر", "Ten Qira'at",
        listOf(
            SettingsRowId.QIRAAT_TOGGLE,
            SettingsRowId.QIRAAT_PICKER,
            SettingsRowId.QIRAAT_HIDE_USUL,
            SettingsRowId.QIRAAT_SHOW_SUBCATEGORY,
            SettingsRowId.QIRAAT_USUL_CATEGORIES,
        ),
    ),
    SettingsSection(
        "التفضيلات", "Preferences",
        listOf(SettingsRowId.THEME, SettingsRowId.SURAH_BANNER, SettingsRowId.LANGUAGE),
    ),
    SettingsSection(
        "حفظ القرآن", "Memorization",
        listOf(SettingsRowId.MEMO_BANNER_MARK, SettingsRowId.MEMO_AYAH_MARKER),
    ),
    SettingsSection(
        "الخصوصية والدعم", "Privacy & Support",
        listOf(SettingsRowId.PRIVACY_POLICY, SettingsRowId.SUPPORT, SettingsRowId.ACKNOWLEDGEMENTS),
    ),
    SettingsSection(null, null, listOf(SettingsRowId.APP_VERSION)),
    SettingsSection(
        "Android", "Android",
        listOf(
            SettingsRowId.ANDROID_CLOUD_CARD,
            SettingsRowId.ANDROID_CLOUD_ACCOUNT,
            SettingsRowId.ANDROID_KHATMA_SYNC,
            SettingsRowId.ANDROID_MEMORIZATION_HISTORY,
            SettingsRowId.ANDROID_BACKUP,
            SettingsRowId.ANDROID_MUTSHABEHAT_DATABASE,
            SettingsRowId.ANDROID_APP_INFO,
        ),
    ),
)

/** The same web pages as iOS `LegalLinks`. */
internal object LegalLinks {
    fun privacyPolicy(language: AppLanguage): String =
        language.pick("https://mutshabehat-v2.vercel.app/privacy", "https://mutshabehat-v2.vercel.app/privacy/en")

    fun support(language: AppLanguage): String =
        language.pick("https://mutshabehat-v2.vercel.app/support", "https://mutshabehat-v2.vercel.app/support/en")

    /** "1.0 (12)" inside a left-to-right isolate so the parentheses stay put in an Arabic layout. */
    fun appVersion(name: String, code: Int): String = "⁦$name ($code)⁩"
}

/** Theme names as iOS shows them; sepia exists only on Android and keeps its own names. */
internal fun MushafAppearance.settingsTitle(language: AppLanguage): String = when (this) {
    MushafAppearance.SYSTEM -> language.pick("تلقائي", "Automatic")
    MushafAppearance.WHITE_PAGE -> language.pick("صفحة بيضاء", "White page")
    MushafAppearance.BLACK_PAGE -> language.pick("صفحة سوداء", "Black page")
    else -> language.pick(titleAr, titleEn)
}

/** iOS theme order, then the Android-only sepia. */
internal val settingsThemeOrder: List<MushafAppearance> = listOf(
    MushafAppearance.SYSTEM,
    MushafAppearance.LIGHT,
    MushafAppearance.DARK,
    MushafAppearance.WHITE_PAGE,
    MushafAppearance.BLACK_PAGE,
    MushafAppearance.SEPIA,
)

internal fun AppLanguage.settingsTitle(shownIn: AppLanguage): String = when (this) {
    AppLanguage.ARABIC -> shownIn.pick("العربية", "Arabic")
    AppLanguage.ENGLISH -> "English"
}

/** iOS `AcknowledgementsView.items`, with the English strings of its string catalog. */
internal val acknowledgementItems: List<Pair<String, String>> = listOf(
    "نص المصحف وخطوط صفحاته (QCF V2) وخط «KFGQPC Uthmanic Script HAFS»: مجمع الملك فهد لطباعة المصحف الشريف، المدينة المنورة. حقوق الخطوط محفوظة للمجمع." to
        "Mushaf text, QCF V2 page fonts and the KFGQPC Uthmanic Script HAFS font: King Fahd Glorious Quran Printing Complex, Madinah. Font rights belong to the Complex.",
    "بيانات الكلمات وتخطيط الصفحات وخطوط الصفحات عبر Quran Foundation (Quran.com). Quran data provided by Quran.Foundation." to
        "Word data, page layout and page fonts via Quran Foundation (Quran.com). \"Quran data provided by Quran.Foundation.\"",
    "متن الشاطبية «حرز الأماني ووجه التهاني» للإمام الشاطبي (ت ٥٩٠هـ)، ومتنا «الدرة المضية» و«طيبة النشر» للإمام ابن الجزري (ت ٨٣٣هـ)، من نسخة المكتبة الشاملة (shamela.ws)." to
        "Matn texts of al-Shatibiyyah (al-Shatibi, d. 590 AH), al-Durrah and Tayyibat al-Nashr (Ibn al-Jazari, d. 833 AH), from the Shamela library edition (shamela.ws).",
    "شرحا «الوافي» لعبد الفتاح القاضي و«الهادي» لمحمد سالم محيسن." to
        "The commentaries al-Wafi by Abd al-Fattah al-Qadi and al-Hadi by Muhammad Salim Muhaysin.",
)
