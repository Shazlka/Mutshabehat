import Foundation
import SQLite3
import XCTest
@testable import Mutshabehat

final class ReadingDatabaseTransferTests: XCTestCase {
    private var directory: URL!

    override func setUp() {
        super.setUp()
        directory = FileManager.default.temporaryDirectory.appendingPathComponent("reading-transfer-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDown() {
        try? FileManager.default.removeItem(at: directory)
        super.tearDown()
    }

    private func makeDatabase(_ name: String) -> QuranReadingDatabase {
        QuranReadingDatabase(url: directory.appendingPathComponent(name))
    }

    /// A khatma left unfinished below a finished one is history: the current khatma is a new one.
    func testAnUnfinishedKhatmaOlderThanACompletedOneIsNotReopened() throws {
        let db = makeDatabase("leftover.sqlite")
        let leftover = db.getOrCreateActiveKhatma()
        _ = db.recordReadAyahs(khatmaId: leftover.id, items: [(1, 1, 1), (1, 2, 1)])
        try insertCompletedKhatma(number: 2, into: db.fileURL)

        let current = db.getOrCreateActiveKhatma()

        XCTAssertEqual(current.khatmaNumber, 3)
        XCTAssertEqual(db.readAyahsCount(khatmaId: current.id), 0)
        XCTAssertEqual(db.readAyahsCount(khatmaId: leftover.id), 2)
        XCTAssertEqual(db.getOrCreateActiveKhatma().id, current.id)
    }

    func testMergingACompletedKhatmaAboveTheUnfinishedOneStartsTheNext() throws {
        let source = makeDatabase("leftover-source.sqlite")
        try insertCompletedKhatma(number: 2, into: source.fileURL)
        let target = makeDatabase("leftover-target.sqlite")
        _ = target.getOrCreateActiveKhatma()
        let url = directory.appendingPathComponent("leftover-export.sqlite")
        try source.exportDatabase().write(to: url)

        _ = try target.mergeDatabase(from: url)

        XCTAssertEqual(try activeKhatmaNumbers(in: target.fileURL), [1, 3])
    }

    private func insertCompletedKhatma(number: Int, into url: URL) throws {
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(url.path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        let sql = """
        INSERT INTO khatmas (id, khatma_number, started_at, completed_at, status, percent_complete)
        VALUES ('done-\(number)', \(number), '2026-01-01T00:00:00.000Z', '2026-01-02T00:00:00.000Z', 'completed', 100.0);
        """
        XCTAssertEqual(sqlite3_exec(handle, sql, nil, nil, nil), SQLITE_OK)
    }

    private func activeKhatmaNumbers(in url: URL) throws -> [Int] {
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(url.path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        var statement: OpaquePointer?
        XCTAssertEqual(sqlite3_prepare_v2(handle, "SELECT khatma_number FROM khatmas WHERE status = 'active' ORDER BY 1", -1, &statement, nil), SQLITE_OK)
        defer { sqlite3_finalize(statement) }
        var numbers: [Int] = []
        while sqlite3_step(statement) == SQLITE_ROW { numbers.append(Int(sqlite3_column_int64(statement, 0))) }
        return numbers
    }

    func testFileURLIsTheOpenedFile() {
        let db = makeDatabase("a.sqlite")
        XCTAssertEqual(db.fileURL.lastPathComponent, "a.sqlite")
        XCTAssertTrue(FileManager.default.fileExists(atPath: db.fileURL.path))
    }

    func testExportImportRoundTrip() throws {
        let source = makeDatabase("source.sqlite")
        source.addBookmark(type: .ayah, surah: 2, ayah: 255, page: 42, note: "Kursi")
        source.addBookmark(type: .page, surah: 18, ayah: 1, page: 293)
        let khatma = source.getOrCreateActiveKhatma()
        _ = source.recordReadAyahs(khatmaId: khatma.id, items: [(1, 1, 1), (1, 2, 1), (1, 3, 1)])
        let data = try source.exportDatabase()
        XCTAssertGreaterThan(data.count, 0)

        let target = makeDatabase("target.sqlite")
        target.addBookmark(type: .ayah, surah: 3, ayah: 1, page: 50)
        try target.importDatabase(data)

        XCTAssertEqual(Set(target.allBookmarks().map(\.page)), [42, 293])
        XCTAssertEqual(target.allBookmarks(type: .ayah).first?.note, "Kursi")
        XCTAssertEqual(target.lifetimeReadAyahsCount(), 3)
        // The database is usable after the swap.
        target.addBookmark(type: .ayah, surah: 4, ayah: 1, page: 77)
        XCTAssertEqual(target.allBookmarks().count, 3)
    }

    func testImportRejectsADifferentDatabase() throws {
        let target = makeDatabase("target.sqlite")
        target.addBookmark(type: .ayah, surah: 2, ayah: 1, page: 2)

        let other = directory.appendingPathComponent("other.sqlite")
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(other.path, &handle), SQLITE_OK)
        sqlite3_exec(handle, "CREATE TABLE groups (id TEXT);", nil, nil, nil)
        sqlite3_close(handle)

        XCTAssertThrowsError(try target.importDatabase(Data(contentsOf: other)))
        XCTAssertEqual(target.allBookmarks().count, 1, "current data must be untouched")
    }

    func testImportRejectsGarbageAndEmptyData() {
        let target = makeDatabase("target.sqlite")
        target.addBookmark(type: .ayah, surah: 2, ayah: 1, page: 2)
        XCTAssertThrowsError(try target.importDatabase(Data("not a database".utf8)))
        XCTAssertThrowsError(try target.importDatabase(Data()))
        XCTAssertEqual(target.allBookmarks().count, 1)
    }

    func testExportIsAValidSQLiteFileEvenWithPendingWAL() throws {
        let source = makeDatabase("source.sqlite")
        for i in 1...50 { source.addBookmark(type: .ayah, surah: 2, ayah: i, page: 2) }
        let data = try source.exportDatabase()
        let copy = directory.appendingPathComponent("copy.sqlite")
        try data.write(to: copy)
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open_v2(copy.path, &handle, SQLITE_OPEN_READONLY, nil), SQLITE_OK)
        var statement: OpaquePointer?
        sqlite3_prepare_v2(handle, "SELECT COUNT(*) FROM bookmarks", -1, &statement, nil)
        XCTAssertEqual(sqlite3_step(statement), SQLITE_ROW)
        XCTAssertEqual(sqlite3_column_int(statement, 0), 50)
        sqlite3_finalize(statement)
        sqlite3_close(handle)
    }

    func testReadingExportFailureMapsToDatabaseUnavailable() {
        let db = makeDatabase("gone.sqlite")
        for suffix in ["", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: db.fileURL.path + suffix) }

        XCTAssertThrowsError(try db.exportDatabase()) { error in
            guard case .databaseUnavailable? = error as? QuranReadingDatabase.TransferError else {
                return XCTFail("expected databaseUnavailable, got \(error)")
            }
        }
    }

