import UIKit
import Foundation
import MushafCore
import SwiftUI
import XCTest
@testable import Mutshabehat

final class ReadingTests: XCTestCase {
    private var testDB: QuranReadingDatabase!
    private var tempDirectoryURL: URL!

    override func setUp() {
        super.setUp()
        tempDirectoryURL = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try? FileManager.default.createDirectory(at: tempDirectoryURL, withIntermediateDirectories: true)
        let dbURL = tempDirectoryURL.appendingPathComponent("test_reading.sqlite")
        testDB = QuranReadingDatabase(url: dbURL)
    }

    override func tearDown() {
        testDB = nil
        if let url = tempDirectoryURL {
            try? FileManager.default.removeItem(at: url)
        }
        super.tearDown()
    }

    // MARK: - 1. Bookmarks Tests

    func testAddAndQueryBookmarks() {
        // Add ayah bookmark
        testDB.addBookmark(type: .ayah, surah: 2, ayah: 255, page: 42, note: "Ayat Al-Kursi")

        // Add page bookmark
        testDB.addBookmark(type: .page, surah: 3, ayah: 1, page: 50, note: nil)

        let all = testDB.allBookmarks()
        XCTAssertEqual(all.count, 2)

        let ayahsOnly = testDB.allBookmarks(type: .ayah)
        XCTAssertEqual(ayahsOnly.count, 1)
        XCTAssertEqual(ayahsOnly.first?.surah, 2)
        XCTAssertEqual(ayahsOnly.first?.ayah, 255)
        XCTAssertEqual(ayahsOnly.first?.page, 42)
        XCTAssertEqual(ayahsOnly.first?.note, "Ayat Al-Kursi")

        let pagesOnly = testDB.allBookmarks(type: .page)
        XCTAssertEqual(pagesOnly.count, 1)
        XCTAssertEqual(pagesOnly.first?.page, 50)
    }

    func testBookmarkDuplicatePrevention() {
        // Adding the exact same bookmark twice must replace/ignore and NOT duplicate
        testDB.addBookmark(type: .ayah, surah: 18, ayah: 1, page: 293, note: "Surah Al-Kahf")
        testDB.addBookmark(type: .ayah, surah: 18, ayah: 1, page: 293, note: "Updated Note")

        let all = testDB.allBookmarks(type: .ayah)
        XCTAssertEqual(all.count, 1)
        XCTAssertEqual(all.first?.note, "Updated Note")
    }

    func testRemoveBookmark() {
        testDB.addBookmark(type: .ayah, surah: 36, ayah: 1, page: 440)
        XCTAssertTrue(testDB.isAyahBookmarked(surah: 36, ayah: 1))

        testDB.removeBookmark(type: .ayah, surah: 36, ayah: 1, page: 440)
        XCTAssertFalse(testDB.isAyahBookmarked(surah: 36, ayah: 1))
        XCTAssertEqual(testDB.allBookmarks().count, 0)
    }

    /// The reader offers «remove» for a bookmarked page whichever ayah is pressed, so the delete has to match the
    /// stored row, not the pressed ayah.
    func testRemovingAPageBookmarkWorksFromAnyAyahOnThePage() {
        testDB.addBookmark(type: .page, surah: 2, ayah: 30, page: 5)
        XCTAssertTrue(testDB.isPageBookmarked(page: 5))

        testDB.removeBookmark(type: .page, surah: 2, ayah: 31, page: 5)

        XCTAssertFalse(testDB.isPageBookmarked(page: 5))
        XCTAssertEqual(testDB.allBookmarks().count, 0)
    }

    /// An ayah that runs onto the next page is bookmarked from one page and offered for removal on both.
    func testRemovingAnAyahBookmarkWorksFromTheOtherPageOfASpanningAyah() {
        testDB.addBookmark(type: .ayah, surah: 2, ayah: 282, page: 48)
        XCTAssertTrue(testDB.isAyahBookmarked(surah: 2, ayah: 282))

        testDB.removeBookmark(type: .ayah, surah: 2, ayah: 282, page: 49)

        XCTAssertFalse(testDB.isAyahBookmarked(surah: 2, ayah: 282))
        XCTAssertEqual(testDB.allBookmarks().count, 0)
    }

    func testBookmarkedAyahsOnPage() {
        testDB.addBookmark(type: .ayah, surah: 2, ayah: 1, page: 2)
        testDB.addBookmark(type: .ayah, surah: 2, ayah: 5, page: 2)
        testDB.addBookmark(type: .ayah, surah: 2, ayah: 10, page: 3)

        let page2Marks = testDB.bookmarkedAyahs(on: 2)
        XCTAssertEqual(page2Marks.count, 2)
        XCTAssertTrue(page2Marks.contains(AyahKey(surah: 2, ayah: 1)))
        XCTAssertTrue(page2Marks.contains(AyahKey(surah: 2, ayah: 5)))
        XCTAssertFalse(page2Marks.contains(AyahKey(surah: 2, ayah: 10)))

        let page3Marks = testDB.bookmarkedAyahs(on: 3)
        XCTAssertEqual(page3Marks.count, 1)
        XCTAssertTrue(page3Marks.contains(AyahKey(surah: 2, ayah: 10)))
    }

    func testBookmarkSearch() {
        testDB.addBookmark(type: .ayah, surah: 1, ayah: 1, page: 1, note: "الفاتحة")
        testDB.addBookmark(type: .page, surah: 2, ayah: 1, page: 2, note: "البقرة")

        let search1 = testDB.allBookmarks(query: "الفاتحة")
        XCTAssertEqual(search1.count, 1)

        let search2 = testDB.allBookmarks(query: "البقرة")
        XCTAssertEqual(search2.count, 1)

        let searchEmpty = testDB.allBookmarks(query: "غير موجود")
        XCTAssertEqual(searchEmpty.count, 0)
    }

    // MARK: - 2. Khatma & Reading Tracking Tests

    func testActiveKhatmaCreation() {
        let khatma = testDB.getOrCreateActiveKhatma()
        XCTAssertEqual(khatma.khatmaNumber, 1)
        XCTAssertEqual(khatma.status, "active")
        XCTAssertEqual(testDB.readAyahsCount(khatmaId: khatma.id), 0)

        // Calling getOrCreateActiveKhatma again returns the same active khatma
        let same = testDB.getOrCreateActiveKhatma()
        XCTAssertEqual(same.id, khatma.id)
    }

    func testRecordReadAyahs() {
        let khatma = testDB.getOrCreateActiveKhatma()

        // Page 1: Al-Fatiha ayahs 1 to 7
        let fatihaAyahs = (1...7).map { (surah: 1, ayah: $0, page: 1) }
        let inserted = testDB.recordReadAyahs(khatmaId: khatma.id, items: fatihaAyahs)
        XCTAssertEqual(inserted, 7)

        let readCount = testDB.readAyahsCount(khatmaId: khatma.id)
        XCTAssertEqual(readCount, 7)

        // Re-reading page 1 should not double count ayahs
        let duplicateInsert = testDB.recordReadAyahs(khatmaId: khatma.id, items: fatihaAyahs)
        XCTAssertEqual(duplicateInsert, 0)
        XCTAssertEqual(testDB.readAyahsCount(khatmaId: khatma.id), 7)
    }

