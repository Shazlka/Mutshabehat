package com.shazlka.qiraat.reading

import android.database.sqlite.SQLiteDatabase
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.memorization.QuranIndex

internal data class KhatmaStatsDailyProgress(
    val dateString: String,
    val ayahs: Int,
    val pages: Double,
    val juz: Double,
    val seconds: Int,
    val isLegacy: Boolean,
)

internal fun loadDailyProgress(dbPath: String, index: QuranIndex): List<KhatmaStatsDailyProgress> {
    SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        return db.rawQuery(
            """
            WITH credits AS (
                SELECT date(read_at, 'localtime') AS day, surah, ayah FROM khatma_read_ayahs
            ), dates AS (
                SELECT day FROM credits WHERE day IS NOT NULL
                UNION SELECT date_string FROM reading_days
            )
            SELECT dates.day, c.surah, c.ayah, COALESCE(d.seconds_read, 0),
                   COALESCE(l.ayahs_read, 0), COALESCE(l.pages_read, 0)
            FROM dates
            LEFT JOIN credits c ON c.day = dates.day
            LEFT JOIN reading_days d ON d.date_string = dates.day
            LEFT JOIN reading_days_legacy l ON l.date_string = dates.day
            ORDER BY dates.day DESC, c.surah, c.ayah
            """.trimIndent(), null,
        ).use { cursor ->
            buildList {
                if (!cursor.moveToFirst()) return@buildList
                do {
                    val date = cursor.getString(0)
                    val seconds = cursor.getInt(3)
                    val legacyAyahs = cursor.getInt(4)
                    val legacyPages = cursor.getInt(5)
                    var ayahs = 0
                    var pages = 0.0
                    var juz = 0.0
                    do {
                        if (!cursor.isNull(1)) {
                            val key = AyahKey(cursor.getInt(1), cursor.getInt(2))
                            val page = index.page(key)
                            if (page != null) {
                                val fraction = index.weight(key)
                                ayahs++
                                pages += fraction
                                val range = index.juz(page)?.let(index::pagesOfJuz)
                                if (range != null) juz += fraction / (range.last - range.first + 1)
                            }
                        }
                    } while (cursor.moveToNext() && cursor.getString(0) == date)
                    val usesLegacy = ayahs == 0 && (legacyAyahs > 0 || legacyPages > 0)
                    add(KhatmaStatsDailyProgress(
                        dateString = date,
                        ayahs = if (usesLegacy) legacyAyahs else ayahs,
                        pages = if (usesLegacy) legacyPages.toDouble() else pages,
                        juz = if (usesLegacy) khatmaStatsDayJuz(legacyAyahs, legacyPages) else juz,
                        seconds = seconds,
                        isLegacy = usesLegacy,
                    ))
                } while (!cursor.isAfterLast)
            }
        }
    }
}
