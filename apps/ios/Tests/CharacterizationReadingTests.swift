import Foundation
import MushafCore
import XCTest
@testable import Mutshabehat

final class CharacterizationReadingTests: XCTestCase {
    @MainActor
    func testKhatmaCelebrationAppearsOnceForEachCompletedKhatma() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        let tracker = ReadingTracker(database: fixture.database)
        let library = try MushafLibrary()

        seedEverySurahExcept114(in: fixture.database, khatmaID: tracker.activeKhatma.id, library: library)
        tracker.markSurahCompleted(114, library: library)

        XCTAssertTrue(tracker.showingKhatmaCelebration)
        XCTAssertEqual(fixture.database.completedKhatmasCount(), 1)
        XCTAssertEqual(tracker.activeKhatma.khatmaNumber, 2)

        tracker.showingKhatmaCelebration = false
        tracker.pageDidChange(to: 2, library: library)
        tracker.pageDidChange(to: 3, library: library)

        XCTAssertFalse(tracker.showingKhatmaCelebration)
        XCTAssertEqual(fixture.database.completedKhatmasCount(), 1)

        tracker.flushCurrentPageDwell(library: library)
        seedEverySurahExcept114(in: fixture.database, khatmaID: tracker.activeKhatma.id, library: library)
        tracker.markSurahCompleted(114, library: library)