    func testSurahProgressCalculation() {
        let khatma = testDB.getOrCreateActiveKhatma()

        // Read all 7 ayahs of Al-Fatiha
        let fatihaAyahs = (1...7).map { (surah: 1, ayah: $0, page: 1) }
        _ = testDB.recordReadAyahs(khatmaId: khatma.id, items: fatihaAyahs)

        // Read 10 ayahs of Al-Baqarah
        let baqarahAyahs = (1...10).map { (surah: 2, ayah: $0, page: 2) }
        _ = testDB.recordReadAyahs(khatmaId: khatma.id, items: baqarahAyahs)

        let fatihaRead = testDB.readAyahsCountForSurah(khatmaId: khatma.id, surah: 1)
        XCTAssertEqual(fatihaRead, 7)

        let baqarahRead = testDB.readAyahsCountForSurah(khatmaId: khatma.id, surah: 2)
        XCTAssertEqual(baqarahRead, 10)

        let fatihaProgress = SurahProgress(surahNumber: 1, surahName: "الفاتحة", readAyahsCount: fatihaRead, totalAyahsCount: 7, firstPage: 1)
        XCTAssertEqual(fatihaProgress.percentage, 100.0)
        XCTAssertTrue(fatihaProgress.isCompleted)

        let baqarahProgress = SurahProgress(surahNumber: 2, surahName: "البقرة", readAyahsCount: baqarahRead, totalAyahsCount: 286, firstPage: 2)
        XCTAssertEqual(round(baqarahProgress.percentage * 10) / 10, 3.5)
        XCTAssertFalse(baqarahProgress.isCompleted)
    }

    // MARK: - 3. Daily Quran Streak Rules Tests

    func testStreaksConsecutiveDays() {
        let calendar = Calendar.current
        let today = Date()
        guard let yesterday = calendar.date(byAdding: .day, value: -1, to: today),
              let twoDaysAgo = calendar.date(byAdding: .day, value: -2, to: today) else {
            XCTFail("Date calculation failed")
            return
        }

        testDB.recordDailyReadingActivity(ayahsCount: 15, pagesCount: 2, on: twoDaysAgo)
        testDB.recordDailyReadingActivity(ayahsCount: 20, pagesCount: 3, on: yesterday)
        testDB.recordDailyReadingActivity(ayahsCount: 10, pagesCount: 1, on: today)

        let streaks = testDB.calculateStreaks(asOf: today)
        XCTAssertEqual(streaks.currentStreak, 3)
        XCTAssertEqual(streaks.longestStreak, 3)
        XCTAssertEqual(streaks.totalReadingDays, 3)
    }

    func testStreakResetOnMissedDayPreservingLongestAndTotal() {
        let calendar = Calendar.current
        let today = Date()
        guard let fourDaysAgo = calendar.date(byAdding: .day, value: -4, to: today),
              let threeDaysAgo = calendar.date(byAdding: .day, value: -3, to: today),
              let twoDaysAgo = calendar.date(byAdding: .day, value: -2, to: today) else {
            XCTFail("Date calculation failed")
            return
        }

        // Streak of 3 days in the past
        testDB.recordDailyReadingActivity(ayahsCount: 10, pagesCount: 1, on: fourDaysAgo)
        testDB.recordDailyReadingActivity(ayahsCount: 10, pagesCount: 1, on: threeDaysAgo)
        testDB.recordDailyReadingActivity(ayahsCount: 10, pagesCount: 1, on: twoDaysAgo)

        // Yesterday was missed! Today user reads:
        testDB.recordDailyReadingActivity(ayahsCount: 10, pagesCount: 1, on: today)

        let streaks = testDB.calculateStreaks(asOf: today)
        // Current streak reset to 1 (started anew today)
        XCTAssertEqual(streaks.currentStreak, 1)
        // Longest streak preserved at 3
        XCTAssertEqual(streaks.longestStreak, 3)
        // Total reading days incremented to 4
        XCTAssertEqual(streaks.totalReadingDays, 4)
    }

    // MARK: - Khatma progress counts pages

    func testKhatmaProgressCountsPagesNotAyahs() {
        XCTAssertEqual(KhatmaProgress.percent(pagesRead: 0, allAyahsRead: false), 0)
        XCTAssertEqual(KhatmaProgress.percent(pagesRead: 302, allAyahsRead: false), 50, accuracy: 0.001)
        XCTAssertEqual(KhatmaProgress.percent(pagesRead: 604, allAyahsRead: true), 100)
        // Every page touched but ayahs still unread: the khatma is not complete, so it never shows 100.
        XCTAssertEqual(KhatmaProgress.percent(pagesRead: 604, allAyahsRead: false), 99)
        XCTAssertEqual(KhatmaProgress.percent(pagesRead: 9999, allAyahsRead: false), 99)
        XCTAssertEqual(KhatmaProgress.percent(pagesRead: -3, allAyahsRead: false), 0)
    }

    @MainActor
    func testTrackerShowsThePercentOfPagesRead() throws {
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_page_pct_\(UUID().uuidString).sqlite")
        let db = QuranReadingDatabase(url: tempURL)
        let tracker = ReadingTracker(database: db)
        let khatma = tracker.activeKhatma
        // One ayah on each of 6 different pages is 6 of 604 pages, though it is 6 of 6236 ayahs.
        _ = db.recordReadAyahs(khatmaId: khatma.id, items: (1...6).map { (surah: 2, ayah: $0, page: $0 + 1) })
        tracker.refreshStats()
        XCTAssertEqual(tracker.khatmaPercent, 6.0 / 604.0 * 100.0, accuracy: 0.0001)
        // Many ayahs on one page is still one page.
        _ = db.recordReadAyahs(khatmaId: khatma.id, items: (7...40).map { (surah: 2, ayah: $0, page: 2) })
        tracker.refreshStats()
        XCTAssertEqual(tracker.khatmaPercent, 6.0 / 604.0 * 100.0, accuracy: 0.0001)
    }

    // MARK: - 4. Khatma Completion & Restart Tests

    func testCompleteKhatmaAndRestartNew() {
        let first = testDB.getOrCreateActiveKhatma()
        XCTAssertEqual(first.khatmaNumber, 1)

        // Add a bookmark before completion
        testDB.addBookmark(type: .ayah, surah: 2, ayah: 255, page: 42)

        // Complete the first khatma
        let completed = testDB.completeActiveKhatma(khatmaId: first.id)
        XCTAssertNotNil(completed)
        XCTAssertEqual(completed?.status, "completed")
        XCTAssertEqual(completed?.khatmaNumber, 1)

        // Lifetime completed khatmas count incremented
        XCTAssertEqual(testDB.completedKhatmasCount(), 1)

        // Starting new khatma automatically creates Khatma #2
        let second = testDB.getOrCreateActiveKhatma()
        XCTAssertEqual(second.khatmaNumber, 2)
        XCTAssertEqual(second.status, "active")
        XCTAssertEqual(testDB.readAyahsCount(khatmaId: second.id), 0)

        // Bookmarks must remain intact across khatmas
        XCTAssertEqual(testDB.allBookmarks().count, 1)
        XCTAssertTrue(testDB.isAyahBookmarked(surah: 2, ayah: 255))
    }

