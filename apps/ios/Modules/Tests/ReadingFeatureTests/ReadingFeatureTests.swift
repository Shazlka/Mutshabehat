import AppFoundation
import Foundation
import MushafCore
import Observation
import os
import SQLite3
import XCTest
@testable import ReadingFeature

final class ReadingFeatureTests: XCTestCase {
    private var tempDirectories: [URL] = []

    override func tearDown() {
        for dir in tempDirectories {
            try? FileManager.default.removeItem(at: dir)
        }
        tempDirectories.removeAll()
        super.tearDown()
    }

    private func makeTempDirectory() throws -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("ReadingFeatureTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        tempDirectories.append(dir)
        return dir
    }

    private func makeReadingDatabase(in dir: URL, name: String = "reading.sqlite") -> QuranReadingDatabase {
        QuranReadingDatabase(url: dir.appendingPathComponent(name))
    }

    private func makeMockMushafDatabase(in dir: URL) throws -> MushafDatabase {
        let dbURL = dir.appendingPathComponent("mushaf_fixture.sqlite")
        var db: OpaquePointer?
        XCTAssertEqual(sqlite3_open(dbURL.path, &db), SQLITE_OK)
        defer { sqlite3_close(db) }

        let sql = """
        CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
        INSERT INTO meta(key, value) VALUES ('schema_version', '2');

        CREATE TABLE surahs (
            number INTEGER PRIMARY KEY,
            name TEXT NOT NULL,
            ayah_count INTEGER NOT NULL,
            first_page INTEGER NOT NULL,
            last_page INTEGER NOT NULL
        );
        INSERT INTO surahs(number, name, ayah_count, first_page, last_page) VALUES
            (1, 'الفاتحة', 7, 1, 1),
            (2, 'البقرة', 5, 2, 2);

        CREATE TABLE pages (
            number INTEGER PRIMARY KEY,
            first_ayah_key TEXT NOT NULL,
            last_ayah_key TEXT NOT NULL,
            surah_names TEXT NOT NULL,
            juz INTEGER NOT NULL,
            hizb INTEGER NOT NULL,
            rub_in_juz INTEGER NOT NULL
        );
        INSERT INTO pages(number, first_ayah_key, last_ayah_key, surah_names, juz, hizb, rub_in_juz) VALUES
            (1, '1:1', '1:7', 'الفاتحة', 1, 1, 1),
            (2, '2:1', '2:5', 'البقرة', 1, 1, 1);

        CREATE TABLE decorations (
            page INTEGER NOT NULL,
            line INTEGER NOT NULL,
            surah_header INTEGER,
            basmala INTEGER NOT NULL DEFAULT 0
        );

        CREATE TABLE words (
            id TEXT PRIMARY KEY,
            page INTEGER NOT NULL,
            line INTEGER NOT NULL,
            index_in_line INTEGER NOT NULL,
            surah INTEGER NOT NULL,
            ayah INTEGER NOT NULL,
            index_in_ayah INTEGER NOT NULL,
            char_type TEXT NOT NULL,
            glyph TEXT NOT NULL,
            text_uthmani TEXT NOT NULL
        );
        INSERT INTO words(id, page, line, index_in_line, surah, ayah, index_in_ayah, char_type, glyph, text_uthmani) VALUES
            ('1:1:1', 1, 1, 1, 1, 1, 1, 'word', 'g', 'بِسْمِ'),
            ('1:1:2', 1, 1, 2, 1, 1, 2, 'word', 'g', 'اللَّهِ'),
            ('1:2:1', 1, 2, 1, 1, 2, 1, 'word', 'g', 'الْحَمْدُ'),
            ('1:3:1', 1, 3, 1, 1, 3, 1, 'word', 'g', 'الرَّحْمَٰنِ'),
            ('1:4:1', 1, 4, 1, 1, 4, 1, 'word', 'g', 'مَالِكِ'),
            ('1:5:1', 1, 5, 1, 1, 5, 1, 'word', 'g', 'إِيَّاكَ'),
            ('1:6:1', 1, 6, 1, 1, 6, 1, 'word', 'g', 'اهْدِنَا'),
            ('1:7:1', 1, 7, 1, 1, 7, 1, 'word', 'g', 'صِرَاطَ'),
            ('2:1:1', 2, 1, 1, 2, 1, 1, 'word', 'g', 'الم'),
            ('2:2:1', 2, 2, 1, 2, 2, 1, 'word', 'g', 'ذَٰلِكَ'),
            ('2:3:1', 2, 3, 1, 2, 3, 1, 'word', 'g', 'الَّذِينَ'),
            ('2:4:1', 2, 4, 1, 2, 4, 1, 'word', 'g', 'وَالَّذِينَ'),
            ('2:5:1', 2, 5, 1, 2, 5, 1, 'word', 'g', 'أُولَٰئِكَ');
        """
        XCTAssertEqual(sqlite3_exec(db, sql, nil, nil, nil), SQLITE_OK)
        return try MushafDatabase(url: dbURL)
    }