        XCTAssertTrue(tracker.showingKhatmaCelebration)
        XCTAssertEqual(fixture.database.completedKhatmasCount(), 2)
        XCTAssertEqual(tracker.activeKhatma.khatmaNumber, 3)
    }

    func testDayDetailReturnsSeededTotalsAndNewestSessionFirst() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        let khatma = fixture.database.getOrCreateActiveKhatma()
        let day = try XCTUnwrap(QuranReadingDatabase.dayFormatter.date(from: "2026-11-25"))
        let firstSession = day.addingTimeInterval(9 * 3_600 + 15 * 60)
        let secondSession = day.addingTimeInterval(18 * 3_600 + 45 * 60)

        XCTAssertEqual(
            fixture.database.recordReading(
                khatmaId: khatma.id,
                items: (1...7).map { (surah: 1, ayah: $0, page: 1) },
                at: firstSession,
                pagesCount: 1,
                seconds: 600,
                activityAyahs: { $0 }
            ),
            7
        )
        XCTAssertEqual(
            fixture.database.recordReading(
                khatmaId: khatma.id,
                items: (1...5).map { (surah: 2, ayah: $0, page: 2) },
                at: secondSession,
                pagesCount: 2,
                seconds: 900,
                activityAyahs: { $0 }
            ),
            5
        )

        let detail = fixture.database.dayDetail(for: "2026-11-25", khatmaId: khatma.id)

        XCTAssertEqual(detail.summary?.ayahsRead, 12)
        XCTAssertEqual(detail.summary?.pagesRead, 3)
        XCTAssertEqual(detail.summary?.secondsRead, 1_500)
        XCTAssertEqual(detail.activityEvents.map(\.ayahsRead), [5, 7])
        XCTAssertEqual(detail.activityEvents.map(\.pagesRead), [2, 1])
        XCTAssertEqual(detail.activityEvents.map(\.secondsRead), [900, 600])
        XCTAssertEqual(detail.activityEvents.map(\.recordedAt), [secondSession, firstSession])
    }

    @MainActor
    func testPageDidChangeFlushesPreviousPageDwellBeforePublishingUpdatedStatsAndSyncing() throws {
        @MainActor
        final class SyncSpy: ReadingSyncing {
            var events: [String] = []
            var onSchedule: (@MainActor () -> Void)?

            func scheduleDebouncedReadingPush() {
                events.append("schedule")
                onSchedule?()
            }

            func pushReadingToICloud() {
                events.append("push")
            }
        }

        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        let library = try MushafLibrary()
        let spy = SyncSpy()
        let tracker = ReadingTracker(database: fixture.database, sync: spy)
        let page = pageWithMostAyahs(in: library)
        let orderedAyahs = uniqueAyahs(on: page, in: library)
        XCTAssertGreaterThanOrEqual(orderedAyahs.count, 15, "The fixture needs a dense page to earn credit within the test's short dwell window")

        var summarySeenWhenScheduled: ReadingDayRecord?
        var streakSeenWhenScheduled: Int?
        spy.onSchedule = {
            let dateString = QuranReadingDatabase.dayFormatter.string(from: Date())
            summarySeenWhenScheduled = fixture.database.dayDetail(
                for: dateString,
                khatmaId: tracker.activeKhatma.id
            ).summary
            streakSeenWhenScheduled = tracker.currentStreak
        }

        tracker.pageDidChange(to: page, library: library)
        Thread.sleep(forTimeInterval: 2.2)
        tracker.pageDidChange(to: page == 604 ? 603 : page + 1, library: library)

        let readBySurah = Dictionary(uniqueKeysWithValues: Set(orderedAyahs.map(\.surah)).map { surah in
            (
                surah,
                fixture.database.allReadAyahsForSurah(khatmaId: tracker.activeKhatma.id, surah: surah)
            )
        })
        let actuallyRead = orderedAyahs.filter { key in
            readBySurah[key.surah]?.contains(key.ayah) == true
        }

        XCTAssertFalse(actuallyRead.isEmpty)
        XCTAssertLessThan(actuallyRead.count, orderedAyahs.count)
        XCTAssertEqual(actuallyRead, Array(orderedAyahs.prefix(actuallyRead.count)))
        XCTAssertEqual(summarySeenWhenScheduled?.ayahsRead, actuallyRead.count)
        XCTAssertEqual(summarySeenWhenScheduled?.pagesRead, 0)
        XCTAssertGreaterThanOrEqual(summarySeenWhenScheduled?.secondsRead ?? 0, 2)
        XCTAssertEqual(streakSeenWhenScheduled, 1)
        XCTAssertEqual(tracker.currentStreak, 1)
        XCTAssertEqual(tracker.totalReadingDays, 1)
        XCTAssertEqual(spy.events, ["schedule", "push"])

        tracker.flushCurrentPageDwell(library: library)
    }

    func testReadingPositionPersistsLastPageKeyAcrossFreshInstances() throws {
        let suiteName = "CharacterizationReadingTests-\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suiteName))
        defaults.removePersistentDomain(forName: suiteName)
        defer { defaults.removePersistentDomain(forName: suiteName) }

        ReadingPosition(defaults: defaults).page = 417

        XCTAssertEqual(defaults.integer(forKey: "mushaf1441:last-page:v1"), 417)
        XCTAssertEqual(ReadingPosition.key, "mushaf1441:last-page:v1")
        XCTAssertEqual(ReadingPosition(defaults: defaults).page, 417)
    }

    private func makeFixture() throws -> (database: QuranReadingDatabase, cleanup: () -> Void) {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("characterization-reading-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let database = QuranReadingDatabase(url: directory.appendingPathComponent("reading.sqlite"))
        return (database, { try? FileManager.default.removeItem(at: directory) })
    }

    @MainActor
    private func seedEverySurahExcept114(
        in database: QuranReadingDatabase,
        khatmaID: String,
        library: MushafLibrary
    ) {
        let items = library.surahs
            .filter { $0.number != 114 }
            .flatMap { surah in
                (1...surah.ayahCount).map { ayah in
                    (
                        surah: surah.number,
                        ayah: ayah,
                        page: library.page(of: AyahKey(surah: surah.number, ayah: ayah)) ?? surah.firstPage
                    )
                }
            }
        XCTAssertEqual(database.recordReadAyahs(khatmaId: khatmaID, items: items), items.count)
    }

    @MainActor private func pageWithMostAyahs(in library: MushafLibrary) -> Int {
        (1...604).max { uniqueAyahs(on: $0, in: library).count < uniqueAyahs(on: $1, in: library).count } ?? 1
    }

    @MainActor private func uniqueAyahs(on page: Int, in library: MushafLibrary) -> [AyahKey] {
        guard let mushafPage = library.page(page) else { return [] }
        var seen = Set<AyahKey>()
        var result: [AyahKey] = []
        for line in mushafPage.lines {
            for word in line.words where seen.insert(word.ayahKey).inserted {
                result.append(word.ayahKey)
            }
        }
        return result
    }
}
