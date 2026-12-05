package com.shazlka.qiraat.ui

import androidx.compose.foundation.layout.sizeIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.CharType
import com.shazlka.qiraat.core.LaidOutLineContent
import com.shazlka.qiraat.core.MushafPage
import com.shazlka.qiraat.core.MushafWord
import com.shazlka.qiraat.core.PageLayout
import com.shazlka.qiraat.core.Rect
import com.shazlka.qiraat.core.WordBox
import com.shazlka.qiraat.memorization.MemorizationPageProgress
import com.shazlka.qiraat.memorization.MemorizationStatus
import com.shazlka.qiraat.reading.ArabicDigits
import com.shazlka.qiraat.settings.AppLanguage

/** Android minimum touch target (48 dp) without changing inner visual sizes. */
object TouchTarget {
    const val MIN_DP = 48
}

fun Modifier.minTouchTarget(
    minWidth: Dp = TouchTarget.MIN_DP.dp,
    minHeight: Dp = TouchTarget.MIN_DP.dp,
): Modifier = sizeIn(minWidth = minWidth, minHeight = minHeight)

/**
 * TalkBack labels, values, hints, and custom action names matching the iOS VoiceOver strings
 * in `apps/ios/Sources/` (`ReaderTopBar`, `ReaderBottomBar`, `MushafPageView`, `PageStatusMark`, `ReadingStatisticsCards`).
 */
object ReaderAccessibility {
    const val BASMALA_LABEL = "بِسْمِ ٱللَّهِ ٱلرَّحْمَـٰنِ ٱلرَّحِيمِ"