    @MainActor
    private final class MockMetadata: QuranMetadataPort {
        let surahs: [Surah]
        let juzStartPages: [Int: Int]
        let surahAyahCounts: [Int: Int]
        let surahNames: [Int: String]
        private let pagesByNumber: [Int: MushafPage]
        private let pageByAyah: [AyahKey: Int]

        init(mushafDB: MushafDatabase) throws {
            self.surahs = try mushafDB.surahs()
            self.juzStartPages = try mushafDB.juzStartPages()
            self.surahAyahCounts = Dictionary(uniqueKeysWithValues: surahs.map { ($0.number, $0.ayahCount) })
            self.surahNames = Dictionary(uniqueKeysWithValues: surahs.map { ($0.number, $0.name) })
            var pMap: [Int: MushafPage] = [:]
            var aMap: [AyahKey: Int] = [:]
            for s in surahs {
                for p in s.firstPage...s.lastPage {
                    if let page = try? mushafDB.page(p) {
                        pMap[p] = page
                        for word in page.lines.flatMap(\.words) {
                            aMap[word.ayahKey] = p
                        }
                    }
                }
            }
            self.pagesByNumber = pMap
            self.pageByAyah = aMap
        }

        func page(_ number: Int) -> MushafPage? { pagesByNumber[number] }
        func page(of ayah: AyahKey) -> Int? { pageByAyah[ayah] }
        func wordText(surah: Int, ayah: Int, token: Int, near page: Int) -> String? { nil }
    }

    private final class SpyReadingSync: ReadingSyncPort, @unchecked Sendable {
        @MainActor var debouncedCount = 0
        @MainActor var pushCount = 0
        @MainActor func scheduleDebouncedReadingPush() { debouncedCount += 1 }
        @MainActor func pushReadingToICloud() { pushCount += 1 }
    }

    // MARK: - 1. ReadingRepository Tests

