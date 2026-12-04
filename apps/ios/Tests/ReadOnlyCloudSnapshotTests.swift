import Foundation
import MushafCore
import XCTest
@testable import Mutshabehat

@MainActor
final class ReadOnlyCloudSnapshotTests: XCTestCase {
    private var directory: URL!

    override func setUp() async throws {
        try await super.setUp()
        directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("read-only-cloud-snapshot-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: directory)
        try await super.tearDown()
    }

    func testReadingGoldenSnapshotExactlyMatchesLockedCaptureAndFingerprint() throws {
        let database = readingDatabase()
        seedReadingDatabase(database)

        let locked = try database.cloudSnapshot()
        let readOnly = try database.readOnlyCloudSnapshot()

        XCTAssertFalse(locked["reading_deletions", default: []].isEmpty)
        // `reading_days_legacy` has no writer in the app any more; capture reads every table the same way.
        XCTAssertEqual(ProgressDataset.khatma.tables.filter { $0 != "reading_days_legacy" && locked[$0, default: []].isEmpty }, [],
                       "seed must fill every synced table")
        XCTAssertEqual(readOnly, locked)
        XCTAssertEqual(try ProgressDataset.fingerprint(readOnly), try ProgressDataset.fingerprint(locked))
    }

    func testMemorizationGoldenSnapshotExactlyMatchesLockedCaptureAndFingerprint() throws {
        let database = memorizationDatabase()
        try seedMemorizationDatabase(database)

        let locked = try database.cloudSnapshot()
        let readOnly = try database.readOnlyCloudSnapshot()

        XCTAssertFalse(locked["memorization_events", default: []].isEmpty)
        XCTAssertFalse(locked["memorization_goals", default: []].isEmpty)
        XCTAssertEqual(ProgressDataset.memorization.tables.filter { locked[$0, default: []].isEmpty }, [], "seed must fill every synced table")
        XCTAssertEqual(readOnly, locked)
        XCTAssertEqual(try ProgressDataset.fingerprint(readOnly), try ProgressDataset.fingerprint(locked))
    }

    func testReadOnlySnapshotSeesCommittedWrites() throws {
        let database = readingDatabase()
        let khatma = database.getOrCreateActiveKhatma()
        let before = try database.readOnlyCloudSnapshot()

        XCTAssertEqual(
            database.recordReadAyahs(
                khatmaId: khatma.id,
                items: [(surah: 18, ayah: 10, page: 294)],
                at: Date(epochMilliseconds: 1_800_000_000_000)
            ),
            1
        )

        let after = try database.readOnlyCloudSnapshot()
        XCTAssertEqual(before["khatma_read_ayahs", default: []].count + 1,
                       after["khatma_read_ayahs", default: []].count)
        XCTAssertTrue(after["khatma_read_ayahs", default: []].contains { row in
            row[1] == "18" && row[2] == "10" && row[3] == "294"
        })
    }

    func testReadOnlySnapshotDoesNotWaitForSharedDatabaseLock() throws {
        let database = readingDatabase()
        seedReadingDatabase(database)
        let expected = try database.cloudSnapshot()
        let locked = DispatchSemaphore(value: 0)

        DispatchQueue.global().async {
            database.lock.lock()
            locked.signal()
            Thread.sleep(forTimeInterval: 0.5)
            database.lock.unlock()
        }
        XCTAssertEqual(locked.wait(timeout: .now() + 1), .success)

        let startedAt = ContinuousClock.now
        let snapshot = try database.readOnlyCloudSnapshot()
        let elapsed = ContinuousClock.now - startedAt

        XCTAssertEqual(snapshot, expected)
        XCTAssertLessThan(elapsed, .milliseconds(200))
    }

    func testReadOnlySnapshotThrowsWhenDatabaseFileIsMissing() throws {
        let database = readingDatabase()
        XCTAssertTrue(FileManager.default.fileExists(atPath: database.fileURL.path))
        try FileManager.default.removeItem(at: database.fileURL)

        XCTAssertThrowsError(try database.readOnlyCloudSnapshot())
    }

    func testReadOnlySnapshotWorksFromDetachedBackgroundTask() async throws {
        let database = memorizationDatabase()
        try seedMemorizationDatabase(database)
        let expected = try database.cloudSnapshot()

        let (snapshot, ranOnMainThread) = try await Task.detached {
            (try database.readOnlyCloudSnapshot(), pthread_main_np() != 0)
        }.value

        XCTAssertFalse(ranOnMainThread)
        XCTAssertEqual(snapshot, expected)
    }

    private func readingDatabase() -> QuranReadingDatabase {
        QuranReadingDatabase(url: directory.appendingPathComponent("reading.sqlite"))
    }

    private func memorizationDatabase() -> MemorizationDatabase {
        MemorizationDatabase(url: directory.appendingPathComponent("memorization.sqlite"))
    }

    private func seedReadingDatabase(_ database: QuranReadingDatabase) {
        let first = database.getOrCreateActiveKhatma()
        let firstDay = Date(epochMilliseconds: 1_799_539_200_000)
        let firstItems = [
            (surah: 1, ayah: 1, page: 1),
            (surah: 2, ayah: 255, page: 42),
            (surah: 18, ayah: 10, page: 294),
            (surah: 36, ayah: 12, page: 440),
            (surah: 55, ayah: 13, page: 531),
            (surah: 112, ayah: 1, page: 604),
        ]
        XCTAssertEqual(
            database.recordReading(
                khatmaId: first.id,
                items: firstItems,
                at: firstDay,
                pagesCount: 6,
                seconds: 754,
                activityAyahs: { $0 }
            ),
            firstItems.count
        )
        XCTAssertNotNil(database.completeActiveKhatma(khatmaId: first.id))

        let second = database.getOrCreateActiveKhatma()
        let secondItems = [
            (surah: 3, ayah: 7, page: 50),
            (surah: 12, ayah: 4, page: 235),
            (surah: 67, ayah: 1, page: 562),
        ]
        XCTAssertEqual(
            database.recordReading(
                khatmaId: second.id,
                items: secondItems,
                at: firstDay.addingTimeInterval(86_400),
                pagesCount: 3,
                seconds: 1_205,
                activityAyahs: { $0 }
            ),
            secondItems.count
        )

        XCTAssertNotNil(database.addBookmark(type: .ayah, surah: 2, ayah: 255, page: 42, note: "Ayat al-Kursi"))
        XCTAssertNotNil(database.addBookmark(type: .page, surah: 18, ayah: 10, page: 294, note: "Kahf"))
        let deleted = database.addBookmark(type: .ayah, surah: 36, ayah: 12, page: 440, note: "delete me")
        XCTAssertNotNil(deleted)
        if let deleted { database.removeBookmark(id: deleted.id) }
        _ = database.recalculateStreaks(asOf: firstDay.addingTimeInterval(86_400))
    }

    private func seedMemorizationDatabase(_ database: MemorizationDatabase) throws {
        let index = QuranIndex(
            rows: (1...5).map { AyahLayoutRow(key: AyahKey(surah: 1, ayah: $0), page: 1, wordCount: 3) }
                + (1...4).map { AyahLayoutRow(key: AyahKey(surah: 2, ayah: $0), page: 2, wordCount: 4) },
            pageJuz: [1: 1, 2: 1]
        )
        var now = Date(epochMilliseconds: 1_799_539_200_000)
        let store = MemorizationStore(
            database: database,
            index: index,
            clock: { now },
            calendar: utcCalendar,
            defaults: UserDefaults(suiteName: "read-only-cloud-snapshot-\(UUID().uuidString)")!
        )

        _ = try store.update(.ayahRange(surah: 1, from: 1, to: 2), label: "mastered", status: .mastered)
        now = now.addingTimeInterval(60)
        _ = try store.update(.ayahRange(surah: 1, from: 3, to: 4), label: "with errors",
                             status: .memorizedWithErrors, learning: true)
        now = now.addingTimeInterval(60)
        _ = try store.update(.ayahRange(surah: 2, from: 1, to: 2), label: "needs mushaf", status: .needsMushaf)
        now = now.addingTimeInterval(60)
        _ = try store.review(.ayahRange(surah: 1, from: 1, to: 2), label: "review", result: .good)
        try store.addGoal(.ayatPerDay(5))
        try store.addGoal(.completeSurah(1))
        database.setMeta("milestones_seen", "first_ayah,ten_ayahs")
    }

    private var utcCalendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        return calendar
    }
}
