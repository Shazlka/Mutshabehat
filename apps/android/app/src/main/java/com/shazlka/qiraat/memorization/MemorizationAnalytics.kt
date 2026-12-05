package com.shazlka.qiraat.memorization

import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.MUSHAF_PAGE_COUNT
import com.shazlka.qiraat.search.QuranSearchNormalizer
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.time.temporal.WeekFields
import java.util.Locale
import java.util.UUID

// Pure ports of the iOS MushafCore memorization rules that the parity screens show.

sealed interface SelectionTarget {
    data class SurahDetail(val number: Int) : SelectionTarget
    data class Page(val page: Int) : SelectionTarget
    data class Ayah(val key: AyahKey) : SelectionTarget
    data class Juz(val juz: Int) : SelectionTarget

    val asSelection: MemorizationSelection
        get() = when (this) {
            is SurahDetail -> MemorizationSelection.Surah(number)
            is Page -> MemorizationSelection.PageRange(page..page)
            is Ayah -> MemorizationSelection.AyahRange(key.surah, key.ayah, key.ayah)
            is Juz -> MemorizationSelection.Juz(juz)
        }
}

object SelectionParser {
    /** «يس», «سورة يس», «البقرة 255», «صفحة 42», «ص 42», «الجزء 30»; null for anything else. */
    fun parse(text: String, surahNames: Map<Int, String>, index: QuranIndex): SelectionTarget? {
        val tokens = latinDigits(text).split(Regex("\\s+")).filter(String::isNotEmpty)
        val first = tokens.firstOrNull() ?: return null
        if (tokens.size == 2) {
            val number = tokens[1].toIntOrNull()
            if (number != null) {
                val keyword = canonical(first)
                if (keyword in listOf("صفحة", "صفحه", "ص").map(::canonical)) {
                    return if (number in 1..MUSHAF_PAGE_COUNT) SelectionTarget.Page(number) else null
                }
                if (keyword in listOf("الجزء", "جزء", "ج").map(::canonical)) {
                    return if (number in 1..30) SelectionTarget.Juz(number) else null
                }
            }
        }
        var nameTokens = tokens
        var ayah: Int? = null
        if (nameTokens.size > 1) {
            nameTokens.last().toIntOrNull()?.let {
                ayah = it
                nameTokens = nameTokens.dropLast(1)
            }
        }
        if (nameTokens.size > 1 && canonical(nameTokens.first()) == canonical("سورة")) nameTokens = nameTokens.drop(1)
        val surah = matchSurah(canonical(nameTokens.joinToString(" ")), surahNames) ?: return null
        val number = ayah ?: return SelectionTarget.SurahDetail(surah)
        return if (number >= 1 && number <= index.ayahCount(surah)) SelectionTarget.Ayah(AyahKey(surah, number)) else null
    }

    fun latinDigits(text: String): String = text.map { ch ->
        when (ch.code) {
            in 0x0660..0x0669 -> '0' + (ch.code - 0x0660)
            in 0x06F0..0x06F9 -> '0' + (ch.code - 0x06F0)
            else -> ch
        }
    }.joinToString("")

    private fun canonical(text: String) = QuranSearchNormalizer.canonical(text)

    /** An exact match (with or without «ال») wins; otherwise a prefix that fits one surah only. */
    private fun matchSurah(query: String, names: Map<Int, String>): Int? {
        if (query.isEmpty()) return null
        val article = canonical("ال")
        val prefixMatches = mutableListOf<Int>()
        for ((number, name) in names.toSortedMap()) {
            val full = canonical(name)
            val bare = if (full.startsWith(article) && full.length > article.length) full.drop(article.length) else full
            if (full == query || bare == query) return number
            if (query.length >= 2 && (full.startsWith(query) || bare.startsWith(query))) prefixMatches.add(number)
        }
        return prefixMatches.singleOrNull()
    }
}

data class AyahRun(val status: MemorizationStatus, val from: Int, val to: Int)