    @MainActor
    func testReadingRepositoryReadsAndCloseAndCancellation() async throws {
        let dir = try makeTempDirectory()
        let db = makeReadingDatabase(in: dir)
        let mushafDB = try makeMockMushafDatabase(in: dir)
        let metadata = try MockMetadata(mushafDB: mushafDB)
        let repo = ReadingRepository(database: db)

        let khatma = try await repo.activeKhatma()
        let today = Date()
        let todayKey = SharedDateFormatters.shared.dayKey(from: today)

        _ = try await repo.recordReading(
            khatmaId: khatma.id,
            items: (1...7).map { (surah: 1, ayah: $0, page: 1) },
            at: today,
            pagesCount: 1,
            seconds: 180,
            activityAyahs: { $0 }
        )
        _ = db.addBookmark(type: .ayah, surah: 1, ayah: 1, page: 1, note: "الفاتحة")

        let overview = try await repo.statsOverview(surahAyahCounts: metadata.surahAyahCounts, totalQuranAyahs: 12)
        XCTAssertEqual(overview.totalAyahsReadInCurrentKhatma, 7)
        XCTAssertEqual(overview.totalPagesReadInCurrentKhatma, 1)
        XCTAssertEqual(overview.completedSurahsCount, 1)

        let surahProgress = try await repo.allSurahProgress(surahs: metadata.surahs)
        XCTAssertEqual(surahProgress.count, 2)
        XCTAssertTrue(surahProgress[0].isCompleted)
        XCTAssertFalse(surahProgress[1].isCompleted)

        let weekDays = try await repo.currentWeekReadingDays(asOf: today)
        XCTAssertEqual(weekDays.count, 7)
        XCTAssertEqual(weekDays.last?.dateString, todayKey)
        XCTAssertTrue(weekDays.last?.isRead ?? false)

        let allDays = try await repo.allReadingDays()
        XCTAssertEqual(allDays.map(\.dateString), [todayKey])

        let detail = try await repo.dayDetail(for: todayKey, khatmaId: khatma.id)
        XCTAssertEqual(detail.completedSurahs.map(\.surahNumber), [1])
        XCTAssertEqual(detail.activityEvents.count, 1)

        let bookmarks = try await repo.bookmarks(type: .ayah, query: "الفاتحة")
        XCTAssertEqual(bookmarks.count, 1)

        var pages: [Int: MushafPage] = [:]
        if let p1 = metadata.page(1) { pages[1] = p1 }
        let rowModels = try await repo.buildBookmarkRowModels(
            bookmarks: bookmarks,
            surahNames: metadata.surahNames,
            pagesByNumber: pages,
            language: .arabic
        )
        XCTAssertEqual(rowModels.count, 1)
        XCTAssertEqual(rowModels[0].surahName, "الفاتحة")
        XCTAssertEqual(rowModels[0].ayahPreview, "بِسْمِ اللَّهِ")
        XCTAssertFalse(rowModels[0].formattedDate.isEmpty)

        // Cancelled task fails fast
        let cancelledTask = Task {
            try await Task.sleep(for: .milliseconds(1))
            return try await repo.allReadingDays()
        }
        cancelledTask.cancel()
        do {
            _ = try await cancelledTask.value
            XCTFail("Expected CancellationError")
        } catch is CancellationError {
            // Expected
        }

        // Closed repository throws CancellationError
        await repo.close()
        do {
            _ = try await repo.allReadingDays()
            XCTFail("Expected CancellationError after close()")
        } catch is CancellationError {
            // Expected
        }
    }

    // MARK: - 2. Optimized dayDetail(for:) Tests

    func testOptimizedDayDetailLocalCalendarWindowFiltering() throws {
        let dir = try makeTempDirectory()
        let db = makeReadingDatabase(in: dir)
        let khatma = db.getOrCreateActiveKhatma()

        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = .autoupdatingCurrent

        let targetDayStart = try XCTUnwrap(SharedDateFormatters.shared.parseDayKey("2026-11-25"))
        let prevDayLate = try XCTUnwrap(cal.date(byAdding: .second, value: -30, to: targetDayStart))
        let targetEarly = try XCTUnwrap(cal.date(byAdding: .second, value: 30, to: targetDayStart))
        let targetNoon = try XCTUnwrap(cal.date(byAdding: .hour, value: 12, to: targetDayStart))
        let nextDayStart = try XCTUnwrap(cal.date(byAdding: .day, value: 1, to: targetDayStart))
        let targetVeryLate = try XCTUnwrap(cal.date(byAdding: .second, value: -30, to: nextDayStart))
        let nextDayEarly = try XCTUnwrap(cal.date(byAdding: .second, value: 30, to: nextDayStart))

        // Record ayahs across boundary timestamps
        _ = db.recordReading(khatmaId: khatma.id, items: [(1, 1, 1)], at: prevDayLate, pagesCount: 1, seconds: 60) { $0 }
        _ = db.recordReading(khatmaId: khatma.id, items: [(1, 2, 1)], at: targetEarly, pagesCount: 1, seconds: 60) { $0 }
        _ = db.recordReading(khatmaId: khatma.id, items: [(1, 3, 1)], at: targetNoon, pagesCount: 1, seconds: 60) { $0 }
        _ = db.recordReading(khatmaId: khatma.id, items: [(2, 1, 2)], at: targetVeryLate, pagesCount: 1, seconds: 60) { $0 }
        _ = db.recordReading(khatmaId: khatma.id, items: [(2, 2, 2)], at: nextDayEarly, pagesCount: 1, seconds: 60) { $0 }

        let detail = db.dayDetail(for: "2026-11-25", khatmaId: khatma.id)
        XCTAssertEqual(detail.completedSurahs.map(\.surahNumber), [1, 2])
        XCTAssertEqual(detail.completedSurahs[0].ayahs, [2, 3])
        XCTAssertEqual(detail.completedSurahs[1].ayahs, [1])

        // Invalid date string yields empty completedSurahs cleanly
        let invalidDetail = db.dayDetail(for: "not-a-date", khatmaId: khatma.id)
        XCTAssertTrue(invalidDetail.completedSurahs.isEmpty)
    }