    // MARK: - 5. Reading Tracker & Screen Awake Tests

    @MainActor
    func testReadingTrackerScreenAwakeLogic() {
        let tracker = ReadingTracker(database: testDB)

        // Active scene with keepScreenAwake enabled
        tracker.configureScreenAwake(enabled: true, scenePhase: .active)
        XCTAssertTrue(UIApplication.shared.isIdleTimerDisabled)

        // Backgrounded app restores normal system auto-lock
        tracker.configureScreenAwake(enabled: true, scenePhase: .background)
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)

        // Inactive app restores normal system auto-lock
        tracker.configureScreenAwake(enabled: true, scenePhase: .inactive)
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)

        // User disables keepScreenAwake in Settings
        tracker.configureScreenAwake(enabled: false, scenePhase: .active)
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)

        // Re-enabling keepScreenAwake while active disables idle timer
        tracker.configureScreenAwake(enabled: true, scenePhase: .active)
        XCTAssertTrue(UIApplication.shared.isIdleTimerDisabled)

        // Cleanup: ensure idle timer is re-enabled
        tracker.configureScreenAwake(enabled: false, scenePhase: .background)
        XCTAssertFalse(UIApplication.shared.isIdleTimerDisabled)
    }

    // MARK: - 6. Surah Banner Tests

    func testSurahBannerMetadataAndAssets() {
        // Verify banner template image is present in app bundle or assets
        let hasImage = UIImage(named: "SurahBannerTemplate") != nil
            || Bundle.main.path(forResource: "SurahBannerTemplate", ofType: "png") != nil
            || Bundle(for: MushafPageView.self).path(forResource: "SurahBannerTemplate", ofType: "png") != nil
        XCTAssertTrue(hasImage, "SurahBannerTemplate asset must be loadable in app bundle")

        // Verify surah metadata for prominent surahs matches Quran canonical counts and types
        let fatiha = AdvancedQuranSearchData.surahMetadata[1]
        XCTAssertEqual(fatiha?.name, "الفاتحة")
        XCTAssertEqual(fatiha?.ayahCount, 7)
        XCTAssertEqual(fatiha?.type, .makkiyah)

        let baqarah = AdvancedQuranSearchData.surahMetadata[2]
        XCTAssertEqual(baqarah?.name, "البقرة")
        XCTAssertEqual(baqarah?.ayahCount, 286)
        XCTAssertEqual(baqarah?.type, .madaniyah)

        let aalImran = AdvancedQuranSearchData.surahMetadata[3]
        XCTAssertEqual(aalImran?.name, "آل عمران")
        XCTAssertEqual(aalImran?.ayahCount, 200)
        XCTAssertEqual(aalImran?.type, .madaniyah)

        let nas = AdvancedQuranSearchData.surahMetadata[114]
        XCTAssertEqual(nas?.name, "الناس")
        XCTAssertEqual(nas?.ayahCount, 6)
        XCTAssertEqual(nas?.type, .makkiyah)
    }

    // MARK: - 7. Proportional Page Dwell & Reading Progress Tests

    func testProportionalPageDwellCalculation() {
        let totalAyahsOnPage = 6

        // Less than 1 second (flick/swipe): 0 ayahs
        let zeroAyahs = Int(Double(totalAyahsOnPage) * min(1.0, 0.5 / 30.0))
        XCTAssertEqual(zeroAyahs, 0)

        // User's exact example: 6 ayahs on page, 12 seconds stayed -> 2 ayahs completed
        let twelveSecondsAyahs = Int(Double(totalAyahsOnPage) * min(1.0, 12.0 / 30.0))
        XCTAssertEqual(twelveSecondsAyahs, 2)

        // 15 seconds: 3 ayahs completed
        let fifteenSecondsAyahs = Int(Double(totalAyahsOnPage) * min(1.0, 15.0 / 30.0))
        XCTAssertEqual(fifteenSecondsAyahs, 3)

        // 30 seconds: all 6 ayahs completed
        let thirtySecondsAyahs = Int(Double(totalAyahsOnPage) * min(1.0, 30.0 / 30.0))
        XCTAssertEqual(thirtySecondsAyahs, 6)

        // Greater than 30 seconds (e.g. 45s): capped at 6 ayahs
        let fortyFiveSecondsAyahs = Int(Double(totalAyahsOnPage) * min(1.0, 45.0 / 30.0))
        XCTAssertEqual(fortyFiveSecondsAyahs, 6)
    }

    // MARK: - 8. Manual Reading Session Tests

    func testManualReadingSessionRecording() {
        let khatma = testDB.getOrCreateActiveKhatma()

        // Manually record Surah Al-Fatiha (Ayahs 1 to 7 on Page 1)
        var items: [(surah: Int, ayah: Int, page: Int)] = []
        for a in 1...7 {
            items.append((surah: 1, ayah: a, page: 1))
        }

        let recorded = testDB.recordReadAyahs(khatmaId: khatma.id, items: items)
        XCTAssertEqual(recorded, 7)

        let fatihaCount = testDB.readAyahsCountForSurah(khatmaId: khatma.id, surah: 1)
        XCTAssertEqual(fatihaCount, 7)

        let totalRead = testDB.readAyahsCount(khatmaId: khatma.id)
        XCTAssertEqual(totalRead, 7)

        // Verify daily reading activity was recorded
        let streaks = testDB.recordDailyReadingActivity(ayahsCount: recorded, pagesCount: 1, on: Date())
        XCTAssertGreaterThanOrEqual(streaks.currentStreak, 1)
    }

    // MARK: - 9. Surah Progress Filter Tests

    func testSurahProgressRemainingFilter() {
        let khatma = testDB.getOrCreateActiveKhatma()

        // Al-Fatiha: 7/7 ayahs (100% completed)
        var fatihaItems: [(surah: Int, ayah: Int, page: Int)] = []
        for a in 1...7 { fatihaItems.append((surah: 1, ayah: a, page: 1)) }
        testDB.recordReadAyahs(khatmaId: khatma.id, items: fatihaItems)

        // Al-Baqarah: 10/286 ayahs (partially read)
        var baqarahItems: [(surah: Int, ayah: Int, page: Int)] = []
        for a in 1...10 { baqarahItems.append((surah: 2, ayah: a, page: 2)) }
        testDB.recordReadAyahs(khatmaId: khatma.id, items: baqarahItems)

        let fatihaProg = SurahProgress(
            surahNumber: 1,
            surahName: "الفاتحة",
            readAyahsCount: testDB.readAyahsCountForSurah(khatmaId: khatma.id, surah: 1),
            totalAyahsCount: 7,
            firstPage: 1
        )
        let baqarahProg = SurahProgress(
            surahNumber: 2,
            surahName: "البقرة",
            readAyahsCount: testDB.readAyahsCountForSurah(khatmaId: khatma.id, surah: 2),
            totalAyahsCount: 286,
            firstPage: 2
        )
        let aalImranProg = SurahProgress(
            surahNumber: 3,
            surahName: "آل عمران",
            readAyahsCount: 0,
            totalAyahsCount: 200,
            firstPage: 50
        )

        let all = [fatihaProg, baqarahProg, aalImranProg]

        // Remaining filter must EXCLUDE completed Al-Fatiha and INCLUDE Al-Baqarah & Aal-Imran
        let remaining = all.filter { !$0.isCompleted }
        XCTAssertEqual(remaining.count, 2)
        XCTAssertTrue(remaining.contains { $0.surahNumber == 2 })
        XCTAssertTrue(remaining.contains { $0.surahNumber == 3 })
        XCTAssertFalse(remaining.contains { $0.surahNumber == 1 })

        // Completed filter must contain only Al-Fatiha
        let completed = all.filter(\.isCompleted)
        XCTAssertEqual(completed.count, 1)
        XCTAssertEqual(completed.first?.surahNumber, 1)

        // Started filter must contain only Al-Baqarah
        let started = all.filter(\.isStarted)
        XCTAssertEqual(started.count, 1)
        XCTAssertEqual(started.first?.surahNumber, 2)

        // Remaining count checks
        XCTAssertEqual(fatihaProg.remainingAyahsCount, 0)
        XCTAssertEqual(baqarahProg.remainingAyahsCount, 276)
        XCTAssertEqual(aalImranProg.remainingAyahsCount, 200)
    }

    // MARK: - 8. Mutshabehat Magazine View Tests

    func testMutshabehatMagazineThemeColors() {
        // Palette must have 12 vibrant editorial colors
        XCTAssertEqual(MutshabehatMagazineTheme.palette.count, 12)

        // Custom colors are respected, adjusted only as far as needed to read as text in both modes.
        let light = UITraitCollection(userInterfaceStyle: .light), dark = UITraitCollection(userInterfaceStyle: .dark)
        for hex in ["#FF5733", "#0F5132", "#F2C94C"] {
            let color = UIColor(MutshabehatMagazineTheme.color(for: "group-1", customColor: hex))
            for traits in [light, dark] {
                let background = UIColor.secondarySystemGroupedBackground.resolvedColor(with: traits)
                XCTAssertGreaterThanOrEqual(color.resolvedColor(with: traits).contrast(with: background), 4.5, "\(hex)")
            }
        }
        let readable = UIColor(MutshabehatMagazineTheme.color(for: "group-1", customColor: "#1D4ED8"))
        XCTAssertEqual(readable.resolvedColor(with: light).relativeLuminance,
                       UIColor(Color(hex: "#1D4ED8")).relativeLuminance, accuracy: 0.001)

        // The default colour of a group is the same on every launch (it used `String.hashValue`).
        XCTAssertEqual(UIColor(MutshabehatMagazineTheme.color(for: "group-7", customColor: "")).resolvedColor(with: light),
                       UIColor(MutshabehatMagazineTheme.color(for: "group-7", customColor: "")).resolvedColor(with: light))

        // Default or empty colors must map to the rich magazine palette based on ID hash
        let colorA = MutshabehatMagazineTheme.color(for: "group-1", customColor: "#55b94f")
        let colorB = MutshabehatMagazineTheme.color(for: "group-2", customColor: "")
        XCTAssertNotNil(colorA)
        XCTAssertNotNil(colorB)
    }

    // MARK: - 9. iCloud Sync Tests

    func testSyncManifestParsing() throws {
        let json = """
        {
          "schema_version": 1,
          "exported_at": "2026-10-03T06:22:13Z",
          "source_of_truth": "https://mutshabehat-v2.vercel.app",
          "databases": {
            "mutshabehat": {
              "file": "mutshabehat.sqlite",
              "json_file": "mutshabehat.json",
              "groups_count": 251,
              "verses_count": 943,
              "parts_count": 3054,
              "sha256": "8c084fc661838c9257854b51c89ef96bbff3dd8991cde2d0fbed01b677b78985",
              "size_bytes": 1298432
            },
            "qiraat": {
              "file": "qiraat.sqlite",
              "page_count": 604,
              "variants_count": 3819,
              "rulings_count": 12391,
              "sha256": "17b0f553259bb923e55e2ae92c5e159d70c5e6366a1914129b63bad644d3d705",
              "size_bytes": 30466048
            }
          }
        }
        """.data(using: .utf8)!

        let manifest = try JSONDecoder().decode(SyncManifest.self, from: json)
        XCTAssertEqual(manifest.schemaVersion, 1)
        XCTAssertEqual(manifest.sourceOfTruth, "https://mutshabehat-v2.vercel.app")
        XCTAssertEqual(manifest.databases["mutshabehat"]?.groupsCount, 251)
        XCTAssertEqual(manifest.databases["mutshabehat"]?.versesCount, 943)
        XCTAssertEqual(manifest.databases["mutshabehat"]?.partsCount, 3054)
        XCTAssertEqual(manifest.databases["qiraat"]?.pageCount, 604)
        XCTAssertEqual(manifest.databases["qiraat"]?.rulingsCount, 12391)
    }

    func testICloudSyncFolderDiscovery() throws {
#if !targetEnvironment(simulator)
        // A device finds the folder only through one the user picked (or an iCloud container the app is entitled
        // to); with neither it is correctly not connected. Only the simulator can resolve the Mac's folder.
        throw XCTSkip("the host's iCloud Drive folder exists only in the simulator")
#endif
        let service = ICloudDatabaseSyncService.shared
        service.refreshConnectionStatus()
        let folder = service.resolveSyncFolder()
        if ProcessInfo.processInfo.environment["QIRAAT_TEST_ISOLATION"] == "1" {
            XCTAssertNil(folder, "An isolated test launch must not resolve the host's iCloud folder")
            XCTAssertFalse(service.isConnected)
            return
        }
        // On macOS with iCloud Drive, folder should resolve to Mushaf_Qiraat
        XCTAssertNotNil(folder)
        if let folder {
            XCTAssertTrue(folder.path.contains("Mushaf_Qiraat"))
        }
    }

    func testMutshabehatDatabaseHotReloadNotification() {
        let expectation = expectation(forNotification: .mutshabehatDatabaseDidUpdate, object: nil)
        NotificationCenter.default.post(name: .mutshabehatDatabaseDidUpdate, object: nil)
        wait(for: [expectation], timeout: 1.0)
    }

    func testPage008QiraatRulingsMatchWebapp() throws {
        try HostFiles.requireBuildMachineFiles()
        let qiraatDir = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent()
            .appendingPathComponent("Generated/Qiraat")
        let store = try QiraatStore(directory: qiraatDir)
        guard let page8 = store.page(8) else {
            XCTFail("Page 8 must load from QiraatStore")
            return
        }

        // The snapshot grows as the web database does, so only the page's shape is checked here, not its size.
        XCTAssertFalse(page8.variants.isEmpty)
        XCTAssertFalse(page8.rulings.isEmpty)

        // Check specific rulings that were previously missing in iOS:
        // Ayah 49: وَإِذْ (1), نَجَّيْنَـٰكُم (2), مِّنْ (3), ءَالِ (4), يَسُومُونَكُمْ (6), سُوٓءَ (7), أَبْنَآءَكُمْ (10)
        let ayah49Rulings = page8.rulings.filter { $0.surah == 2 && $0.ayah == 49 }
        XCTAssertGreaterThanOrEqual(ayah49Rulings.count, 15)

        let marks = store.marks(page: 8)
        XCTAssertNotNil(marks)

        // Verify ruling markers for Ayah 49, words 1, 2, 6, 7
        let w1Ruling = marks?.rulingMarker(surah: 2, ayah: 49, token: 1, filter: .all)
        XCTAssertEqual(w1Ruling?.color, "#DC2626") // USUL_TAHQIQ (Red)

        let w2Ruling = marks?.rulingMarker(surah: 2, ayah: 49, token: 2, filter: .all)
        XCTAssertEqual(w2Ruling?.color, "#DB2777") // USUL_MIM_JAM (Pink/Magenta)

        let w6Ruling = marks?.rulingMarker(surah: 2, ayah: 49, token: 6, filter: .all)
        XCTAssertEqual(w6Ruling?.color, "#DB2777") // USUL_MIM_JAM (Pink/Magenta)

        let w7Ruling = marks?.rulingMarker(surah: 2, ayah: 49, token: 7, filter: .all)
        XCTAssertEqual(w7Ruling?.color, "#DC2626") // USUL_TAHQIQ (Red)
    }

    @MainActor
    func testTrackerReportsProgressToTheInjectedSyncAndNotToTheSharedService() throws {
        final class SpySync: ReadingSyncing {
            @MainActor var pushes = 0
            @MainActor var scheduled = 0
            @MainActor func scheduleDebouncedReadingPush() { scheduled += 1 }
            @MainActor func pushReadingToICloud() { pushes += 1 }
        }
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_reading_\(UUID().uuidString).sqlite")
        let spy = SpySync()
        let tracker = ReadingTracker(database: QuranReadingDatabase(url: tempURL), sync: spy)
        let library = try MushafLibrary()

        tracker.markSurahCompleted(1, library: library)
        XCTAssertEqual(spy.pushes, 1)
        tracker.markSurahCompleted(1, completed: false, library: library)
        XCTAssertEqual(spy.pushes, 2)
    }

    /// Control Center, a call or a notification pull-down makes the app inactive, which stops the page timer. Coming
    /// back is not a page turn, so nothing restarted it and the rest of the session earned no reading credit.
    @MainActor
    func testTrackerKeepsTimingThePageAfterTheAppWasInactive() throws {
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_reading_\(UUID().uuidString).sqlite")
        let tracker = ReadingTracker(database: QuranReadingDatabase(url: tempURL))
        let library = try MushafLibrary()

        tracker.pageDidChange(to: 10, library: library)
        XCTAssertTrue(tracker.isTimingPage)

        tracker.flushCurrentPageDwell(library: library)   // the app went inactive
        XCTAssertFalse(tracker.isTimingPage)

        tracker.resumeCurrentPage(library: library)       // and came back to the same page
        XCTAssertTrue(tracker.isTimingPage)
    }

    @MainActor
    func testNextUnreadAyahAndPageNavigation() throws {
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_reading_\(UUID().uuidString).sqlite")
        let db = QuranReadingDatabase(url: tempURL)
        let tracker = ReadingTracker(database: db)
        let library = try MushafLibrary()

        guard let surah7 = library.surahs.first(where: { $0.number == 7 }) else {
            XCTFail("Surah 7 must exist in library")
            return
        }

        // Initially with 0 ayahs read: should start from ayah 1 / page 151
        XCTAssertEqual(tracker.nextUnreadAyah(for: 7, library: library), 1)
        XCTAssertEqual(tracker.nextUnreadPage(for: surah7, library: library), 151)

        // Simulate user reading ayahs 1..34 of Surah 7
        var readItems: [(surah: Int, ayah: Int, page: Int)] = []
        for a in 1...34 {
            let p = library.page(of: AyahKey(surah: 7, ayah: a)) ?? 151
            readItems.append((surah: 7, ayah: a, page: p))
        }
        _ = db.recordReadAyahs(khatmaId: tracker.activeKhatma.id, items: readItems)

        // User requirement: When pressing Surah 7 in statistics tab, go directly to ayah 35 / page 154
        let nextAyah = tracker.nextUnreadAyah(for: 7, library: library)
        XCTAssertEqual(nextAyah, 35)

        let targetPage = tracker.nextUnreadPage(for: surah7, library: library)
        XCTAssertEqual(targetPage, 154) // Ayah 7:35 is on page 154, NOT beginning of surah (151)
    }

    @MainActor
    func testMushafFontLoadsProperly() {
        let font = MushafLibrary.mushafFont(size: 24)
        XCTAssertEqual(font.fontName, "KFGQPCUthmanicScriptHAFS")
    }

    func testLifetimeReadAyahsAccumulation() {
        // Record 10 ayahs in khatma 1
        let khatma1 = testDB.getOrCreateActiveKhatma()
        let items1 = (1...10).map { (surah: 1, ayah: $0, page: 1) }
        _ = testDB.recordReadAyahs(khatmaId: khatma1.id, items: items1)
        testDB.recordDailyReadingActivity(ayahsCount: 10, pagesCount: 1, on: Date())

        XCTAssertGreaterThanOrEqual(testDB.lifetimeReadAyahsCount(), 10)

        // Complete khatma 1
        _ = testDB.completeActiveKhatma(khatmaId: khatma1.id)

        // Record 15 ayahs in khatma 2
        let khatma2 = testDB.getOrCreateActiveKhatma()
        let items2 = (1...15).map { (surah: 2, ayah: $0, page: 2) }
        _ = testDB.recordReadAyahs(khatmaId: khatma2.id, items: items2)
        testDB.recordDailyReadingActivity(ayahsCount: 15, pagesCount: 2, on: Date())

        // Cumulative count must reflect total ayahs across all sessions/khatmas
        let total = testDB.lifetimeReadAyahsCount()
        XCTAssertGreaterThanOrEqual(total, 25)
    }

    /// The Statistics screen froze for 10-15 s when a sync or merge held the database lock, because its queries ran on
    /// the main thread. The snapshot must be gathered off the main thread: while another thread holds the lock, the
    /// main actor stays free, and the snapshot arrives once the lock is released.
    @MainActor
    func testStatisticsSnapshotDoesNotBlockMainActorWhileDatabaseLocked() async throws {
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_stats_lock_\(UUID().uuidString).sqlite")
        let db = QuranReadingDatabase(url: tempURL)
        let tracker = ReadingTracker(database: db)
        let library = try MushafLibrary()

        let release = Self.holdLock(of: db)
        let started = Date()
        let snapshotTask = Task { await tracker.loadStatisticsSnapshot(library: library) }
        try await Task.sleep(nanoseconds: 300_000_000)
        // Reaching this line proves the main actor was not parked on the lock.
        XCTAssertLessThan(Date().timeIntervalSince(started), 2.0)
        var finished = false
        Task { _ = await snapshotTask.value; finished = true }
        try await Task.sleep(nanoseconds: 200_000_000)
        XCTAssertFalse(finished, "snapshot must wait for the lock, not read around it")

        release()
        let snapshot = await snapshotTask.value
        XCTAssertEqual(snapshot.surahsProgress.count, library.surahs.count)
        XCTAssertEqual(snapshot.weeklyDays.count, 7)
    }

    /// Adding progress waited for the database lock on the main thread, so a running sync froze the screen. The write
    /// and the statistics must run off the main thread: while another thread holds the lock the main actor stays
    /// free, and the session is stored (and the numbers published) once the lock is released.
    @MainActor
    func testManualSessionDoesNotBlockMainActorWhileDatabaseLocked() async throws {
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_add_lock_\(UUID().uuidString).sqlite")
        let db = QuranReadingDatabase(url: tempURL)
        let tracker = ReadingTracker(database: db)
        let library = try MushafLibrary()

        let release = Self.holdLock(of: db)
        let started = Date()
        let recordTask = Task {
            await tracker.recordManualSession(fromSurah: 1, fromAyah: 1, toSurah: 1, toAyah: 7, sessionDate: Date(),
                                              durationMinutes: 5, fromMemory: false, library: library)
        }
        try await Task.sleep(nanoseconds: 300_000_000)
        // Reaching this line proves the main actor was not parked on the lock.
        XCTAssertLessThan(Date().timeIntervalSince(started), 2.0)
        XCTAssertEqual(tracker.totalAyahsRead, 0, "nothing is published before the write finishes")

        release()
        let recorded = await recordTask.value
        XCTAssertEqual(recorded, 7)
        XCTAssertEqual(tracker.totalAyahsRead, 7)
    }

    /// Takes the database lock on a background thread (NSLock cannot be used from async code) and returns the release call.
    private static func holdLock(of db: QuranReadingDatabase) -> () -> Void {
        let acquired = DispatchSemaphore(value: 0)
        let release = DispatchSemaphore(value: 0)
        DispatchQueue.global(qos: .userInitiated).async {
            db.lock.lock()
            acquired.signal()
            release.wait()
            db.lock.unlock()
        }
        acquired.wait()
        return { release.signal() }
    }

    @MainActor
    func testFullSurahManualSessionRecording() async throws {
        let tempURL = FileManager.default.temporaryDirectory.appendingPathComponent("test_full_surah_\(UUID().uuidString).sqlite")
        let db = QuranReadingDatabase(url: tempURL)
        let tracker = ReadingTracker(database: db)
        let library = try MushafLibrary()

        // Record full Surah Al-Fatiha (7 ayahs)
        let count = await tracker.recordManualSession(
            fromSurah: 1,
            fromAyah: 1,
            toSurah: 1,
            toAyah: 7,
            sessionDate: Date(),
            durationMinutes: 5,
            fromMemory: false,
            library: library
        )

        XCTAssertEqual(count, 7)
        let stats = tracker.statsOverview(library: library)
        XCTAssertEqual(stats.totalAyahsReadInCurrentKhatma, 7)
        XCTAssertGreaterThanOrEqual(stats.lifetimeAyahsRead, 7)
        XCTAssertEqual(stats.completedSurahsCount, 1)
        XCTAssertGreaterThanOrEqual(stats.lifetimeReadingSeconds, 300) // 5 minutes = 300 seconds
        XCTAssertFalse(stats.formattedLifetimeDuration.isEmpty)
    }

    func testReadingDurationTrackingAndAccumulation() {
        let today = Date()
        let calendar = Calendar.current
        guard let yesterday = calendar.date(byAdding: .day, value: -1, to: today) else {
            XCTFail("Date calculation failed")
            return
        }

        // Record 1800 seconds (30 mins) yesterday
        testDB.recordDailyReadingActivity(ayahsCount: 20, pagesCount: 2, seconds: 1800, on: yesterday)
        // Record 900 seconds (15 mins) today
        testDB.recordDailyReadingActivity(ayahsCount: 15, pagesCount: 1, seconds: 900, on: today)

        let totalSeconds = testDB.lifetimeReadingSeconds()
        XCTAssertEqual(totalSeconds, 2700) // 45 mins total

        let dayFormatter = DateFormatter()
        dayFormatter.dateFormat = "yyyy-MM-dd"
        let todayStr = dayFormatter.string(from: today)
        let yesterdayStr = dayFormatter.string(from: yesterday)

        let todaySec = testDB.readingSeconds(for: todayStr)
        XCTAssertEqual(todaySec, 900)

        let yesterdaySec = testDB.readingSeconds(for: yesterdayStr)
        XCTAssertEqual(yesterdaySec, 1800)

        let map = testDB.readingSecondsMap(startingFrom: yesterday, endingAt: today)
        XCTAssertEqual(map[todayStr], 900)
        XCTAssertEqual(map[yesterdayStr], 1800)

        let status = WeeklyDayStatus(dateString: todayStr, dayNameAr: "الأحد", dayNumber: "١", isRead: true, isToday: true, readingSeconds: 900)
        XCTAssertTrue(status.formattedDuration.contains("١٥") && status.formattedDuration.contains("د"))

        let statusLong = WeeklyDayStatus(dateString: yesterdayStr, dayNameAr: "السبت", dayNumber: "٣٠", isRead: true, isToday: false, readingSeconds: 3900) // 1h 5m
        XCTAssertTrue(statusLong.formattedDuration.contains("١") && statusLong.formattedDuration.contains("س"))
    }

    @MainActor
    func testMarkSurahCompletedTwiceDoesNotDuplicateRecords() throws {
        let tracker = ReadingTracker(database: testDB)
        let library = try MushafLibrary()

        // Complete Surah 1 (Al-Fatihah, 7 ayahs)
        tracker.markSurahCompleted(1, completed: true, library: library)
        let firstRead = testDB.readAyahsCountForSurah(khatmaId: tracker.activeKhatma.id, surah: 1)
        XCTAssertEqual(firstRead, 7)
        let firstStats = tracker.statsOverview(library: library)
        XCTAssertEqual(firstStats.totalAyahsReadInCurrentKhatma, 7)

        // Complete Surah 1 AGAIN (must be idempotent: no duplicate records)
        tracker.markSurahCompleted(1, completed: true, library: library)
        let secondRead = testDB.readAyahsCountForSurah(khatmaId: tracker.activeKhatma.id, surah: 1)
        XCTAssertEqual(secondRead, 7, "Selecting an already completed surah must not duplicate read ayah records")
        let secondStats = tracker.statsOverview(library: library)
        XCTAssertEqual(secondStats.totalAyahsReadInCurrentKhatma, 7, "Total ayahs read must remain 7")
    }

    @MainActor
    func testSurahProgressBatchLoadingAndPersistenceRoundTrip() throws {
        let tracker = ReadingTracker(database: testDB)
        let library = try MushafLibrary()

        // 1. Mark Surahs 1 and 114 completed
        tracker.markSurahCompleted(1, completed: true, library: library)
        tracker.markSurahCompleted(114, completed: true, library: library)

        // 2. Batch load all progress
        let allProgress = tracker.allSurahProgress(library: library)
        XCTAssertEqual(allProgress.count, 114)
        let s1 = try XCTUnwrap(allProgress.first { $0.surahNumber == 1 })
        XCTAssertTrue(s1.isCompleted)
        XCTAssertEqual(s1.readAyahsCount, 7)
        let s114 = try XCTUnwrap(allProgress.first { $0.surahNumber == 114 })
        XCTAssertTrue(s114.isCompleted)
        XCTAssertEqual(s114.readAyahsCount, 6)

        // 3. Deselect Surah 1
        tracker.markSurahCompleted(1, completed: false, library: library)
        let updatedProgress = tracker.allSurahProgress(library: library)
        let s1Updated = try XCTUnwrap(updatedProgress.first { $0.surahNumber == 1 })
        XCTAssertFalse(s1Updated.isCompleted)
        XCTAssertEqual(s1Updated.readAyahsCount, 0)

        // 4. Persistence round-trip: reopen DB at same URL
        let reopenedDB = QuranReadingDatabase(url: testDB.fileURL)
        let reopenedCounts = reopenedDB.readAyahsCountsBySurah(khatmaId: tracker.activeKhatma.id)
        XCTAssertNil(reopenedCounts[1])
        XCTAssertEqual(reopenedCounts[114], 6)
    }

    func testReadingProgressTierClassification() {
        // Low tier: 0% up to < 34%
        let tier0 = ReadingProgressTier(percentage: 0.0)
        XCTAssertEqual(tier0, .low)
        XCTAssertEqual(tier0.color, .danger)

        let tier20 = ReadingProgressTier(percentage: 20.0)
        XCTAssertEqual(tier20, .low)
        XCTAssertEqual(tier20.color, .danger)

        // Medium tier: 34% up to < 75%
        let tier34 = ReadingProgressTier(percentage: 34.0)
        XCTAssertEqual(tier34, .medium)
        XCTAssertEqual(tier34.color, .caution)

        let tier60 = ReadingProgressTier(percentage: 60.0)
        XCTAssertEqual(tier60, .medium)
        XCTAssertEqual(tier60.color, .caution)

        // High tier: >= 75%
        let tier75 = ReadingProgressTier(percentage: 75.0)
        XCTAssertEqual(tier75, .high)
        XCTAssertEqual(tier75.color, .progress)

        let tier100 = ReadingProgressTier(percentage: 100.0)
        XCTAssertEqual(tier100, .high)
        XCTAssertEqual(tier100.color, .progress)
    }

    func testDailyHeatLevelProgression() {
        // Not read
        let heatNone = DailyHeatLevel(seconds: 0, isRead: false)
        XCTAssertEqual(heatNone, .none)
        XCTAssertEqual(heatNone.fillColor, .clear)

        // Light: 1 - 10m (<= 600s)
        let heatLight = DailyHeatLevel(seconds: 300, isRead: true)
        XCTAssertEqual(heatLight, .light)
        XCTAssertEqual(heatLight.textColor, .primary)

        // Medium: 10 - 30m (601 - 1800s)
        let heatMedium = DailyHeatLevel(seconds: 1200, isRead: true)
        XCTAssertEqual(heatMedium, .medium)
        XCTAssertEqual(heatMedium.textColor, .white)

        // High: 30 - 60m (1801 - 3600s)
        let heatHigh = DailyHeatLevel(seconds: 2400, isRead: true)
        XCTAssertEqual(heatHigh, .high)
        XCTAssertEqual(heatHigh.textColor, .white)

        // Deep: > 60m (> 3600s)
        let heatDeep = DailyHeatLevel(seconds: 4000, isRead: true)
        XCTAssertEqual(heatDeep, .deep)
        XCTAssertEqual(heatDeep.textColor, .white)
    }

    // MARK: - Daily Reading Progress Chart Tests

    private func chartCalendar() -> Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone.autoupdatingCurrent
        return calendar
    }

    private func chartDay(_ string: String) -> Date {
        QuranReadingDatabase.dayFormatter.date(from: string)!
    }

    func testChartMetricFormatsValuesWithUnits() {
        XCTAssertEqual(ReadingChartMetric.ayahs.formatted(201, isArabic: true), "٢٠١ آية")
        XCTAssertEqual(ReadingChartMetric.ayahs.formatted(201, isArabic: false), "201 ayahs")
        XCTAssertEqual(ReadingChartMetric.pages.formatted(32, isArabic: true), "٣٢ صفحة")
        XCTAssertEqual(ReadingChartMetric.pages.formatted(4.57, isArabic: false), "4.6 pages")
        XCTAssertEqual(ReadingChartMetric.juz.formatted(1.6, isArabic: true), "١٫٦ جزء")
        XCTAssertEqual(ReadingChartMetric.juz.formatted(1.6, isArabic: false), "1.6 juz’")
        // A value that rounds to a whole number shows no decimal.
        XCTAssertEqual(ReadingChartMetric.juz.formatted(1.96, isArabic: false), "2 juz’")
        XCTAssertEqual(ReadingChartMetric.juz.formatted(0, isArabic: true), "٠ جزء")
    }

    func testChartMetricAndRangeTitles() {
        XCTAssertEqual(ReadingChartMetric.allCases.map { $0.title(isArabic: true) }, ["الآيات", "الصفحات", "الأجزاء"])
        XCTAssertEqual(ReadingChartMetric.allCases.map { $0.title(isArabic: false) }, ["Ayahs", "Pages", "Juz’"])
        XCTAssertEqual(ReadingChartRange.allCases.map(\.rawValue), [7, 14, 30])
        XCTAssertEqual(ReadingChartRange.allCases.map { $0.title(isArabic: true) }, ["٧ أيام", "١٤ يومًا", "٣٠ يومًا"])
        XCTAssertEqual(ReadingChartRange.allCases.map { $0.title(isArabic: false) }, ["7 Days", "14 Days", "30 Days"])
    }

    func testChartPointsCoverEveryDayOfTheRangeEndingToday() {
        let records = [
            ReadingDayRecord(dateString: "2026-11-13", ayahsRead: 201, pagesRead: 32, secondsRead: 2640, lastReadAt: Date()),
            ReadingDayRecord(dateString: "2026-11-10", ayahsRead: 50, pagesRead: 0, secondsRead: 0, lastReadAt: Date()),
            // Outside the 7-day window: must not appear.
            ReadingDayRecord(dateString: "2026-11-01", ayahsRead: 999, pagesRead: 99, secondsRead: 9, lastReadAt: Date()),
        ]
        let points = DailyReadingChartPoint.points(
            for: .days7, from: records, today: chartDay("2026-11-13").addingTimeInterval(3600 * 15), calendar: chartCalendar()
        )

        XCTAssertEqual(points.map(\.dateString), [
            "2026-11-07", "2026-11-08", "2026-11-09", "2026-11-10", "2026-11-11", "2026-11-12", "2026-11-13",
        ])
        XCTAssertEqual(points.map(\.ayahs), [0, 0, 0, 50, 0, 0, 201])
        XCTAssertEqual(points.map(\.pages), [0, 0, 0, 0, 0, 0, 32])
        XCTAssertEqual(points.last?.seconds, 2640)
        XCTAssertEqual(DailyReadingChartPoint.points(for: .days30, from: records, today: chartDay("2026-11-13"), calendar: chartCalendar()).count, 30)
    }

    func testChartJuzComesFromPagesAndFallsBackToAyahs() {
        func point(ayahs: Int, pages: Int) -> DailyReadingChartPoint {
            DailyReadingChartPoint(date: Date(), dateString: "2026-11-13", ayahs: ayahs, pages: pages, seconds: 0)
        }
        // The whole Mushaf is exactly 30 juz’ by either measure.
        XCTAssertEqual(point(ayahs: 0, pages: 604).juz, 30, accuracy: 0.0001)
        XCTAssertEqual(point(ayahs: 6236, pages: 0).juz, 30, accuracy: 0.0001)
        // Pages win when both are logged.
        XCTAssertEqual(point(ayahs: 6236, pages: 302).juz, 15, accuracy: 0.0001)
        XCTAssertEqual(point(ayahs: 0, pages: 0).juz, 0)
    }

    func testChartSummaryTotalsAverageAndAxis() {
        let records = [
            ReadingDayRecord(dateString: "2026-11-13", ayahsRead: 100, pagesRead: 20, lastReadAt: Date()),
            ReadingDayRecord(dateString: "2026-11-12", ayahsRead: 40, pagesRead: 8, lastReadAt: Date()),
        ]
        let points = DailyReadingChartPoint.points(for: .days7, from: records, today: chartDay("2026-11-13"), calendar: chartCalendar())

        let pages = ReadingChartSummary(points: points, metric: .pages)
        XCTAssertEqual(pages.total, 28)
        XCTAssertEqual(pages.average, 4, accuracy: 0.0001)
        XCTAssertEqual(pages.peak, 20)
        XCTAssertEqual(pages.axisMaximum(for: .pages), 23)

        let empty = ReadingChartSummary(points: DailyReadingChartPoint.points(for: .days7, from: [], today: chartDay("2026-11-13"), calendar: chartCalendar()), metric: .juz)
        XCTAssertEqual(empty.total, 0)
        XCTAssertEqual(empty.axisMaximum(for: .juz), 1)
        XCTAssertEqual(ReadingChartSummary(points: [], metric: .ayahs).average, 0)
    }

    // MARK: - 5. Day Detail & Edits Tests

    func testDayDetailListsCompletedSurahsAndAppliesAdditionsAndDeletions() throws {
        let khatma = testDB.getOrCreateActiveKhatma()
        let day = chartDay("2026-11-25").addingTimeInterval(12 * 3600)
        let prevDay = chartDay("2026-11-24").addingTimeInterval(12 * 3600)

        let fatihah = (1...7).map { (surah: 1, ayah: $0, page: 1) }
        let baqarahStart = (1...5).map { (surah: 2, ayah: $0, page: 2) }
        XCTAssertEqual(testDB.recordReading(khatmaId: khatma.id, items: fatihah + baqarahStart, at: day, pagesCount: 2, seconds: 900) { $0 }, 12)
        XCTAssertEqual(testDB.recordReading(khatmaId: khatma.id, items: [(surah: 112, ayah: 1, page: 604)], at: prevDay, pagesCount: 1, seconds: 300) { $0 }, 1)

        let detail = testDB.dayDetail(for: "2026-11-25", khatmaId: khatma.id)
        XCTAssertEqual(detail.completedSurahs.map(\.surahNumber), [1, 2])
        XCTAssertEqual(detail.completedSurahs[0].ayahs, [1, 2, 3, 4, 5, 6, 7])
        XCTAssertEqual(detail.completedSurahs[1].ayahs, [1, 2, 3, 4, 5])
        XCTAssertEqual(detail.activityEvents.count, 1)
        XCTAssertEqual(detail.summary?.ayahsRead, 12)

        // Delete Surah 2's 5 ayahs from that day and stage Surah 113 (5 ayahs, page 604, 10m).
        let added = PendingDayReadingAddition(
            label: "الفلق",
            items: (1...5).map { (surah: 113, ayah: $0, page: 604) },
            pageCount: 1,
            durationMinutes: 10
        )
        let saved = testDB.applyDayEdits(
            khatmaId: khatma.id,
            dateString: "2026-11-25",
            removedSurahAyahs: [(surah: 2, ayahs: [1, 2, 3, 4, 5], pageCount: 1)],
            removedEventIds: [],
            removeLegacy: false,
            additions: [added],
            on: day
        )
        XCTAssertTrue(saved)

        let updated = testDB.dayDetail(for: "2026-11-25", khatmaId: khatma.id)
        XCTAssertEqual(updated.completedSurahs.map(\.surahNumber), [1, 113])
        XCTAssertEqual(updated.summary?.ayahsRead, 12) // 12 - 5 + 5
        XCTAssertEqual(updated.summary?.pagesRead, 2)  // 2 - 1 + 1
        XCTAssertEqual(testDB.readAyahsCount(khatmaId: khatma.id), 13) // Fatihah(7) + 112:1(1) + 113(5)

        // Remove all items from 2026-11-25: reading_days row is removed too, leaving 2026-11-24 intact.
        let cleared = testDB.applyDayEdits(
            khatmaId: khatma.id,
            dateString: "2026-11-25",
            removedSurahAyahs: [
                (surah: 1, ayahs: Array(1...7), pageCount: 1),
                (surah: 113, ayahs: Array(1...5), pageCount: 1),
            ],
            removedEventIds: updated.activityEvents.map(\.id),
            removeLegacy: updated.legacyActivity != nil,
            additions: [],
            on: day
        )
        XCTAssertTrue(cleared)
        let emptyDay = testDB.dayDetail(for: "2026-11-25", khatmaId: khatma.id)
        XCTAssertNil(emptyDay.summary)
        XCTAssertTrue(emptyDay.completedSurahs.isEmpty)
        XCTAssertEqual(testDB.allReadingDays().map(\.dateString), ["2026-11-24"])
        XCTAssertEqual(testDB.readAyahsCount(khatmaId: khatma.id), 1)
    }

    @MainActor
    func testDayAyahDeletionTombstonesPreventMergeResurrection() throws {
        let dir = tempDirectoryURL.appendingPathComponent("merge-tombstones")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let dbA = QuranReadingDatabase(url: dir.appendingPathComponent("a.sqlite"))
        let dbB = QuranReadingDatabase(url: dir.appendingPathComponent("b.sqlite"))
        let kA = dbA.getOrCreateActiveKhatma()
        let kB = dbB.getOrCreateActiveKhatma()
        let service = ICloudDatabaseSyncService()
        let day = chartDay("2026-11-25").addingTimeInterval(12 * 3600)

        _ = dbA.recordReading(khatmaId: kA.id, items: [(2, 1, 2), (2, 2, 2)], at: day, pagesCount: 1, seconds: 120) { $0 }
        _ = try service.syncReadingSnapshots(in: dir, database: dbA, deviceID: "dev-a")
        _ = try service.syncReadingSnapshots(in: dir, database: dbB, deviceID: "dev-b")
        XCTAssertEqual(dbB.readAyahsCount(khatmaId: kB.id), 2)

        let ok = dbB.applyDayEdits(
            khatmaId: kB.id,
            dateString: "2026-11-25",
            removedSurahAyahs: [(surah: 2, ayahs: [2], pageCount: 0)],
            removedEventIds: [],
            removeLegacy: false,
            additions: [],
            on: day
        )
        XCTAssertTrue(ok)
        _ = try service.syncReadingSnapshots(in: dir, database: dbB, deviceID: "dev-b")
        _ = try service.syncReadingSnapshots(in: dir, database: dbA, deviceID: "dev-a")
        XCTAssertEqual(dbA.readAyahsCount(khatmaId: kA.id), 1)
        XCTAssertEqual(dbA.allReadAyahsForSurah(khatmaId: kA.id, surah: 2), [1])
    }
}