object MemorizationDetailRules {
    fun runs(surah: Int, records: Map<AyahKey, AyahMemorizationRecord>, index: QuranIndex): List<AyahRun> {
        val result = mutableListOf<AyahRun>()
        for (key in index.ayatOfSurah(surah)) {
            val status = records[key]?.status ?: MemorizationStatus.NOT_MEMORIZED
            val last = result.lastOrNull()
            if (last != null && last.status == status) result[result.lastIndex] = last.copy(to = key.ayah)
            else result.add(AyahRun(status, key.ayah, key.ayah))
        }
        return result
    }

    /** A memorized ayah past its due date is at most "needs review", well past it "weak". */
    fun displayedStrength(record: AyahMemorizationRecord, now: Instant): ReviewStrength {
        if (!ReviewEngine.isMemorized(record.status)) return record.reviewStrength
        val reviewed = record.lastReviewedAt ?: return ReviewStrength.NOT_REVIEWED
        val due = record.nextReviewAt ?: return record.reviewStrength
        if (!now.isAfter(due)) return record.reviewStrength
        val interval = maxOf(due.toEpochMilli() - reviewed.toEpochMilli(), 86_400_000L)
        if (now.toEpochMilli() - due.toEpochMilli() > 2 * interval) return ReviewStrength.WEAK
        return if (record.reviewStrength.rawValue < ReviewStrength.NEEDS_REVIEW.rawValue) ReviewStrength.NEEDS_REVIEW
        else record.reviewStrength
    }

    /** The weakest displayed strength among the memorized ayat; null when none is memorized. */
    fun weakestStrength(keys: List<AyahKey>, records: Map<AyahKey, AyahMemorizationRecord>, now: Instant): ReviewStrength? =
        keys.mapNotNull { records[it] }
            .filter { ReviewEngine.isMemorized(it.status) }
            .map { displayedStrength(it, now) }
            .maxByOrNull { it.rawValue }

    /** The most frequent status change of a batch; ties go to the lowest raw values. */
    fun dominantTransition(events: List<ChangeEvent>): Pair<MemorizationStatus, MemorizationStatus>? = events
        .groupingBy { (it.before?.status ?: MemorizationStatus.NOT_MEMORIZED) to it.after.status }
        .eachCount()
        .entries
        .sortedWith(compareByDescending<Map.Entry<Pair<MemorizationStatus, MemorizationStatus>, Int>> { it.value }
            .thenBy { it.key.first.rawValue }
            .thenBy { it.key.second.rawValue })
        .firstOrNull()?.key
}

data class PeriodGains(val newAyat: Int, val pageEquivalents: Double, val surahsCompleted: Int)

enum class ProgressRange { DAYS7, DAYS30, MONTHS3, MONTHS6, YEAR, ALL }

data class ProgressPoint(val date: Instant, val strictPercent: Double, val learningPercent: Double)

/** Past states are the current state with the later events of the change log rolled back. */
object MemorizationHistoryAnalytics {
    fun weekStart(now: Instant, zone: ZoneId, locale: Locale = Locale.getDefault()): Instant = now.atZone(zone).toLocalDate()
        .with(TemporalAdjusters.previousOrSame(WeekFields.of(locale).firstDayOfWeek))
        .atStartOfDay(zone).toInstant()

    fun monthStart(now: Instant, zone: ZoneId): Instant =
        now.atZone(zone).toLocalDate().withDayOfMonth(1).atStartOfDay(zone).toInstant()

    fun recordsAsOf(
        date: Instant,
        current: Map<AyahKey, AyahMemorizationRecord>,
        events: List<ChangeEvent>,
    ): Map<AyahKey, AyahMemorizationRecord> {
        val result = current.toMutableMap()
        val restored = mutableSetOf<AyahKey>()
        for (event in events.filter { it.at.isAfter(date) }.sortedBy { it.at }) {
            if (!restored.add(event.key)) continue
            val before = event.before
            if (before == null) result.remove(event.key) else result[event.key] = before
        }
        return result
    }