    // MARK: - 3. CloudDatasetStoragePort Tests

    func testQuranReadingDatabaseCloudSnapshotPort() throws {
        let dir = try makeTempDirectory()
        let dbA = makeReadingDatabase(in: dir, name: "a.sqlite")
        let dbB = makeReadingDatabase(in: dir, name: "b.sqlite")

        XCTAssertEqual(dbA.dataset, .khatma)
        let kA = dbA.getOrCreateActiveKhatma()
        _ = dbA.recordReadAyahs(khatmaId: kA.id, items: [(1, 1, 1), (1, 2, 1)])

        let snapshotA = try dbA.cloudSnapshot()
        let snapshotB = try dbB.cloudSnapshot(replacing: snapshotA, current: nil)
        XCTAssertEqual(snapshotB["khatma_read_ayahs"]?.count, 2)
        XCTAssertEqual(dbB.readAyahsCount(khatmaId: kA.id), 2)
    }

    // MARK: - 4. ReadingTracker @Observable, pageSessionID, bookmarksVersion & Unified Manual Session Tests

    @MainActor
    func testReadingTrackerObservableGranularityAndPageSessionIDGuard() async throws {
        let dir = try makeTempDirectory()
        let db = makeReadingDatabase(in: dir)
        let mushafDB = try makeMockMushafDatabase(in: dir)
        let metadata = try MockMetadata(mushafDB: mushafDB)
        let spy = SpyReadingSync()
        let tracker = ReadingTracker(database: db, sync: spy)

        // Track bookmarksVersion & showingKhatmaCelebration via Observation
        let unrelatedInvalidations = OSAllocatedUnfairLock(initialState: 0)
        withObservationTracking {
            _ = tracker.bookmarksVersion
            _ = tracker.showingKhatmaCelebration
        } onChange: {
            unrelatedInvalidations.withLock { $0 += 1 }
        }

        // Start page 1 -> session1
        tracker.pageDidChange(to: 1, metadata: metadata)
        let session1 = tracker.currentPageSessionID

        // Turn to page 2 -> session2 > session1
        tracker.pageDidChange(to: 2, metadata: metadata)
        let session2 = tracker.currentPageSessionID
        XCTAssertGreaterThan(session2, session1)

        // Attempt a suspended dwell write from session1 while currently on session2 -> must be rejected
        let staleCredited = await tracker.recordDwellAyahs(
            [(surah: 1, ayah: 1, page: 1)],
            expectedSessionID: session1,
            totalQuranAyahs: 12,
            isFullPage: true,
            seconds: 30
        )
        XCTAssertFalse(staleCredited)
        XCTAssertEqual(tracker.totalAyahsRead, 0)

        // Valid dwell write for active session2 -> must succeed and update totalAyahsRead
        let validCredited = await tracker.recordDwellAyahs(
            [(surah: 2, ayah: 1, page: 2)],
            expectedSessionID: session2,
            totalQuranAyahs: 12,
            isFullPage: false,
            seconds: 5
        )
        XCTAssertTrue(validCredited)
        XCTAssertEqual(tracker.totalAyahsRead, 1)
        // Updating totalAyahsRead / khatmaPercent must NOT invalidate observers of bookmarksVersion / showingKhatmaCelebration
        XCTAssertEqual(unrelatedInvalidations.withLock { $0 }, 0)

        // Bookmarks increment bookmarksVersion and notify observers
        let v0 = tracker.bookmarksVersion
        tracker.toggleAyahBookmark(surah: 1, ayah: 1, page: 1)
        XCTAssertEqual(tracker.bookmarksVersion, v0 + 1)
        XCTAssertEqual(unrelatedInvalidations.withLock { $0 }, 1)
    }