    fun pageLabel(pageNumber: Int, language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Page $pageNumber" else "صفحة $pageNumber"

    fun pageNumberLabel(pageNumber: Int, language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Page $pageNumber"
        else "صفحة ${ArabicDigits.formatWhole(pageNumber.toLong())}"

    fun bookmarkedValue(language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Bookmarked" else "عليها علامة"

    fun pageHint(language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Double-tap to show or hide reading controls"
        else "انقر مرتين لإظهار أدوات القراءة أو إخفائها"

    fun nextPageAction(language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Next page" else "الصفحة التالية"

    fun previousPageAction(language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Previous page" else "الصفحة السابقة"

    fun toggleChromeAction(language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Show or hide reading controls"
        else "إظهار أو إخفاء أدوات القراءة"

    fun openIndexAction(language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Open the index" else "فتح الفهرس"

    fun ayahOptionsAction(language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Ayah options" else "خيارات الآية"

    fun ayahHint(language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Double-tap for ayah options"
        else "انقر مرتين لخيارات الآية"

    fun surahHeaderLabel(surahNumber: Int, surahNames: Map<Int, String>): String {
        val raw = surahNames[surahNumber] ?: surahNumber.toString()
        return if (raw.startsWith("سورة") || raw.startsWith("سُورَة")) raw else "سورة $raw"
    }

    fun ayahLabel(ayahNumber: Int, text: String): String = "الآية $ayahNumber، $text"

    fun qiraatWordLabel(wordText: String): String = "$wordText، فيها قراءات"

    fun searchHighlightedWordLabel(wordText: String): String = "نتيجة البحث: $wordText"

    fun statusLabel(status: MemorizationStatus, language: AppLanguage = AppLanguage.ARABIC): String =
        when (status) {
            MemorizationStatus.MASTERED -> if (language == AppLanguage.ENGLISH) "Mastered" else "متقن"
            MemorizationStatus.MEMORIZED_WITH_ERRORS -> if (language == AppLanguage.ENGLISH) "Memorized with errors" else "محفوظ مع أخطاء"
            MemorizationStatus.NEEDS_MUSHAF -> if (language == AppLanguage.ENGLISH) "Needs Mushaf" else "يحتاج المصحف"
            MemorizationStatus.NOT_MEMORIZED -> if (language == AppLanguage.ENGLISH) "Not memorized" else "غير محفوظ"
        }

    fun memorizationMarkerLabel(status: MemorizationStatus, language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Memorization status: ${statusLabel(status, language)}"
        else "حالة الحفظ: ${statusLabel(status, language)}"

    fun memorizationPageSummary(
        page: Int,
        progress: MemorizationPageProgress,
        language: AppLanguage = AppLanguage.ARABIC,
    ): String {
        val state = statusLabel(progress.state, language)
        return if (language == AppLanguage.ENGLISH) {
            "Page $page: $state, ${progress.mix.masteredAyahs} of ${progress.mix.ayahCount} ayat mastered"
        } else {
            val pageText = ArabicDigits.formatWhole(page.toLong())
            val mastered = ArabicDigits.formatWhole(progress.mix.masteredAyahs.toLong())
            val total = ArabicDigits.formatWhole(progress.mix.ayahCount.toLong())
            "صفحة $pageText: $state، $mastered من $total آيات متقنة"
        }
    }

    fun sectionLabel(juz: Int, hizb: Int, quarter: Int, language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) {
            "Juz $juz, Hizb $hizb, quarter $quarter of 4"
        } else {
            val j = ArabicDigits.formatWhole(juz.toLong())
            val h = ArabicDigits.formatWhole(hizb.toLong())
            val q = ArabicDigits.formatWhole(quarter.toLong())
            "جزء $j، حزب $h، الربع $q من ٤"
        }

    fun khatmaLabel(percent: Int, language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Khatma $percent%"
        else "ختمة ${ArabicDigits.formatWhole(percent.toLong())}٪"

    fun qiraatFilterLabel(fullName: String, language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) "Ten Qira’at: $fullName"
        else "القراءات العشر: $fullName"

    fun qiraatEnabledState(enabled: Boolean, language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) {
            if (enabled) "On" else "Off"
        } else {
            if (enabled) "مفعّلة" else "متوقفة"
        }

    fun bookmarkPageLabel(bookmarked: Boolean, language: AppLanguage = AppLanguage.ARABIC): String =
        if (language == AppLanguage.ENGLISH) {
            if (bookmarked) "Remove Page Bookmark" else "Bookmark Page"
        } else {
            if (bookmarked) "إزالة فاصل الصفحة" else "حفظ فاصل للصفحة"
        }

    fun weeklyDayLabel(dayNameAr: String, isRead: Boolean, formattedDuration: String): String =
        "$dayNameAr، ${if (isRead) formattedDuration else "لم يُقرأ"}"
}

/** Virtual accessibility node mirroring iOS `MushafPageView.buildAccessibilityElements()`. */
sealed interface PageAccessibilityKind {
    data class Page(val pageNumber: Int) : PageAccessibilityKind
    data class SurahHeader(val surahNumber: Int) : PageAccessibilityKind
    data object Basmala : PageAccessibilityKind
    data class Ayah(val key: AyahKey) : PageAccessibilityKind
    data class QiraatWord(val word: MushafWord) : PageAccessibilityKind
    data class SearchHit(val word: MushafWord) : PageAccessibilityKind
    data class MemorizationMarker(val key: AyahKey, val status: MemorizationStatus) : PageAccessibilityKind
}

data class PageAccessibilityNode(
    val id: Int,
    val kind: PageAccessibilityKind,
    val label: String,
    val stateDescription: String? = null,
    val hint: String? = null,
    val isHeading: Boolean = false,
    val isClickable: Boolean = false,
    val bounds: Rect,
)

object MushafPageAccessibility {
    private sealed interface Entry {
        data class Header(val surah: Int, val rect: Rect) : Entry
        data class Basmala(val rect: Rect) : Entry
        data class Ayah(val key: AyahKey) : Entry
    }

    fun buildNodes(
        page: MushafPage,
        layout: PageLayout?,
        width: Float,
        height: Float,
        surahNames: Map<Int, String>,
        isPageBookmarked: Boolean,
        bookmarkedAyahs: Set<AyahKey>,
        isWordMarked: (MushafWord) -> Boolean,
        highlightedWordIDs: Set<String>,
        showsAyahMarker: Boolean,
        ayahStatuses: Map<AyahKey, MemorizationStatus>,
        language: AppLanguage = AppLanguage.ARABIC,
    ): List<PageAccessibilityNode> {
        val nodes = mutableListOf<PageAccessibilityNode>()
        var nextId = 1

        nodes += PageAccessibilityNode(
            id = nextId++,
            kind = PageAccessibilityKind.Page(page.number),
            label = ReaderAccessibility.pageLabel(page.number, language),
            stateDescription = if (isPageBookmarked) ReaderAccessibility.bookmarkedValue(language) else null,
            hint = ReaderAccessibility.pageHint(language),
            isClickable = true,
            bounds = Rect(0f, 0f, width, height),
        )

        val entries = mutableListOf<Entry>()
        val ayahBoxes = linkedMapOf<AyahKey, MutableList<WordBox>>()
        for (line in layout?.lines.orEmpty()) {
            when (val content = line.content) {
                is LaidOutLineContent.SurahHeader -> entries += Entry.Header(content.surah, line.rect)
                LaidOutLineContent.Basmala -> entries += Entry.Basmala(line.rect)
                is LaidOutLineContent.Words -> {
                    for (box in content.boxes) {
                        val key = box.word.ayahKey
                        if (key !in ayahBoxes) entries += Entry.Ayah(key)
                        ayahBoxes.getOrPut(key) { mutableListOf() }.add(box)
                    }
                }
                LaidOutLineContent.Empty -> Unit
            }
        }

        for (entry in entries) {
            when (entry) {
                is Entry.Header -> nodes += PageAccessibilityNode(
                    id = nextId++,
                    kind = PageAccessibilityKind.SurahHeader(entry.surah),
                    label = ReaderAccessibility.surahHeaderLabel(entry.surah, surahNames),
                    isHeading = true,
                    bounds = entry.rect,
                )
                is Entry.Basmala -> nodes += PageAccessibilityNode(
                    id = nextId++,
                    kind = PageAccessibilityKind.Basmala,
                    label = ReaderAccessibility.BASMALA_LABEL,
                    bounds = entry.rect,
                )
                is Entry.Ayah -> {
                    val boxes = ayahBoxes[entry.key].orEmpty()
                    val text = boxes.filter { it.word.charType == CharType.WORD }
                        .joinToString(" ") { it.word.textUthmani }
                    val union = unionBounds(boxes.map { it.frame }) ?: Rect(0f, 0f, width, height)
                    nodes += PageAccessibilityNode(
                        id = nextId++,
                        kind = PageAccessibilityKind.Ayah(entry.key),
                        label = ReaderAccessibility.ayahLabel(entry.key.ayah, text),
                        stateDescription = if (entry.key in bookmarkedAyahs) ReaderAccessibility.bookmarkedValue(language) else null,
                        hint = ReaderAccessibility.ayahHint(language),
                        isClickable = true,
                        bounds = union,
                    )
                    for (box in boxes) {
                        val word = box.word
                        val markerStatus = if (showsAyahMarker && word.charType == CharType.END) {
                            ayahStatuses[word.ayahKey]?.takeIf { it != MemorizationStatus.NOT_MEMORIZED }
                        } else null
                        when {
                            markerStatus != null -> nodes += PageAccessibilityNode(
                                id = nextId++,
                                kind = PageAccessibilityKind.MemorizationMarker(word.ayahKey, markerStatus),
                                label = ReaderAccessibility.memorizationMarkerLabel(markerStatus, language),
                                bounds = box.frame,
                            )
                            isWordMarked(word) -> nodes += PageAccessibilityNode(
                                id = nextId++,
                                kind = PageAccessibilityKind.QiraatWord(word),
                                label = ReaderAccessibility.qiraatWordLabel(word.textUthmani),
                                isClickable = true,
                                bounds = box.frame,
                            )
                            word.id in highlightedWordIDs -> nodes += PageAccessibilityNode(
                                id = nextId++,
                                kind = PageAccessibilityKind.SearchHit(word),
                                label = ReaderAccessibility.searchHighlightedWordLabel(word.textUthmani),
                                bounds = box.frame,
                            )
                        }
                    }
                }
            }
        }
        return nodes
    }

    private fun unionBounds(rects: List<Rect>): Rect? {
        if (rects.isEmpty()) return null
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (r in rects) {
            if (r.left < left) left = r.left
            if (r.top < top) top = r.top
            if (r.right > right) right = r.right
            if (r.bottom > bottom) bottom = r.bottom
        }
        return Rect(left, top, right, bottom)
    }
}
