package com.shazlka.qiraat.cloud

import com.shazlka.qiraat.reading.ArabicDigits

/** «منذ ٥ دقائق»: how long ago the last sync was, in Arabic whatever the phone's language. */
internal fun arabicTimeAgo(thenMillis: Long, nowMillis: Long): String {
    val minutes = (nowMillis - thenMillis) / 60_000
    return when {
        minutes < 1 -> "الآن"
        minutes < 60 -> ago(minutes, "دقيقة", "دقيقتين", "دقائق", "دقيقة")
        minutes < 60 * 24 -> ago(minutes / 60, "ساعة", "ساعتين", "ساعات", "ساعة")
        else -> ago(minutes / (60 * 24), "يوم", "يومين", "أيام", "يومًا")
    }
}

private fun ago(count: Long, one: String, two: String, few: String, many: String) = "منذ " + when (count) {
    1L -> one
    2L -> two
    in 3L..10L -> "${ArabicDigits.formatWhole(count)} $few"
    else -> "${ArabicDigits.formatWhole(count)} $many"
}
