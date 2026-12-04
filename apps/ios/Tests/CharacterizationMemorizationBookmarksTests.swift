import Foundation
import MushafCore
import XCTest
@testable import Mutshabehat

@MainActor
final class CharacterizationMemorizationBookmarksTests: XCTestCase {
    private var directory: URL!
    private var now = Date(epochMilliseconds: 1_799_712_000_000)

    private var utcCalendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        return calendar
    }

    /// Four ayat on page 1 and two on page 2, all in juz 1.
    private let index = QuranIndex(
        rows: (1...4).map { AyahLayoutRow(key: AyahKey(surah: 1, ayah: $0), page: 1, wordCount: 3) }
            + (1...2).map { AyahLayoutRow(key: AyahKey(surah: 2, ayah: $0), page: 2, wordCount: 3) },
        pageJuz: [1: 1, 2: 1]
    )

    override func setUp() async throws {
        try await super.setUp()
        directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("characterization-memo-bookmarks-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: directory)
        try await super.tearDown()
    }

    private func readingDatabase() -> QuranReadingDatabase {
        QuranReadingDatabase(url: directory.appendingPathComponent("reading.sqlite"))
    }

    private func memorizationStore() -> MemorizationStore {
        MemorizationStore(
            database: MemorizationDatabase(url: directory.appendingPathComponent("memorization.sqlite")),
            index: index,
            clock: { [unowned self] in self.now },
            calendar: utcCalendar,
            defaults: UserDefaults(suiteName: "characterization-\(UUID().uuidString)")!
        )
    }

    func test_togglePageBookmark_addsThenRemovesThePage() {
        let tracker = ReadingTracker(database: readingDatabase())

        tracker.togglePageBookmark(page: 42, surah: 2, ayah: 255)

        XCTAssertTrue(tracker.isPageBookmarked(page: 42))
        XCTAssertEqual(tracker.allBookmarks(type: .page).map(\.page), [42])
        XCTAssertEqual(tracker.bookmarkedPages, [42])

        tracker.togglePageBookmark(page: 42, surah: 2, ayah: 255)

        XCTAssertFalse(tracker.isPageBookmarked(page: 42))
        XCTAssertTrue(tracker.allBookmarks(type: .page).isEmpty)
        XCTAssertTrue(tracker.bookmarkedPages.isEmpty)
    }

    func test_allBookmarks_returnsThreeSeededBookmarksNewestFirst() {
        let database = readingDatabase()
        let oldest = Date(epochMilliseconds: 1_700_000_000_000)
        database.addBookmark(type: .page, surah: 1, ayah: 1, page: 10, createdAt: oldest)
        database.addBookmark(type: .ayah, surah: 2, ayah: 20, page: 20,
                             createdAt: oldest.addingTimeInterval(60))
        database.addBookmark(type: .page, surah: 3, ayah: 30, page: 30,
                             createdAt: oldest.addingTimeInterval(120))

        let bookmarks = ReadingTracker(database: database).allBookmarks()

        XCTAssertEqual(bookmarks.map(\.page), [30, 20, 10])
        XCTAssertEqual(bookmarks.map(\.type), [.page, .ayah, .page])
    }

    func test_pageBookmark_survivesReloadingTrackerFromTheDatabase() {
        let firstTracker = ReadingTracker(database: readingDatabase())
        firstTracker.togglePageBookmark(page: 77, surah: 5, ayah: 1, note: "resume here")
        XCTAssertTrue(firstTracker.isPageBookmarked(page: 77))

        let reloadedTracker = ReadingTracker(database: readingDatabase())

        XCTAssertTrue(reloadedTracker.isPageBookmarked(page: 77))
        XCTAssertEqual(reloadedTracker.bookmarkedPages, [77])
        XCTAssertEqual(reloadedTracker.allBookmarks(type: .page).first?.note, "resume here")
    }

    func test_seededMemorizationQueries_reportExactCountsTotalsAndStreak() throws {
        let store = memorizationStore()
        now = Date(epochMilliseconds: 1_799_539_200_000)
        _ = try store.update(.ayahRange(surah: 1, from: 1, to: 1), label: "day one", status: .mastered)
        now = now.addingTimeInterval(86_400)
        _ = try store.update(.ayahRange(surah: 1, from: 2, to: 3), label: "day two", status: .mastered)
        now = now.addingTimeInterval(86_400)
        _ = try store.update(.ayahRange(surah: 1, from: 4, to: 4), label: "day three", status: .mastered)

        let snapshot = store.snapshot

        XCTAssertEqual(snapshot.totalAyahs, 6)
        XCTAssertEqual(snapshot.counts[.mastered], 4)
        XCTAssertEqual(snapshot.counts[.notMemorized], 2)
        XCTAssertEqual(snapshot.canReciteCount, 4)
        XCTAssertEqual(snapshot.strictPercent, 4.0 / 6.0 * 100.0, accuracy: 1e-9)
        XCTAssertEqual(snapshot.completedSurahs, 1)
        XCTAssertEqual(snapshot.partialSurahs, 0)
        XCTAssertEqual(snapshot.completedJuz, 0)
        XCTAssertEqual(snapshot.pagesFullyMastered, 1)
        XCTAssertEqual(snapshot.pageEquivalentMastered, 1, accuracy: 1e-9)
        XCTAssertEqual(store.streak, StreakSummary(current: 3, longest: 3))
    }

    func test_seededHistoryQueries_returnNewestBatchesWithExactCountsAndTransitions() throws {
        let store = memorizationStore()
        now = Date(epochMilliseconds: 1_799_539_200_000)
        _ = try store.update(.ayahRange(surah: 1, from: 1, to: 1), label: "first", status: .mastered)
        now = now.addingTimeInterval(60)
        _ = try store.update(.ayahRange(surah: 1, from: 2, to: 3), label: "second", status: .mastered)
        now = now.addingTimeInterval(60)
        _ = try store.update(.ayahRange(surah: 1, from: 4, to: 4), label: "third", status: .mastered)

        let batches = store.batches(limit: 200)

        XCTAssertEqual(batches.map(\.label), ["third", "second", "first"])
        XCTAssertEqual(batches.map(\.ayahCount), [1, 2, 1])
        XCTAssertEqual(batches.reduce(0) { $0 + $1.ayahCount }, 4)
        XCTAssertEqual(store.events(since: nil).count, 4)
        let transition = MemorizationHistorySummary.dominantTransition(events: store.events(batchID: batches[1].id))
        XCTAssertEqual(transition?.from, .notMemorized)
        XCTAssertEqual(transition?.to, .mastered)
    }

    func test_seededGoalProgress_reportsDailyAndSurahProgressExactly() throws {
        let store = memorizationStore()
        now = Date(epochMilliseconds: 1_799_539_200_000)
        _ = try store.update(.ayahRange(surah: 1, from: 1, to: 1), label: "yesterday", status: .mastered)
        now = now.addingTimeInterval(86_400)
        _ = try store.update(.ayahRange(surah: 1, from: 2, to: 3), label: "today", status: .mastered)
        try store.addGoal(.ayatPerDay(4))
        try store.addGoal(.completeSurah(1))

        let goals = store.goals
        let dailyGoal = try XCTUnwrap(goals.first { goal in
            if case .ayatPerDay = goal.kind { return true }
            return false
        })
        let surahGoal = try XCTUnwrap(goals.first { goal in
            if case .completeSurah = goal.kind { return true }
            return false
        })
        let daily = store.goalProgress(dailyGoal)
        let surah = store.goalProgress(surahGoal)

        XCTAssertEqual(daily.fraction, 0.5, accuracy: 1e-9)
        XCTAssertEqual(daily.remainingAyat, 2)
        XCTAssertEqual(daily.remainingPageEquivalents, 0, accuracy: 1e-9)
        XCTAssertFalse(daily.isReached)
        XCTAssertEqual(surah.fraction, 0.75, accuracy: 1e-9)
        XCTAssertEqual(surah.remainingAyat, 1)
        XCTAssertEqual(surah.remainingPageEquivalents, 0.25, accuracy: 1e-9)
        XCTAssertFalse(surah.isReached)
    }
}