    @MainActor
    func testReadingTrackerManualSessionAndAdditionHelpers() throws {
        let dir = try makeTempDirectory()
        let db = makeReadingDatabase(in: dir)
        let mushafDB = try makeMockMushafDatabase(in: dir)
        let metadata = try MockMetadata(mushafDB: mushafDB)
        let spy = SpyReadingSync()
        let tracker = ReadingTracker(database: db, sync: spy)

        let staged = tracker.buildManualSessionAddition(
            fromSurah: 1,
            fromAyah: 1,
            toSurah: 1,
            toAyah: 7,
            durationMinutes: 10,
            label: "الفاتحة",
            metadata: metadata
        )
        XCTAssertEqual(staged?.items.count, 7)
        XCTAssertEqual(staged?.pageCount, 1)

        let stagedPage = tracker.buildManualPageRangeAddition(
            fromPage: 2,
            toPage: 2,
            durationMinutes: 5,
            label: "صفحة 2",
            metadata: metadata
        )
        XCTAssertEqual(stagedPage?.items.count, 5)
        XCTAssertEqual(stagedPage?.pageCount, 1)

        let recorded = tracker.recordManualSession(
            fromSurah: 1,
            fromAyah: 1,
            toSurah: 1,
            toAyah: 7,
            sessionDate: Date(),
            durationMinutes: 10,
            fromMemory: true,
            metadata: metadata
        )
        XCTAssertEqual(recorded, 7)
        XCTAssertEqual(spy.pushCount, 1)
    }

    // MARK: - 5. DailyReadingChartPoint & ReadingChartSummary Tests

    func testDailyReadingChartPointAndSummaryComputation() throws {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = .autoupdatingCurrent
        let today = try XCTUnwrap(SharedDateFormatters.shared.parseDayKey("2026-11-13"))

        let records = [
            ReadingDayRecord(dateString: "2026-11-13", ayahsRead: 100, pagesRead: 20, secondsRead: 1200, lastReadAt: today),
            ReadingDayRecord(dateString: "2026-11-11", ayahsRead: 50, pagesRead: 0, secondsRead: 300, lastReadAt: today),
            ReadingDayRecord(dateString: "2026-11-01", ayahsRead: 999, pagesRead: 99, secondsRead: 999, lastReadAt: today),
        ]

        let points = DailyReadingChartPoint.points(for: .days7, from: records, today: today, calendar: cal)
        XCTAssertEqual(points.map(\.dateString), [
            "2026-11-07", "2026-11-08", "2026-11-09", "2026-11-10", "2026-11-11", "2026-11-12", "2026-11-13",
        ])
        XCTAssertEqual(points.map(\.ayahs), [0, 0, 0, 0, 50, 0, 100])
        XCTAssertEqual(points.map(\.pages), [0, 0, 0, 0, 0, 0, 20])
        XCTAssertEqual(points[4].juz, 50.0 / DailyReadingChartPoint.ayahsPerJuz, accuracy: 0.0001)
        XCTAssertEqual(points[6].juz, 20.0 / DailyReadingChartPoint.pagesPerJuz, accuracy: 0.0001)

        let summary = ReadingChartSummary(points: points, metric: .pages)
        XCTAssertEqual(summary.total, 20)
        XCTAssertEqual(summary.average, 20.0 / 7.0, accuracy: 0.0001)
        XCTAssertEqual(summary.peak, 20)
        XCTAssertEqual(summary.axisMaximum(for: .pages), 23)

        XCTAssertEqual(ReadingChartMetric.pages.formatted(20, isArabic: true), "٢٠ صفحة")
        XCTAssertEqual(ReadingChartMetric.juz.formatted(1.5, isArabic: false), "1.5 juz’")
    }
}