    fun gains(
        from: Instant,
        to: Instant,
        current: Map<AyahKey, AyahMemorizationRecord>,
        events: List<ChangeEvent>,
        index: QuranIndex,
    ): PeriodGains {
        val start = recordsAsOf(from, current, events)
        val end = recordsAsOf(to, current, events)
        var ayat = 0
        var pages = 0.0
        for (key in index.ayahKeys) {
            val before = start[key]?.status ?: MemorizationStatus.NOT_MEMORIZED
            val after = end[key]?.status ?: MemorizationStatus.NOT_MEMORIZED
            if (!ReviewEngine.isMemorized(before) && ReviewEngine.isMemorized(after)) {
                ayat++
                pages += index.weight(key)
            }
        }
        fun completed(records: Map<AyahKey, AyahMemorizationRecord>) = MemorizationStatisticsService
            .snapshot(records, index).surahs.filter { it.state == SurahState.COMPLETE }.map { it.surah }.toSet()
        return PeriodGains(ayat, pages, (completed(end) - completed(start)).size)
    }

    fun sampleDates(range: ProgressRange, now: Instant, firstEventAt: Instant?, zone: ZoneId): List<Instant> {
        val here: ZonedDateTime = now.atZone(zone)
        fun endOfDay(daysBefore: Int) =
            here.toLocalDate().minusDays(daysBefore - 1L).atStartOfDay(zone).toInstant().minusMillis(1)
        val dates = when (range) {
            ProgressRange.DAYS7 -> (6 downTo 1).map(::endOfDay)
            ProgressRange.DAYS30 -> (29 downTo 1).map(::endOfDay)
            ProgressRange.MONTHS3 -> (12 downTo 1).map { here.minusWeeks(it.toLong()).toInstant() }
            ProgressRange.MONTHS6 -> (25 downTo 1).map { here.minusWeeks(it.toLong()).toInstant() }
            ProgressRange.YEAR -> (11 downTo 1).map { here.minusMonths(it.toLong()).toInstant() }
            ProgressRange.ALL -> buildList {
                if (firstEventAt != null) {
                    var month = firstEventAt.atZone(zone).toLocalDate().withDayOfMonth(1)
                    val currentMonth = here.toLocalDate().withDayOfMonth(1)
                    while (month.isBefore(currentMonth)) {
                        month = month.plusMonths(1)
                        add(month.atStartOfDay(zone).toInstant().minusMillis(1))
                    }
                }
            }
        }
        return (dates + now).sorted().distinct()
    }

    fun series(
        range: ProgressRange,
        now: Instant,
        current: Map<AyahKey, AyahMemorizationRecord>,
        events: List<ChangeEvent>,
        index: QuranIndex,
        zone: ZoneId,
        policy: MemorizationPolicy = MemorizationPolicy.standard,
    ): List<ProgressPoint> {
        val samples = sampleDates(range, now, events.minOfOrNull { it.at }, zone)
        val total = index.totalAyahs.toDouble()
        val state = current.filterKeys { index.ordinal(it) != null }.mapValues { it.value.status }.toMutableMap()
        var mastered = state.values.count { it == MemorizationStatus.MASTERED }
        var weighted = state.values.sumOf { policy.weight(it) }
        val newestFirst = events.sortedBy { it.at }.asReversed()
        var cursor = 0
        return samples.asReversed().map { date ->
            while (cursor < newestFirst.size && newestFirst[cursor].at.isAfter(date)) {
                val event = newestFirst[cursor++]
                if (index.ordinal(event.key) == null) continue
                state.remove(event.key)?.let {
                    if (it == MemorizationStatus.MASTERED) mastered--
                    weighted -= policy.weight(it)
                }
                event.before?.status?.let {
                    if (it == MemorizationStatus.MASTERED) mastered++
                    weighted += policy.weight(it)
                    state[event.key] = it
                }
            }
            ProgressPoint(date, if (total > 0) mastered / total * 100 else 0.0, if (total > 0) weighted / total * 100 else 0.0)
        }.asReversed()
    }
}

data class GoalProgress(
    val fraction: Double,
    val remainingAyat: Int,
    val remainingPageEquivalents: Double,
    val remainingDays: Int?,
    val isReached: Boolean,
)

