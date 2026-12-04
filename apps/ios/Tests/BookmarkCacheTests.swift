import Foundation
import MushafCore
import XCTest
@testable import Mutshabehat

@MainActor
final class BookmarkCacheTests: XCTestCase {
    private var directory: URL!

    override func setUp() async throws {
        try await super.setUp()
        directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("bookmark-cache-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: directory)
        try await super.tearDown()
    }

    private func readingDatabase() -> QuranReadingDatabase {
        QuranReadingDatabase(url: directory.appendingPathComponent("reading.sqlite"))
    }

    private func assertTrackerMatchesDatabase(
        _ tracker: ReadingTracker,
        database: QuranReadingDatabase,
        pages: [Int],
        ayahs: [AyahKey],
        ayahPages: [Int],
        file: StaticString = #filePath,
        line: UInt = #line
    ) {
        for page in pages {
            XCTAssertEqual(
                tracker.isPageBookmarked(page: page),
                database.isPageBookmarked(page: page),
                file: file,
                line: line
            )
        }
        for key in ayahs {
            XCTAssertEqual(
                tracker.isAyahBookmarked(surah: key.surah, ayah: key.ayah),
                database.isAyahBookmarked(surah: key.surah, ayah: key.ayah),
                file: file,
                line: line
            )
        }
        for page in ayahPages {
            XCTAssertEqual(
                tracker.bookmarkedAyahs(on: page),
                database.bookmarkedAyahs(on: page),
                file: file,
                line: line
            )
        }
    }

    func test_bookmarkReads_matchDatabaseAfterAllTrackerMutations() throws {
        let database = readingDatabase()
        let tracker = ReadingTracker(database: database)
        let firstAyah = AyahKey(surah: 2, ayah: 255)
        let secondAyah = AyahKey(surah: 2, ayah: 256)
        let differentStoredPageAyah = AyahKey(surah: 3, ayah: 1)

        tracker.togglePageBookmark(page: 42, surah: 2, ayah: 255)
        tracker.toggleAyahBookmark(surah: firstAyah.surah, ayah: firstAyah.ayah, page: 42)
        assertTrackerMatchesDatabase(
            tracker,
            database: database,
            pages: [42],
            ayahs: [firstAyah],
            ayahPages: [42]
        )

        tracker.togglePageBookmark(page: 42, surah: 2, ayah: 255)
        tracker.toggleAyahBookmark(surah: firstAyah.surah, ayah: firstAyah.ayah, page: 42)
        assertTrackerMatchesDatabase(
            tracker,
            database: database,
            pages: [42],
            ayahs: [firstAyah],
            ayahPages: [42]
        )

        tracker.togglePageBookmark(page: 43, surah: 2, ayah: 256)
        let bookmarkID = try XCTUnwrap(tracker.allBookmarks(type: .page).first?.id)
        tracker.removeBookmark(id: bookmarkID)
        assertTrackerMatchesDatabase(
            tracker,
            database: database,
            pages: [43],
            ayahs: [],
            ayahPages: []
        )

        tracker.toggleAyahBookmark(surah: firstAyah.surah, ayah: firstAyah.ayah, page: 50)
        tracker.toggleAyahBookmark(surah: secondAyah.surah, ayah: secondAyah.ayah, page: 50)
        tracker.toggleAyahBookmark(
            surah: differentStoredPageAyah.surah,
            ayah: differentStoredPageAyah.ayah,
            page: 51
        )
        assertTrackerMatchesDatabase(
            tracker,
            database: database,
            pages: [50, 51],
            ayahs: [firstAyah, secondAyah, differentStoredPageAyah],
            ayahPages: [50, 51]
        )
        XCTAssertEqual(tracker.bookmarkedAyahs(on: 50), [firstAyah, secondAyah])
        XCTAssertTrue(tracker.isAyahBookmarked(
            surah: differentStoredPageAyah.surah,
            ayah: differentStoredPageAyah.ayah
        ))
        XCTAssertFalse(tracker.bookmarkedAyahs(on: 50).contains(differentStoredPageAyah))
    }

    func test_directDatabaseWrite_remainsStaleUntilReloadThenRefreshesCache() {
        let database = readingDatabase()
        let tracker = ReadingTracker(database: database)
        let key = AyahKey(surah: 18, ayah: 10)

        database.addBookmark(type: .page, surah: key.surah, ayah: key.ayah, page: 293)
        database.addBookmark(type: .ayah, surah: key.surah, ayah: key.ayah, page: 293)

        XCTAssertTrue(database.isPageBookmarked(page: 293))
        XCTAssertTrue(database.isAyahBookmarked(surah: key.surah, ayah: key.ayah))
        XCTAssertEqual(database.bookmarkedAyahs(on: 293), [key])
        XCTAssertFalse(tracker.isPageBookmarked(page: 293))
        XCTAssertFalse(tracker.isAyahBookmarked(surah: key.surah, ayah: key.ayah))
        XCTAssertTrue(tracker.bookmarkedAyahs(on: 293).isEmpty)

        tracker.reloadFromDatabase()

        XCTAssertTrue(tracker.isPageBookmarked(page: 293))
        XCTAssertTrue(tracker.isAyahBookmarked(surah: key.surah, ayah: key.ayah))
        XCTAssertEqual(tracker.bookmarkedAyahs(on: 293), [key])
    }

    func test_bookmarkReads_doNotWaitForDatabaseLock() {
        let database = readingDatabase()
        database.addBookmark(type: .page, surah: 1, ayah: 1, page: 1)
        database.addBookmark(type: .ayah, surah: 1, ayah: 1, page: 1)
        let tracker = ReadingTracker(database: database)

        assertReturnsWithoutDatabaseLock(database) {
            XCTAssertTrue(tracker.isPageBookmarked(page: 1))
        }
        assertReturnsWithoutDatabaseLock(database) {
            XCTAssertTrue(tracker.isAyahBookmarked(surah: 1, ayah: 1))
        }
        assertReturnsWithoutDatabaseLock(database) {
            XCTAssertEqual(tracker.bookmarkedAyahs(on: 1), [AyahKey(surah: 1, ayah: 1)])
        }
    }

    private func assertReturnsWithoutDatabaseLock(
        _ database: QuranReadingDatabase,
        file: StaticString = #filePath,
        line: UInt = #line,
        operation: () -> Void
    ) {
        let locked = DispatchSemaphore(value: 0)
        DispatchQueue.global().async {
            database.lock.lock()
            locked.signal()
            Thread.sleep(forTimeInterval: 0.2)
            database.lock.unlock()
        }
        XCTAssertEqual(locked.wait(timeout: .now() + 1), .success, file: file, line: line)

        let startedAt = ContinuousClock.now
        operation()
        XCTAssertLessThan(
            ContinuousClock.now - startedAt,
            .milliseconds(50),
            file: file,
            line: line
        )
    }
}
