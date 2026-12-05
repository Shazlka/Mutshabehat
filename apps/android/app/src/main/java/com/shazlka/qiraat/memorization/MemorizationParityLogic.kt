package com.shazlka.qiraat.memorization

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.Surah
import com.shazlka.qiraat.search.QuranSearchNormalizer
import java.time.Instant

enum class MemorizationAyahFilter {
    MASTERED,
    MEMORIZED_WITH_ERRORS,
    NEEDS_MUSHAF,
    NOT_MEMORIZED,
    DUE_FOR_REVIEW,
    CURRENTLY_LEARNING,
}

enum class MemorizationSurahSort { MUSHAF_ORDER, MOST_MEMORIZED, LEAST_MEMORIZED }

enum class MemorizationSurahFilter { ALL, COMPLETE, INCOMPLETE, CURRENTLY_LEARNING, NEEDS_REVIEW }

object MemorizationParityQuery {
    fun ayat(
        filter: MemorizationAyahFilter,
        records: Map<AyahKey, AyahMemorizationRecord>,
        index: QuranIndex,
        now: Instant,
    ): List<AyahKey> = index.ayahKeys.filter { key ->
        val record = records[key]
        when (filter) {
            MemorizationAyahFilter.MASTERED -> (record?.status ?: MemorizationStatus.NOT_MEMORIZED) == MemorizationStatus.MASTERED
            MemorizationAyahFilter.MEMORIZED_WITH_ERRORS -> record?.status == MemorizationStatus.MEMORIZED_WITH_ERRORS
            MemorizationAyahFilter.NEEDS_MUSHAF -> record?.status == MemorizationStatus.NEEDS_MUSHAF
            MemorizationAyahFilter.NOT_MEMORIZED -> (record?.status ?: MemorizationStatus.NOT_MEMORIZED) == MemorizationStatus.NOT_MEMORIZED
            MemorizationAyahFilter.DUE_FOR_REVIEW -> record?.let { ReviewEngine.isDue(it, now) } == true
            MemorizationAyahFilter.CURRENTLY_LEARNING -> record?.isCurrentlyLearning == true
        }
    }

    fun dueAyat(
        records: Map<AyahKey, AyahMemorizationRecord>,
        now: Instant,
    ): List<AyahKey> = records.values
        .filter { ReviewEngine.isDue(it, now) }
        .map { it.key }
        .sortedWith(compareBy({ it.surah }, { it.ayah }))

    data class SurahDue(val surah: Int, val dueCount: Int, val averageOverdueDays: Double)

    fun mostOverdueSurahs(
        records: Map<AyahKey, AyahMemorizationRecord>,
        now: Instant,
        limit: Int,
    ): List<SurahDue> = records.values
        .filter { ReviewEngine.isDue(it, now) }
        .groupBy { it.surah }
        .map { (surah, rows) ->
            val average = rows.map { row ->
                val reference = row.nextReviewAt ?: row.firstMemorizedAt ?: row.lastStatusChangedAt ?: row.updatedAt
                maxOf(0L, now.epochSecond - reference.epochSecond).toDouble() / 86_400.0
            }.average()
            SurahDue(surah, rows.size, average)
        }
        .sortedWith(compareByDescending<SurahDue> { it.averageOverdueDays }.thenBy { it.surah })
        .take(maxOf(0, limit))

    fun surahs(
        surahs: List<Surah>,
        progress: Map<Int, SurahProgress>,
        records: Map<AyahKey, AyahMemorizationRecord>,
        searchText: String,
        sort: MemorizationSurahSort,
        filter: MemorizationSurahFilter,
        now: Instant,
    ): List<Surah> {
        val query = QuranSearchNormalizer.canonical(searchText.trim())
        val learning = records.values.filter { it.isCurrentlyLearning }.mapTo(mutableSetOf()) { it.surah }
        val due = records.values.filter { ReviewEngine.isDue(it, now) }.mapTo(mutableSetOf()) { it.surah }
        val filtered = surahs.filter { surah ->
            (query.isEmpty() || QuranSearchNormalizer.canonical(surah.name).contains(query)) && when (filter) {
                MemorizationSurahFilter.ALL -> true
                MemorizationSurahFilter.COMPLETE -> progress[surah.number]?.state == SurahState.COMPLETE
                MemorizationSurahFilter.INCOMPLETE -> progress[surah.number]?.state != SurahState.COMPLETE
                MemorizationSurahFilter.CURRENTLY_LEARNING -> surah.number in learning
                MemorizationSurahFilter.NEEDS_REVIEW -> surah.number in due
            }
        }
        return when (sort) {
            MemorizationSurahSort.MUSHAF_ORDER -> filtered.sortedBy { it.number }
            MemorizationSurahSort.MOST_MEMORIZED -> filtered.sortedWith(
                compareByDescending<Surah> { progress[it.number]?.strictPercent ?: 0.0 }.thenBy { it.number },
            )
            MemorizationSurahSort.LEAST_MEMORIZED -> filtered.sortedWith(
                compareBy<Surah> { progress[it.number]?.strictPercent ?: 0.0 }.thenBy { it.number },
            )
        }
    }
}
