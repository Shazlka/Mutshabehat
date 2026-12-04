package com.shazlka.qiraat.reading

import android.database.sqlite.SQLiteDatabase
import androidx.compose.runtime.Immutable
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.memorization.QuranIndex
import java.time.LocalDate
import java.time.format.TextStyle as DateTextStyle
import java.util.Locale

private val dailyProgressArabicLocale = Locale("ar")

internal fun khatmaStatsFormatFullDate(date: LocalDate): String =
    "${date.dayOfWeek.getDisplayName(DateTextStyle.FULL, dailyProgressArabicLocale)} ${date.dayOfMonth} ${date.month.getDisplayName(DateTextStyle.FULL, dailyProgressArabicLocale)}"

internal fun khatmaStatsFormatFullDate(dateString: String): String =
    runCatching { khatmaStatsFormatFullDate(LocalDate.parse(dateString)) }.getOrDefault(dateString)

@Immutable
internal data class KhatmaStatsDailyProgress(
    val dateString: String,
    val ayahs: Int,
    val pages: Double,
    val juz: Double,
    val seconds: Int,
    val isLegacy: Boolean,
    val formattedDate: String = khatmaStatsFormatFullDate(dateString),
)

internal fun loadDailyProgress(dbPath: String, index: QuranIndex): List<KhatmaStatsDailyProgress> =
    SQLiteDatabase.openDatabase(dbPath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        loadDailyProgress(db, index)
    }

/**
 * One pass per table, joined in memory. The previous single query joined a computed-date CTE to
 * itself, which SQLite re-evaluated per day (about 70 x 61k rows), taking over 10 s on the phone.
 */
internal fun loadDailyProgress(db: SQLiteDatabase, index: QuranIndex): List<KhatmaStatsDailyProgress> {
    class Acc { var ayahs = 0; var pages = 0.0; var juz = 0.0 }
    val credits = HashMap<String, Acc>()
    db.rawQuery("SELECT date(read_at, 'localtime'), surah, ayah FROM khatma_read_ayahs", null).use { cursor ->
        while (cursor.moveToNext()) {
            if (cursor.isNull(0)) continue
            val key = AyahKey(cursor.getInt(1), cursor.getInt(2))
            val page = index.page(key) ?: continue
            val fraction = index.weight(key)
            val acc = credits.getOrPut(cursor.getString(0)) { Acc() }
            acc.ayahs++
            acc.pages += fraction
            val range = index.juz(page)?.let(index::pagesOfJuz)
            if (range != null) acc.juz += fraction / (range.last - range.first + 1)
        }
    }
    val dates = java.util.TreeSet<String>(credits.keys)
    // Days that only have credits whose ayah is unknown to the index still appear, with zero counts.
    db.rawQuery("SELECT DISTINCT date(read_at, 'localtime') FROM khatma_read_ayahs WHERE read_at IS NOT NULL", null).use { c ->
        while (c.moveToNext()) if (!c.isNull(0)) dates.add(c.getString(0))
    }
    val seconds = HashMap<String, Int>()
    db.rawQuery("SELECT date_string, seconds_read FROM reading_days", null).use { c ->
        while (c.moveToNext()) { dates.add(c.getString(0)); seconds[c.getString(0)] = c.getInt(1) }
    }
    val legacy = HashMap<String, Pair<Int, Int>>()
    runCatching {
        db.rawQuery("SELECT date_string, ayahs_read, pages_read FROM reading_days_legacy", null).use { c ->
            while (c.moveToNext()) legacy[c.getString(0)] = c.getInt(1) to c.getInt(2)
        }
    }
    return dates.descendingSet().map { date ->
        val acc = credits[date]
        val ayahs = acc?.ayahs ?: 0
        val (legacyAyahs, legacyPages) = legacy[date] ?: (0 to 0)
        val usesLegacy = ayahs == 0 && (legacyAyahs > 0 || legacyPages > 0)
        KhatmaStatsDailyProgress(
            dateString = date,
            ayahs = if (usesLegacy) legacyAyahs else ayahs,
            pages = if (usesLegacy) legacyPages.toDouble() else acc?.pages ?: 0.0,
            juz = if (usesLegacy) khatmaStatsDayJuz(legacyAyahs, legacyPages) else acc?.juz ?: 0.0,
            seconds = seconds[date] ?: 0,
            isLegacy = usesLegacy,
            formattedDate = khatmaStatsFormatFullDate(date),
        )
    }
}
