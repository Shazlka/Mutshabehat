package com.shazlka.qiraat.memorization

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.shazlka.qiraat.core.AyahKey
import com.shazlka.qiraat.core.MushafDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class MemorizationParityLogicTest {
    private lateinit var databaseFile: File
    private lateinit var database: MushafDatabase
    private lateinit var index: QuranIndex
    private val now = Instant.parse("2026-12-05T12:00:00Z")

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        databaseFile = File(context.cacheDir, "memo-parity-${System.nanoTime()}.sqlite")
        context.assets.open("data/mushaf.sqlite").use { input -> databaseFile.outputStream().use(input::copyTo) }
        database = MushafDatabase.open(databaseFile)
        index = QuranIndex.load(database)
    }

    @After
    fun tearDown() {
        database.close()
        databaseFile.delete()
    }

    private fun record(
        key: AyahKey,
        status: MemorizationStatus,
        learning: Boolean = false,
        nextReviewAt: Instant? = null,
    ) = AyahMemorizationRecord.blank(key, now.minusSeconds(86_400)).copy(
        status = status,
        isCurrentlyLearning = learning,
        nextReviewAt = nextReviewAt,
    )

    @Test
    fun iOSGoldenEmptyAndFatihaTotalsMatch() {
        val empty = MemorizationStatisticsService.snapshot(emptyMap(), index)
        assertEquals(6_236, empty.totalAyahs)
        assertEquals(6_236, empty.counts[MemorizationStatus.NOT_MEMORIZED])
        assertEquals(114, empty.surahs.size)
        assertEquals(604, empty.pages.size)

        val fatiha = index.ayatOfSurah(1).associateWith { record(it, MemorizationStatus.MASTERED) }
        val result = MemorizationStatisticsService.snapshot(fatiha, index)
        assertEquals(7, result.counts[MemorizationStatus.MASTERED])
        assertEquals(1, result.completedSurahs)
        assertEquals(7.0 / 6_236.0 * 100.0, result.strictPercent, 1e-9)
    }

    @Test
    fun iOSGoldenWeightedLearningAndWeakestPageMatch() {
        val keys = index.ayatOfSurah(1)
        val rows = keys.associateWith { record(it, MemorizationStatus.NOT_MEMORIZED) }.toMutableMap()
        rows[keys[0]] = record(keys[0], MemorizationStatus.MASTERED)
        rows[keys[1]] = record(keys[1], MemorizationStatus.MEMORIZED_WITH_ERRORS)
        rows[keys[2]] = record(keys[2], MemorizationStatus.NEEDS_MUSHAF)
        val result = MemorizationStatisticsService.snapshot(rows, index)
        assertEquals(2.15 / 7.0 * 100.0, result.surahs.first().learningPercent, 1e-9)

        val pageKeys = index.ayatOnPage(50)
        val pageRows = pageKeys.associateWith { record(it, MemorizationStatus.MASTERED) }.toMutableMap()
        assertEquals(MemorizationStatus.MASTERED, MemorizationStatisticsService.pageProgress(50, pageRows, index).state)
        pageRows[pageKeys.first()] = record(pageKeys.first(), MemorizationStatus.NEEDS_MUSHAF)
        assertEquals(MemorizationStatus.NEEDS_MUSHAF, MemorizationStatisticsService.pageProgress(50, pageRows, index).state)
        pageRows[pageKeys.last()] = record(pageKeys.last(), MemorizationStatus.NOT_MEMORIZED)
        assertEquals(MemorizationStatus.NOT_MEMORIZED, MemorizationStatisticsService.pageProgress(50, pageRows, index).state)
    }

    @Test
    fun iOSGoldenWholeQuranPageEquivalentMatches() {
        val all = index.ayahKeys.associateWith { record(it, MemorizationStatus.MASTERED) }
        val result = MemorizationStatisticsService.snapshot(all, index)
        assertEquals(604.0, result.pageEquivalentMastered, 1e-6)
        assertEquals(604, result.pagesFullyMastered)
        assertEquals(114, result.completedSurahs)
        assertEquals(30, result.completedJuz)
    }

    @Test
    fun filtersAndDueReviewFollowIOSRules() {
        val first = AyahKey(1, 1)
        val second = AyahKey(1, 2)
        val records = mapOf(
            first to record(first, MemorizationStatus.MASTERED, nextReviewAt = now.minusSeconds(1)),
            second to record(second, MemorizationStatus.NEEDS_MUSHAF, learning = true),
        )
        assertEquals(listOf(first), MemorizationParityQuery.ayat(MemorizationAyahFilter.DUE_FOR_REVIEW, records, index, now))
        assertEquals(listOf(second), MemorizationParityQuery.ayat(MemorizationAyahFilter.CURRENTLY_LEARNING, records, index, now))
        assertTrue(MemorizationParityQuery.ayat(MemorizationAyahFilter.NOT_MEMORIZED, records, index, now).contains(AyahKey(1, 3)))
        assertFalse(MemorizationParityQuery.dueAyat(records, now).contains(second))
    }

    @Test
    fun selectionParserMatchesIOSExamples() {
        val names = mapOf(2 to "البقرة", 3 to "آل عمران", 36 to "يس", 112 to "الإخلاص")
        fun parse(text: String) = SelectionParser.parse(text, names, index)
        assertEquals(SelectionTarget.Ayah(AyahKey(2, 255)), parse("البقرة ٢٥٥"))
        assertEquals(SelectionTarget.Ayah(AyahKey(2, 255)), parse("  البقره   255  "))
        assertEquals(SelectionTarget.SurahDetail(36), parse("سورة يس"))
        assertEquals(SelectionTarget.Ayah(AyahKey(3, 10)), parse("آل عمران 10"))
        assertEquals(SelectionTarget.SurahDetail(112), parse("الاخلاص"))
        assertEquals(SelectionTarget.Page(42), parse("ص 42"))
        assertEquals(SelectionTarget.Juz(30), parse("الجزء ۳۰"))
        listOf("", "xyz", "صفحة 700", "صفحة 0", "الجزء 31", "البقرة 300", "البقرة 0").forEach { assertEquals(null, parse(it)) }
    }

    @Test
    fun updateSheetPreselectionKeepsCrossSurahRanges() {
        val span = MemorizationSelection.Span(AyahKey(1, 5), AyahKey(2, 3))
        assertEquals(span, UpdateValues.from(span).selection())
        val due = MemorizationSelection.Ayat(setOf(AyahKey(2, 1)))
        assertEquals(due, UpdateValues.from(due).selection())
        assertEquals(
            MemorizationSelection.AyahRange(2, 3, 9),
            UpdateValues.from(MemorizationSelection.Span(AyahKey(2, 9), AyahKey(2, 3))).selection(),
        )
    }

    private fun event(key: AyahKey, at: Instant, before: MemorizationStatus?, after: MemorizationStatus) =
        ChangeEvent(UUID.randomUUID(), key.surah, key.ayah, at, before?.let { record(key, it) }, record(key, after))

    @Test
    fun gainsAreTheNetChangeNotTheSumOfBatches() {
        val up = AyahKey(2, 1)
        val bounced = AyahKey(2, 2)
        val records = mapOf(
            up to record(up, MemorizationStatus.MASTERED),
            bounced to record(bounced, MemorizationStatus.NOT_MEMORIZED),
        )
        val events = listOf(
            event(up, now.minusSeconds(300), null, MemorizationStatus.MASTERED),
            event(bounced, now.minusSeconds(200), null, MemorizationStatus.MASTERED),
            event(bounced, now.minusSeconds(100), MemorizationStatus.MASTERED, MemorizationStatus.NOT_MEMORIZED),
        )
        val gains = MemorizationHistoryAnalytics.gains(now.minusSeconds(400), now, records, events, index)
        assertEquals(1, gains.newAyat)
        assertEquals(index.weight(up), gains.pageEquivalents, 1e-9)

        val series = MemorizationHistoryAnalytics.series(ProgressRange.DAYS7, now, records, events, index, ZoneOffset.UTC)
        assertEquals(7, series.size)
        assertEquals(0.0, series.first().strictPercent, 1e-9)
        assertEquals(1.0 / 6_236 * 100, series.last().strictPercent, 1e-9)
    }

    @Test
    fun goalsStoredByIOSDecodeAndMeasure() {
        val goal = MemorizationGoalCodec.decode(
            """{"createdAt":"2026-12-01T10:00:00.000Z","id":"6F9619FF-8B86-D011-B42D-00C04FC964FF","kind":{"completeSurah":{"_0":1}}}""",
        )!!
        assertEquals(GoalKind.CompleteSurah(1), goal.kind)
        val records = index.ayatOfSurah(1).take(3).associateWith { record(it, MemorizationStatus.MASTERED) }
        val progress = MemorizationGoalEngine.progress(goal, records, emptyList(), index, now, ZoneOffset.UTC)
        assertEquals(3.0 / 7.0, progress.fraction, 1e-9)
        assertEquals(4, progress.remainingAyat)
        assertEquals(null, MemorizationGoalCodec.decode("not json"))
    }

    @Test
    fun currentPositionAndReadQueriesLeaveRowsUntouched() {
        val file = File(databaseFile.parentFile, "memo-store-${System.nanoTime()}.sqlite")
        SQLiteMemorizationDatabase.open(file).use { memo ->
            val store = MemorizationStore(memo, index, clock = { now })
            var changes = 0
            store.onDataChanged = { changes++ }
            store.update(MemorizationSelection.Surah(1), "الفاتحة", MemorizationStatus.MASTERED)
            val rows = memo.loadRecords()
            store.currentPosition = AyahKey(1, 1) to AyahKey(1, 7)
            assertEquals(AyahKey(1, 1) to AyahKey(1, 7), store.currentPosition)
            assertEquals("1:1", memo.meta("current_from"))
            assertEquals(2, changes)
            assertEquals(7, memo.statusEventsSince(now).size)
            assertEquals(0, memo.statusEventsSince(now.plusMillis(1)).size)
            assertEquals(7, memo.statusEventsSince(null).size)
            assertTrue(store.goals.isEmpty())
            assertEquals(rows, memo.loadRecords())
        }
        file.delete()
    }

    @Test
    fun detailRulesAndDaysSinceReviewFollowIOS() {
        val reviewed = record(AyahKey(1, 1), MemorizationStatus.MASTERED, nextReviewAt = now.minusSeconds(3_600))
            .copy(reviewStrength = ReviewStrength.STRONG, lastReviewedAt = now.minusSeconds(90_000))
        assertEquals(ReviewStrength.NEEDS_REVIEW, MemorizationDetailRules.displayedStrength(reviewed, now))
        assertEquals(ReviewStrength.WEAK, MemorizationDetailRules.displayedStrength(reviewed, now.plusSeconds(400_000)))
        val runs = MemorizationDetailRules.runs(1, mapOf(AyahKey(1, 1) to reviewed), index)
        assertEquals(listOf(AyahRun(MemorizationStatus.MASTERED, 1, 1), AyahRun(MemorizationStatus.NOT_MEMORIZED, 2, 7)), runs)
        // Whole 24-hour days, not calendar-date changes.
        val suggestion = SuggestionEngine.suggest(mapOf(AyahKey(1, 1) to reviewed), index, now) as Suggestion.Review
        assertEquals(1, suggestion.daysSinceReview)
        val recent = reviewed.copy(lastReviewedAt = now.minusSeconds(80_000))
        assertEquals(0, (SuggestionEngine.suggest(mapOf(AyahKey(1, 1) to recent), index, now) as Suggestion.Review).daysSinceReview)
    }
}