object MemorizationGoalEngine {
    fun progress(
        goal: GoalDefinition,
        records: Map<AyahKey, AyahMemorizationRecord>,
        events: List<ChangeEvent>,
        index: QuranIndex,
        now: Instant,
        zone: ZoneId,
        locale: Locale = Locale.getDefault(),
    ): GoalProgress {
        fun gainsSince(start: Instant) =
            MemorizationHistoryAnalytics.gains(start.minusMillis(1), now, records, events, index)
        return when (val kind = goal.kind) {
            is GoalKind.AyatPerDay -> {
                val gained = gainsSince(now.atZone(zone).toLocalDate().atStartOfDay(zone).toInstant()).newAyat
                GoalProgress(capped(gained.toDouble(), kind.count.toDouble()), maxOf(0, kind.count - gained), 0.0, null,
                    kind.count > 0 && gained >= kind.count)
            }
            is GoalKind.PageEquivalentsPerWeek -> {
                val gained = gainsSince(MemorizationHistoryAnalytics.weekStart(now, zone, locale)).pageEquivalents
                GoalProgress(capped(gained, kind.pages), 0, maxOf(0.0, kind.pages - gained), null,
                    kind.pages > 0 && gained >= kind.pages - 1e-9)
            }
            is GoalKind.CompleteSurah -> mastery(index.ayatOfSurah(kind.surah), records, index, null)
            is GoalKind.CompleteJuz -> mastery(index.ayatOfJuz(kind.juz), records, index, null)
            is GoalKind.CompleteQuranBy -> {
                val days = ChronoUnit.DAYS.between(now.atZone(zone).toLocalDate(), kind.date.atZone(zone).toLocalDate()).toInt()
                mastery(index.ayahKeys, records, index, maxOf(0, days))
            }
        }
    }

    private fun capped(value: Double, target: Double) = if (target > 0) (value / target).coerceIn(0.0, 1.0) else 0.0

    private fun mastery(
        keys: List<AyahKey>,
        records: Map<AyahKey, AyahMemorizationRecord>,
        index: QuranIndex,
        remainingDays: Int?,
    ): GoalProgress {
        if (keys.isEmpty()) return GoalProgress(0.0, 0, 0.0, remainingDays, false)
        val open = keys.filter { records[it]?.status != MemorizationStatus.MASTERED }
        return GoalProgress((keys.size - open.size).toDouble() / keys.size, open.size, open.sumOf { index.weight(it) },
            remainingDays, open.isEmpty())
    }
}

/** Reads and writes the JSON iOS stores in `memorization_goals`, e.g. `{"kind":{"completeJuz":{"_0":30}},…}`. */
object MemorizationGoalCodec {
    fun encode(goal: GoalDefinition): JSONObject {
        val (name, value) = when (val kind = goal.kind) {
            is GoalKind.AyatPerDay -> "ayatPerDay" to kind.count
            is GoalKind.PageEquivalentsPerWeek -> "pageEquivalentsPerWeek" to kind.pages
            is GoalKind.CompleteSurah -> "completeSurah" to kind.surah
            is GoalKind.CompleteJuz -> "completeJuz" to kind.juz
            is GoalKind.CompleteQuranBy -> "completeQuranBy" to MemorizationJson.date(kind.date)
        }
        return JSONObject()
            .put("id", goal.id.toString().uppercase())
            .put("kind", JSONObject().put(name, JSONObject().put("_0", value)))
            .put("createdAt", MemorizationJson.date(goal.createdAt))
    }

    fun decode(json: String): GoalDefinition? = runCatching {
        val root = JSONObject(json)
        val kind = root.getJSONObject("kind")
        val name = kind.keys().next()
        val value = kind.getJSONObject(name)
        GoalDefinition(
            id = UUID.fromString(root.getString("id")),
            kind = when (name) {
                "ayatPerDay" -> GoalKind.AyatPerDay(value.getInt("_0"))
                "pageEquivalentsPerWeek" -> GoalKind.PageEquivalentsPerWeek(value.getDouble("_0"))
                "completeSurah" -> GoalKind.CompleteSurah(value.getInt("_0"))
                "completeJuz" -> GoalKind.CompleteJuz(value.getInt("_0"))
                "completeQuranBy" -> GoalKind.CompleteQuranBy(Instant.parse(value.getString("_0")))
                else -> return null
            },
            createdAt = Instant.parse(root.getString("createdAt")),
        )
    }.getOrNull()
}