    /// A candidate that has every required table and passes the integrity check, but whose schema setup
    /// fails because a table owns the name of an index the setup creates.
    func testImportThatFailsSchemaSetupRestoresPreviousData() throws {
        let source = makeDatabase("source.sqlite")
        source.addBookmark(type: .ayah, surah: 9, ayah: 9, page: 99)
        let planted = directory.appendingPathComponent("planted.sqlite")
        try source.exportDatabase().write(to: planted)
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(planted.path, &handle), SQLITE_OK)
        XCTAssertEqual(sqlite3_exec(handle, "DROP INDEX idx_bookmarks_type; CREATE TABLE idx_bookmarks_type (x INTEGER);",
                                    nil, nil, nil), SQLITE_OK)
        sqlite3_close(handle)

        let target = makeDatabase("target.sqlite")
        target.addBookmark(type: .ayah, surah: 2, ayah: 1, page: 2)

        XCTAssertThrowsError(try target.importDatabase(Data(contentsOf: planted)))

        XCTAssertEqual(target.allBookmarks().map(\.page), [2], "the previous data must be back")
        target.addBookmark(type: .ayah, surah: 3, ayah: 1, page: 50)
        XCTAssertEqual(Set(target.allBookmarks().map(\.page)), [2, 50], "and the database must be usable")
    }

    func testInitEnablesWALAndForeignKeys() {
        let db = makeDatabase("wal.sqlite")
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open_v2(db.fileURL.path, &handle, SQLITE_OPEN_READONLY, nil), SQLITE_OK)
        var statement: OpaquePointer?
        sqlite3_prepare_v2(handle, "PRAGMA journal_mode", -1, &statement, nil)
        XCTAssertEqual(sqlite3_step(statement), SQLITE_ROW)
        XCTAssertEqual(String(cString: sqlite3_column_text(statement, 0)), "wal")
        sqlite3_finalize(statement)
        sqlite3_close(handle)

        // Foreign keys are per connection, so check enforcement through the public API: a read ayah of a
        // khatma that does not exist is refused.
        XCTAssertEqual(db.recordReadAyahs(khatmaId: "missing", items: [(1, 1, 1)]), 0)
        XCTAssertEqual(db.readAyahsCount(khatmaId: "missing"), 0)
    }

    func testMergeDatabasesUnifiesAyahsAndBookmarks() throws {
        let source = makeDatabase("source.sqlite")
        source.addBookmark(type: .ayah, surah: 2, ayah: 255, page: 42, note: "Kursi")
        let sourceKhatma = source.getOrCreateActiveKhatma()
        _ = source.recordReadAyahs(khatmaId: sourceKhatma.id, items: [(1, 1, 1), (1, 2, 1)])

        let target = makeDatabase("target.sqlite")
        target.addBookmark(type: .ayah, surah: 3, ayah: 1, page: 50, note: "Imran")
        let targetKhatma = target.getOrCreateActiveKhatma()
        _ = target.recordReadAyahs(khatmaId: targetKhatma.id, items: [(1, 3, 1), (1, 4, 1)])

        let sourceURL = directory.appendingPathComponent("source.sqlite")
        _ = try target.mergeDatabase(from: sourceURL)

        XCTAssertEqual(target.readAyahsCount(khatmaId: targetKhatma.id), 4)
        XCTAssertEqual(target.allBookmarks().count, 2)
        XCTAssertEqual(Set(target.allBookmarks().map(\.page)), [42, 50])
    }

    func testMergeKhatmaCompletionAdvancesActiveKhatma() throws {
        let source = makeDatabase("source_khatma.sqlite")
        let srcKhatma1 = source.getOrCreateActiveKhatma()
        _ = source.recordReadAyahs(khatmaId: srcKhatma1.id, items: [(1, 1, 1), (1, 2, 1), (1, 3, 1)])
        _ = source.completeActiveKhatma(khatmaId: srcKhatma1.id)
        let srcKhatma2 = source.getOrCreateActiveKhatma()
        XCTAssertEqual(srcKhatma2.khatmaNumber, 2)

        let target = makeDatabase("target_khatma.sqlite")
        let tgtKhatma1 = target.getOrCreateActiveKhatma()
        _ = target.recordReadAyahs(khatmaId: tgtKhatma1.id, items: [(1, 4, 1)])
        XCTAssertEqual(target.completedKhatmasCount(), 0)

        let sourceURL = directory.appendingPathComponent("source_khatma.sqlite")
        _ = try target.mergeDatabase(from: sourceURL)

        XCTAssertEqual(target.completedKhatmasCount(), 1)
        let tgtActive = target.getOrCreateActiveKhatma()
        XCTAssertEqual(tgtActive.khatmaNumber, 2)
        XCTAssertEqual(target.readAyahsCount(khatmaId: tgtKhatma1.id), 4)
    }

    func testMergeReadingDaysAddsDistinctActivity() throws {
        let source = makeDatabase("source_days.sqlite")
        let date = Date()
        source.recordDailyReadingActivity(ayahsCount: 10, pagesCount: 1, seconds: 300, on: date)

        let target = makeDatabase("target_days.sqlite")
        target.recordDailyReadingActivity(ayahsCount: 5, pagesCount: 2, seconds: 500, on: date)

        let sourceURL = directory.appendingPathComponent("source_days.sqlite")
        _ = try target.mergeDatabase(from: sourceURL)

        let days = target.allReadingDays()
        XCTAssertEqual(days.count, 1)
        XCTAssertEqual(days[0].ayahsRead, 15)
        XCTAssertEqual(days[0].pagesRead, 3)
        XCTAssertEqual(days[0].secondsRead, 800)
    }

    func testMarkSurahCompletedAndUnmark() {
        let db = makeDatabase("surah_test.sqlite")
        let khatma = db.getOrCreateActiveKhatma()

        // Mark Surah 1 (Al-Fatihah, 7 ayahs) as completed
        let items = (1...7).map { (surah: 1, ayah: $0, page: 1) }
        let inserted = db.recordReadAyahs(khatmaId: khatma.id, items: items)
        XCTAssertEqual(inserted, 7)
        XCTAssertEqual(db.readAyahsCountForSurah(khatmaId: khatma.id, surah: 1), 7)
        XCTAssertEqual(db.completedSurahsCount(khatmaId: khatma.id, surahAyahCounts: [1: 7]), 1)

        // Unmark Surah 1
        db.removeReadAyahsForSurah(khatmaId: khatma.id, surah: 1)
        XCTAssertEqual(db.readAyahsCountForSurah(khatmaId: khatma.id, surah: 1), 0)
        XCTAssertEqual(db.completedSurahsCount(khatmaId: khatma.id, surahAyahCounts: [1: 7]), 0)
    }

    func testDeletedSurahAndBookmarkStayDeletedAfterStaleSnapshotMerge() throws {
        let first = makeDatabase("delete-first.sqlite")
        let khatma = first.getOrCreateActiveKhatma()
        first.addBookmark(type: .ayah, surah: 1, ayah: 1, page: 1)
        _ = first.recordReadAyahs(khatmaId: khatma.id, items: [(1, 1, 1)])

        let second = makeDatabase("delete-second.sqlite")
        _ = try second.mergeDatabase(from: first.fileURL)
        second.removeBookmark(type: .ayah, surah: 1, ayah: 1, page: 1)
        second.removeReadAyahsForSurah(khatmaId: second.getOrCreateActiveKhatma().id, surah: 1)
        _ = try second.mergeDatabase(from: first.fileURL)

        XCTAssertTrue(second.allBookmarks().isEmpty)
        XCTAssertEqual(second.readAyahsCount(khatmaId: second.getOrCreateActiveKhatma().id), 0)
        _ = try first.mergeDatabase(from: second.fileURL)
        XCTAssertTrue(first.allBookmarks().isEmpty)
        XCTAssertEqual(first.readAyahsCount(khatmaId: khatma.id), 0)
    }

    func testDistinctDailyEventsAddAcrossDevicesWithoutDoubleCounting() throws {
        let first = makeDatabase("events-first.sqlite")
        let second = makeDatabase("events-second.sqlite")
        let date = Date(timeIntervalSince1970: 1_790_000_000)
        first.recordDailyReadingActivity(ayahsCount: 3, pagesCount: 1, seconds: 60, on: date)
        second.recordDailyReadingActivity(ayahsCount: 4, pagesCount: 1, seconds: 90, on: date)

        _ = try first.mergeDatabase(from: second.fileURL)
        _ = try first.mergeDatabase(from: second.fileURL)
        let day = try XCTUnwrap(first.allReadingDays().first)
        XCTAssertEqual(day.ayahsRead, 7)
        XCTAssertEqual(day.pagesRead, 2)
        XCTAssertEqual(day.secondsRead, 150)
    }

    func testMalformedSourceRollsBackWithoutChangingLocalRows() throws {
        let target = makeDatabase("rollback-target.sqlite")
        target.addBookmark(type: .ayah, surah: 1, ayah: 1, page: 1)
        let invalid = directory.appendingPathComponent("rollback-invalid.sqlite")
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(invalid.path, &handle), SQLITE_OK)
        sqlite3_exec(handle, """
            CREATE TABLE bookmarks (id TEXT);
            CREATE TABLE khatmas (id TEXT);
            CREATE TABLE khatma_read_ayahs (khatma_id TEXT);
            CREATE TABLE reading_days (date_string TEXT);
            CREATE TABLE reading_metadata (key TEXT);
            """, nil, nil, nil)
        sqlite3_close(handle)

        XCTAssertThrowsError(try target.mergeDatabase(from: invalid))
        XCTAssertEqual(target.allBookmarks().count, 1)
    }

    func testLegacyReadingDaysWithoutSecondsStillImport() throws {
        let target = makeDatabase("legacy-target.sqlite")
        let legacy = directory.appendingPathComponent("legacy-source.sqlite")
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(legacy.path, &handle), SQLITE_OK)
        sqlite3_exec(handle, """
            CREATE TABLE bookmarks (id TEXT PRIMARY KEY, type TEXT, surah INTEGER, ayah INTEGER, page INTEGER, note TEXT, created_at TEXT, UNIQUE(type,surah,ayah,page));
            CREATE TABLE khatmas (id TEXT, khatma_number INTEGER, started_at TEXT, completed_at TEXT, status TEXT, percent_complete REAL);
            CREATE TABLE khatma_read_ayahs (khatma_id TEXT, surah INTEGER, ayah INTEGER, page INTEGER, read_at TEXT);
            CREATE TABLE reading_days (date_string TEXT, ayahs_read INTEGER, pages_read INTEGER, last_read_at TEXT);
            CREATE TABLE reading_metadata (key TEXT);
            INSERT INTO reading_days VALUES ('2026-10-13', 4, 1, '2026-10-13T00:00:00Z');
            """, nil, nil, nil)
        sqlite3_close(handle)

        _ = try target.mergeDatabase(from: legacy)
        let day = try XCTUnwrap(target.allReadingDays().first)
        XCTAssertEqual(day.ayahsRead, 4)
        XCTAssertEqual(day.secondsRead, 80, "legacy activity uses the existing per-ayah estimate")
    }

    func testUnmarkedDatabaseCopiesOnlyUncoveredTotalsIntoLegacy() throws {
        let url = directory.appendingPathComponent("unmarked.sqlite")
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(url.path, &handle), SQLITE_OK)
        XCTAssertEqual(sqlite3_exec(handle, QuranReadingDatabase.schemaSQL + """
            ;
            INSERT INTO reading_days VALUES ('2026-12-01', 7, 1, 0, 't');
            INSERT INTO reading_days VALUES ('2026-12-02', 9, 1, 0, 't');
            INSERT INTO reading_activity_events VALUES ('e2', '2026-12-02', 9, 1, 0, 't');
            INSERT INTO reading_days VALUES ('2026-12-03', 5, 1, 0, 't');
            INSERT INTO reading_days_legacy VALUES ('2026-12-03', 5, 1, 0, 't');
            INSERT INTO reading_days VALUES ('2026-12-04', 10, 1, 0, 't');
            INSERT INTO reading_activity_events VALUES ('e4', '2026-12-04', 4, 1, 0, 't');
            """, nil, nil, nil), SQLITE_OK)
        sqlite3_close(handle)

        _ = QuranReadingDatabase(url: url)

        XCTAssertEqual(sqlite3_open(url.path, &handle), SQLITE_OK)
        defer { sqlite3_close(handle) }
        var statement: OpaquePointer?
        XCTAssertEqual(sqlite3_prepare_v2(handle, """
            SELECT group_concat(date_string || ':' || ayahs_read || ':' || pages_read, ',')
            FROM (SELECT * FROM reading_days_legacy ORDER BY date_string)
            """, -1, &statement, nil), SQLITE_OK)
        defer { sqlite3_finalize(statement) }
        XCTAssertEqual(sqlite3_step(statement), SQLITE_ROW)
        XCTAssertEqual(String(cString: sqlite3_column_text(statement, 0)), "2026-12-01:7:1,2026-12-03:5:1,2026-12-04:6:0")
    }
}
