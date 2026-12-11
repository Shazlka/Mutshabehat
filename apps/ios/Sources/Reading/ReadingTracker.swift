import Combine
import Foundation
import MushafCore
import SwiftUI
import UIKit

/// Where the tracker tells the cloud that reading progress changed. The tracker never names the iCloud service itself.
protocol ReadingSyncing: AnyObject {
    @MainActor func scheduleDebouncedReadingPush()
    @MainActor func pushReadingToICloud()
}

/// A tracker built without a sync (tests, previews) tells no one.
final class NoReadingSync: ReadingSyncing {
    func scheduleDebouncedReadingPush() {}
    func pushReadingToICloud() {}
}

@MainActor
final class ReadingTracker: ObservableObject {
    @Published private(set) var activeKhatma: KhatmaRecord
    @Published private(set) var khatmaPercent: Double = 0.0
    @Published private(set) var totalAyahsRead: Int = 0
    @Published private(set) var currentStreak: Int = 0
    @Published private(set) var longestStreak: Int = 0
    @Published private(set) var totalReadingDays: Int = 0
    @Published private(set) var completedKhatmasCount: Int = 0
    @Published var showingKhatmaCelebration: Bool = false
    @Published var completedKhatmaRecord: KhatmaRecord? = nil

    // Cache of bookmarked pages and ayahs for fast render checks
    @Published private(set) var bookmarkedPages: Set<Int> = []
    @Published private(set) var bookmarksVersion: Int = 0
    private var ayahBookmarksByPage: [Int: Set<AyahKey>] = [:]
    private var bookmarkedAyahKeys: Set<AyahKey> = []

    private let db: QuranReadingDatabase
    private let sync: any ReadingSyncing
    private var currentPage: Int?
    private var pageStartTime: Date?
    private var currentPageAyahs: [(surah: Int, ayah: Int, page: Int)] = []
    private var creditedAyahsCount: Int = 0
    private var isFullPageCompleted: Bool = false
    private var fullCompletionTimer: Timer?
    private var periodicTickTimer: Timer?
    private var isAppActive: Bool = true
    private var keepScreenAwake: Bool = true
    private var cachedTotalQuranAyahs: Int = 6236

    init(database: QuranReadingDatabase = .shared, sync: any ReadingSyncing = NoReadingSync()) {
        self.db = database
        self.sync = sync
        self.activeKhatma = database.getOrCreateActiveKhatma()
        refreshStats()
        refreshBookmarksCache()
    }

    // MARK: - Screen Awake Lifecycle

    func configureScreenAwake(enabled: Bool, scenePhase: ScenePhase) {
        self.keepScreenAwake = enabled
        self.isAppActive = (scenePhase == .active)
        applyScreenAwakeState()
    }

    private func applyScreenAwakeState() {
        let shouldKeepAwake = isAppActive && keepScreenAwake
        if UIApplication.shared.isIdleTimerDisabled != shouldKeepAwake {
            UIApplication.shared.isIdleTimerDisabled = shouldKeepAwake
        }
    }

    // MARK: - Page Dwell & Reading Tracking (30s Page Completion & Proportional Ayah Progress)

    func pageDidChange(to page: Int, library: MushafLibrary) {
        // 1. Flush any uncredited dwell progress on the previous page
        flushCurrentPageDwell(library: library)

        // 2. Set up new page tracking
        self.currentPage = page
        self.pageStartTime = Date()
        self.creditedAyahsCount = 0
        self.isFullPageCompleted = false

        guard let mushafPage = library.page(page) else {
            self.currentPageAyahs = []
            return
        }

        // Ordered unique ayahs on this page (top to bottom)
        var seen = Set<AyahKey>()
        var items: [(surah: Int, ayah: Int, page: Int)] = []
        for line in mushafPage.lines {
            for word in line.words {
                let key = word.ayahKey
                if !seen.contains(key) {
                    seen.insert(key)
                    items.append((surah: key.surah, ayah: key.ayah, page: page))
                }
            }
        }
        self.currentPageAyahs = items

        guard !items.isEmpty else { return }
        startDwellTimers(for: page, library: library, completeAfter: 30.0)
    }

    /// Whether a page is being timed right now (it is not while the app is inactive or the reader is covered).
    var isTimingPage: Bool { pageStartTime != nil }

    /// Continues timing the current page when the app becomes active again. Not a page turn: the ayahs already
    /// credited stay credited and the clock picks up where the earned share left off, so nothing is counted twice.
    func resumeCurrentPage(library: MushafLibrary) {
        guard let page = currentPage, pageStartTime == nil, !isFullPageCompleted, !currentPageAyahs.isEmpty else { return }
        let earned = 30.0 * Double(creditedAyahsCount) / Double(currentPageAyahs.count)
        pageStartTime = Date().addingTimeInterval(-earned)
        startDwellTimers(for: page, library: library, completeAfter: max(1.0, 30.0 - earned))
    }

    private func startDwellTimers(for page: Int, library: MushafLibrary, completeAfter: TimeInterval) {
        // Schedule timer to mark 100% page completion at exactly 30 seconds of dwell
        fullCompletionTimer?.invalidate()
        fullCompletionTimer = Timer.scheduledTimer(withTimeInterval: completeAfter, repeats: false) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self = self, self.currentPage == page else { return }
                self.completeFullPage(page: page, library: library)
            }
        }

        // Schedule periodic tick every 1.0s to credit ayahs proportionally as user reads
        periodicTickTimer?.invalidate()
        periodicTickTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self = self, self.currentPage == page, !self.isFullPageCompleted else { return }
                self.checkProportionalDwellTick(library: library)
            }
        }
    }

    private func checkProportionalDwellTick(library: MushafLibrary) {
        guard let startTime = pageStartTime, let page = currentPage, !isFullPageCompleted else { return }
        let elapsed = Date().timeIntervalSince(startTime)
        let total = currentPageAyahs.count
        guard total > 0 else { return }

        if elapsed >= 30.0 {
            completeFullPage(page: page, library: library)
            return
        }

        guard elapsed >= 1.0 else { return }

        let ratio = min(1.0, elapsed / 30.0)
        let targetCount = Int(Double(total) * ratio)
        if targetCount > creditedAyahsCount {
            let ayahsToCredit = Array(currentPageAyahs.prefix(targetCount))
            // The credit advances only when the ayahs were stored, so a failed write is tried again next tick.
            if recordEarnedAyahs(ayahsToCredit, page: page, library: library, isFullPage: false) {
                creditedAyahsCount = targetCount
            }
        }
    }

    /// Flushes earned reading progress for the current page when switching pages or backgrounding.
    /// Formula:
    /// - 30 seconds or more = page completed (100% of ayahs on page).
    /// - Less than 30 seconds = proportional completion:
    ///   e.g. 6 ayahs on page, 12 seconds elapsed -> Int(6 * 12/30) = 2 ayahs completed.
    func flushCurrentPageDwell(library: MushafLibrary) {
        fullCompletionTimer?.invalidate()
        fullCompletionTimer = nil
        periodicTickTimer?.invalidate()
        periodicTickTimer = nil

        guard let page = currentPage,
              let startTime = pageStartTime,
              !currentPageAyahs.isEmpty,
              !isFullPageCompleted else {
            self.pageStartTime = nil
            return
        }

        let elapsed = Date().timeIntervalSince(startTime)
        self.pageStartTime = nil

        // Prevent accidental swiping (< 1.0s)
        guard elapsed >= 1.0 else { return }

        let total = currentPageAyahs.count
        let dwellSeconds = min(300, max(1, Int(elapsed)))
        if elapsed >= 30.0 {
            completeFullPage(page: page, library: library, elapsedSeconds: dwellSeconds)
        } else {
            let ratio = min(1.0, elapsed / 30.0)
            let targetCount = Int(Double(total) * ratio)
            if targetCount > creditedAyahsCount {
                let ayahsToCredit = Array(currentPageAyahs.prefix(targetCount))
                if recordEarnedAyahs(ayahsToCredit, page: page, library: library, isFullPage: false, seconds: dwellSeconds) {
                    creditedAyahsCount = targetCount
                    sync.pushReadingToICloud()
                }
            }
        }
    }

    private func completeFullPage(page: Int, library: MushafLibrary, elapsedSeconds: Int = 30) {
        guard !isFullPageCompleted, !currentPageAyahs.isEmpty else { return }
        // A failed write leaves the page uncompleted (and the timers running), so the next tick tries again.
        guard recordEarnedAyahs(currentPageAyahs, page: page, library: library, isFullPage: true,
                                seconds: max(30, elapsedSeconds)) else { return }
        isFullPageCompleted = true
        creditedAyahsCount = currentPageAyahs.count
        fullCompletionTimer?.invalidate()
        fullCompletionTimer = nil
        periodicTickTimer?.invalidate()
        periodicTickTimer = nil
    }

    /// Stores the earned ayahs and the day's activity in one transaction. True when they are stored (also when
    /// every ayah was already read); false when the write failed and nothing was stored.
    @discardableResult
    private func recordEarnedAyahs(
        _ items: [(surah: Int, ayah: Int, page: Int)],
        page: Int,
        library: MushafLibrary,
        isFullPage: Bool,
        seconds: Int = 0
    ) -> Bool {
        guard !items.isEmpty else { return true }
        let totalQuranAyahs = library.surahs.map(\.ayahCount).reduce(0, +)
        self.cachedTotalQuranAyahs = totalQuranAyahs > 0 ? totalQuranAyahs : 6236

        guard let newAyahsCount = db.recordReading(khatmaId: activeKhatma.id, items: items, at: Date(),
                                                   pagesCount: isFullPage ? 1 : 0, seconds: seconds,
                                                   activityAyahs: { $0 }) else { return false }
        if newAyahsCount > 0 {
            refreshStats()

            // Check Khatma completion (100%)
            if totalAyahsRead >= cachedTotalQuranAyahs {
                triggerKhatmaCompletion()
            } else if isFullPage {
                sync.pushReadingToICloud()
            } else {
                sync.scheduleDebouncedReadingPush()
            }
        }
        return true
    }

    func reloadFromDatabase() {
        self.activeKhatma = db.getOrCreateActiveKhatma()
        refreshStats()
        refreshBookmarksCache()
    }

    func markSurahCompleted(_ surahNumber: Int, completed: Bool = true, library: MushafLibrary) {
        let totalQuranAyahs = library.surahs.map(\.ayahCount).reduce(0, +)
        self.cachedTotalQuranAyahs = totalQuranAyahs > 0 ? totalQuranAyahs : 6236

        if completed {
            let maxAyahs = library.surahAyahCounts[surahNumber] ?? 0
            if maxAyahs > 0 {
                let currentRead = db.readAyahsCountForSurah(khatmaId: activeKhatma.id, surah: surahNumber)
                guard currentRead < maxAyahs else {
                    // Already completed in this khatma; do not create duplicate records
                    return
                }
                var items: [(surah: Int, ayah: Int, page: Int)] = []
                for a in 1...maxAyahs {
                    let p = library.page(of: AyahKey(surah: surahNumber, ayah: a)) ?? 1
                    items.append((surah: surahNumber, ayah: a, page: p))
                }
                let inserted = db.recordReadAyahs(khatmaId: activeKhatma.id, items: items, at: Date())
                if inserted > 0 {
                    let distinctPages = Set(items.map(\.page)).count
                    let estimatedSeconds = max(60, inserted * 15)
                    db.recordDailyReadingActivity(
                        ayahsCount: inserted,
                        pagesCount: distinctPages,
                        seconds: estimatedSeconds,
                        on: Date()
                    )
                }
            }
        } else {
            let currentRead = db.readAyahsCountForSurah(khatmaId: activeKhatma.id, surah: surahNumber)
            guard currentRead > 0 else { return }
            db.removeReadAyahsForSurah(khatmaId: activeKhatma.id, surah: surahNumber)
        }

        refreshStats()

        if completed && totalAyahsRead >= cachedTotalQuranAyahs {
            triggerKhatmaCompletion()
        } else {
            sync.pushReadingToICloud()
        }
    }

    func triggerKhatmaCompletion() {
        if let completed = db.completeActiveKhatma(khatmaId: activeKhatma.id) {
            completedKhatmaRecord = completed
            showingKhatmaCelebration = true
            // Start next Khatma at 0%
            activeKhatma = db.getOrCreateActiveKhatma()
            refreshStats()
            sync.pushReadingToICloud()
        }
    }

    // MARK: - Manual Reading Session Recording

    @discardableResult
    func recordManualSession(
        fromSurah: Int,
        fromAyah: Int,
        toSurah: Int,
        toAyah: Int,
        sessionDate: Date,
        durationMinutes: Int,
        fromMemory: Bool,
        library: MushafLibrary
    ) async -> Int {
        var items: [(surah: Int, ayah: Int, page: Int)] = []

        let startS = min(fromSurah, toSurah)
        let endS = max(fromSurah, toSurah)

        for s in startS...endS {
            let maxAyahs = library.surahAyahCounts[s] ?? 0
            let startA = (s == startS) ? max(1, fromAyah) : 1
            let endA = (s == endS) ? min(maxAyahs, toAyah) : maxAyahs

            guard startA <= endA else { continue }
            for a in startA...endA {
                let p = library.page(of: AyahKey(surah: s, ayah: a)) ?? 1
                items.append((surah: s, ayah: a, page: p))
            }
        }

        return await commitManualSession(items: items, sessionDate: sessionDate, durationMinutes: durationMinutes,
                                   pageCount: Set(items.map(\.page)).count)
    }

    @discardableResult
    func recordManualPageRangeSession(
        fromPage: Int,
        toPage: Int,
        sessionDate: Date,
        durationMinutes: Int,
        fromMemory: Bool,
        library: MushafLibrary
    ) async -> Int {
        let p1 = max(1, min(fromPage, toPage))
        let p2 = min(604, max(fromPage, toPage))

        var items: [(surah: Int, ayah: Int, page: Int)] = []
        for p in p1...p2 {
            if let mushafPage = library.page(p) {
                var seen = Set<AyahKey>()
                for line in mushafPage.lines {
                    for word in line.words {
                        let key = word.ayahKey
                        if !seen.contains(key) {
                            seen.insert(key)
                            items.append((surah: key.surah, ayah: key.ayah, page: p))
                        }
                    }
                }
            }
        }

        return await commitManualSession(items: items, sessionDate: sessionDate, durationMinutes: durationMinutes,
                                   pageCount: p2 - p1 + 1)
    }

    /// Records a logged session: the ayahs as read on its date, the day's activity, then completion or a cloud push.
    /// Returns how many ayahs the session covered (0 when it covered none).
    private func commitManualSession(items: [(surah: Int, ayah: Int, page: Int)], sessionDate: Date,
                                     durationMinutes: Int, pageCount: Int) async -> Int {
        guard !items.isEmpty else { return 0 }

        let sessionSeconds = max(60, durationMinutes * 60)
        let itemCount = items.count
        let db = self.db
        let khatmaId = activeKhatma.id
        let totalQuranAyahs = cachedTotalQuranAyahs
        // The write and the statistics wait for the database lock, which a running sync can hold for seconds, so
        // they run off the main thread. The read ayahs and the day's activity are one transaction; a failure
        // stores neither and reports 0.
        let stats = await Task.detached(priority: .userInitiated) { () -> TrackerStats? in
            guard db.recordReading(khatmaId: khatmaId, items: items, at: sessionDate, pagesCount: pageCount,
                                   seconds: sessionSeconds,
                                   activityAyahs: { max(1, $0 > 0 ? $0 : itemCount) }) != nil else { return nil }
            return Self.readStats(db: db, khatmaId: khatmaId, totalQuranAyahs: totalQuranAyahs)
        }.value
        guard let stats else { return 0 }
        apply(stats)

        if totalAyahsRead >= cachedTotalQuranAyahs {
            triggerKhatmaCompletion()
        } else {
            sync.pushReadingToICloud()
        }

        return items.count
    }

    func dayDetail(for dateString: String) -> ReadingDayDetail {
        db.dayDetail(for: dateString, khatmaId: activeKhatma.id)
    }

    func buildManualSessionAddition(
        fromSurah: Int,
        fromAyah: Int,
        toSurah: Int,
        toAyah: Int,
        durationMinutes: Int,
        label: String,
        library: MushafLibrary
    ) -> PendingDayReadingAddition? {
        var items: [(surah: Int, ayah: Int, page: Int)] = []
        let startS = min(fromSurah, toSurah)
        let endS = max(fromSurah, toSurah)

        for s in startS...endS {
            let maxAyahs = library.surahAyahCounts[s] ?? 0
            let startA = (s == startS) ? max(1, fromAyah) : 1
            let endA = (s == endS) ? min(maxAyahs, toAyah) : maxAyahs
            guard startA <= endA else { continue }
            for a in startA...endA {
                let p = library.page(of: AyahKey(surah: s, ayah: a)) ?? 1
                items.append((surah: s, ayah: a, page: p))
            }
        }
        guard !items.isEmpty else { return nil }
        return PendingDayReadingAddition(
            label: label,
            items: items,
            pageCount: Set(items.map(\.page)).count,
            durationMinutes: durationMinutes
        )
    }

    func buildManualPageRangeAddition(
        fromPage: Int,
        toPage: Int,
        durationMinutes: Int,
        label: String,
        library: MushafLibrary
    ) -> PendingDayReadingAddition? {
        let p1 = max(1, min(fromPage, toPage))
        let p2 = min(604, max(fromPage, toPage))
        var items: [(surah: Int, ayah: Int, page: Int)] = []
        for p in p1...p2 {
            if let mushafPage = library.page(p) {
                var seen = Set<AyahKey>()
                for line in mushafPage.lines {
                    for word in line.words {
                        let key = word.ayahKey
                        if !seen.contains(key) {
                            seen.insert(key)
                            items.append((surah: key.surah, ayah: key.ayah, page: p))
                        }
                    }
                }
            }
        }
        guard !items.isEmpty else { return nil }
        return PendingDayReadingAddition(
            label: label,
            items: items,
            pageCount: p2 - p1 + 1,
            durationMinutes: durationMinutes
        )
    }

    @discardableResult
    func applyDayEdits(
        dateString: String,
        removedSurahAyahs: [(surah: Int, ayahs: [Int], pageCount: Int)],
        removedEventIds: [String],
        removeLegacy: Bool,
        additions: [PendingDayReadingAddition],
        on date: Date,
        pushToICloud: Bool = true
    ) -> Bool {
        let ok = db.applyDayEdits(
            khatmaId: activeKhatma.id,
            dateString: dateString,
            removedSurahAyahs: removedSurahAyahs,
            removedEventIds: removedEventIds,
            removeLegacy: removeLegacy,
            additions: additions,
            on: date
        )
        guard ok else { return false }
        refreshStats()
        if !additions.isEmpty && totalAyahsRead >= cachedTotalQuranAyahs {
            triggerKhatmaCompletion()
        } else if pushToICloud {
            sync.pushReadingToICloud()
        }
        return true
    }

    func currentWeekReadingDays() -> [WeeklyDayStatus] {
        Self.weekReadingDays(db: db)
    }

    nonisolated static func weekReadingDays(db: QuranReadingDatabase) -> [WeeklyDayStatus] {
        let calendar = Calendar.autoupdatingCurrent
        let today = Date()
        let dayFormatter = DateFormatter()
        dayFormatter.locale = Locale(identifier: "en_US_POSIX")
        dayFormatter.calendar = Calendar(identifier: .gregorian)
        dayFormatter.dateFormat = "yyyy-MM-dd"

        let dayNameFormatter = DateFormatter()
        dayNameFormatter.locale = Locale(identifier: "ar")
        dayNameFormatter.dateFormat = "EEEE"

        let dayNumberFormatter = DateFormatter()
        dayNumberFormatter.locale = Locale(identifier: "ar")
        dayNumberFormatter.dateFormat = "d"

        // Last 7 days ending with today
        guard let sevenDaysAgo = calendar.date(byAdding: .day, value: -6, to: today) else { return [] }
        let readSet = db.readingDaysSet(startingFrom: sevenDaysAgo, endingAt: today)
        let secondsMap = db.readingSecondsMap(startingFrom: sevenDaysAgo, endingAt: today)

        var result: [WeeklyDayStatus] = []
        for offset in 0..<7 {
            guard let d = calendar.date(byAdding: .day, value: offset, to: sevenDaysAgo) else { continue }
            let dateStr = dayFormatter.string(from: d)
            let dayName = dayNameFormatter.string(from: d)
            let dayNum = dayNumberFormatter.string(from: d)
            let isToday = calendar.isDate(d, inSameDayAs: today)
            let isRead = readSet.contains(dateStr)
            let sec = secondsMap[dateStr] ?? 0

            result.append(WeeklyDayStatus(
                dateString: dateStr,
                dayNameAr: dayName,
                dayNumber: dayNum,
                isRead: isRead,
                isToday: isToday,
                readingSeconds: sec
            ))
        }
        return result
    }

    // MARK: - Surah Resume & Unread Navigation

    func nextUnreadAyah(for surahNumber: Int, library: MushafLibrary) -> Int {
        let total = library.surahAyahCounts[surahNumber] ?? 0
        guard total > 0 else { return 1 }
        let readAyahs = db.allReadAyahsForSurah(khatmaId: activeKhatma.id, surah: surahNumber)
        guard !readAyahs.isEmpty else { return 1 }
        guard readAyahs.count < total else { return 1 }

        for a in 1...total {
            if !readAyahs.contains(a) {
                return a
            }
        }
        return 1
    }

    func nextUnreadPage(for surah: Surah, library: MushafLibrary) -> Int {
        let unreadAyah = nextUnreadAyah(for: surah.number, library: library)
        if unreadAyah > 1, let targetPage = library.page(of: AyahKey(surah: surah.number, ayah: unreadAyah)) {
            return targetPage
        }
        return surah.firstPage
    }

    // MARK: - Bookmarks

    func refreshBookmarksCache() {
        let bookmarks = db.allBookmarks()
        var pages = Set<Int>()
        var ayahsByPage: [Int: Set<AyahKey>] = [:]
        var ayahKeys = Set<AyahKey>()

        for bookmark in bookmarks {
            switch bookmark.type {
            case .page:
                pages.insert(bookmark.page)
            case .ayah:
                let key = AyahKey(surah: bookmark.surah, ayah: bookmark.ayah)
                ayahsByPage[bookmark.page, default: []].insert(key)
                ayahKeys.insert(key)
            }
        }

        ayahBookmarksByPage = ayahsByPage
        bookmarkedAyahKeys = ayahKeys
        bookmarkedPages = pages
        bookmarksVersion += 1
    }

    func isAyahBookmarked(surah: Int, ayah: Int) -> Bool {
        bookmarkedAyahKeys.contains(AyahKey(surah: surah, ayah: ayah))
    }

    func isPageBookmarked(page: Int) -> Bool {
        bookmarkedPages.contains(page)
    }

    func bookmarkedAyahs(on page: Int) -> Set<AyahKey> {
        ayahBookmarksByPage[page] ?? []
    }

    func toggleAyahBookmark(surah: Int, ayah: Int, page: Int, note: String? = nil) {
        if isAyahBookmarked(surah: surah, ayah: ayah) {
            db.removeBookmark(type: .ayah, surah: surah, ayah: ayah, page: page)
        } else {
            db.addBookmark(type: .ayah, surah: surah, ayah: ayah, page: page, note: note)
        }
        refreshBookmarksCache()
        sync.scheduleDebouncedReadingPush()
    }

    func togglePageBookmark(page: Int, surah: Int, ayah: Int, note: String? = nil) {
        if isPageBookmarked(page: page) {
            db.removeBookmark(type: .page, surah: surah, ayah: ayah, page: page)
        } else {
            db.addBookmark(type: .page, surah: surah, ayah: ayah, page: page, note: note)
        }
        refreshBookmarksCache()
        sync.scheduleDebouncedReadingPush()
    }

    func removeBookmark(id: String) {
        db.removeBookmark(id: id)
        refreshBookmarksCache()
        sync.scheduleDebouncedReadingPush()
    }

    func allBookmarks(type: BookmarkType? = nil, query: String? = nil) -> [QuranBookmark] {
        db.allBookmarks(type: type, query: query)
    }

    // MARK: - Statistics & Queries

    /// Re-reads the numbers the reader and the statistics show. A `@Published` property announces a change even when it
    /// is set to the value it already has, and the reader observes this object as a whole, so each value is written only
    /// when it differs: crediting an ayah then redraws the reader once, not once per property.
    func refreshStats() {
        apply(Self.readStats(db: db, khatmaId: activeKhatma.id, totalQuranAyahs: cachedTotalQuranAyahs))
    }

    /// The numbers the tracker publishes, read from the database. Each query waits for the database lock, so this
    /// runs off the main thread wherever a running sync could be holding it.
    struct TrackerStats: Sendable {
        let totalAyahsRead: Int
        let khatmaPercent: Double
        let streaks: (currentStreak: Int, longestStreak: Int, totalReadingDays: Int)
        let completedKhatmasCount: Int
    }

    nonisolated static func readStats(db: QuranReadingDatabase, khatmaId: String, totalQuranAyahs: Int) -> TrackerStats {
        let read = db.readAyahsCount(khatmaId: khatmaId)
        let percent = KhatmaProgress.percent(
            pagesRead: db.readPagesCount(khatmaId: khatmaId),
            allAyahsRead: totalQuranAyahs > 0 && read >= totalQuranAyahs
        )
        let streaks = db.calculateStreaks(asOf: Date())
        return TrackerStats(
            totalAyahsRead: read,
            khatmaPercent: percent,
            streaks: (streaks.currentStreak, streaks.longestStreak, streaks.totalReadingDays),
            completedKhatmasCount: db.completedKhatmasCount()
        )
    }

    private func apply(_ stats: TrackerStats) {
        if totalAyahsRead != stats.totalAyahsRead { totalAyahsRead = stats.totalAyahsRead }
        if khatmaPercent != stats.khatmaPercent { khatmaPercent = stats.khatmaPercent }
        if currentStreak != stats.streaks.currentStreak { currentStreak = stats.streaks.currentStreak }
        if longestStreak != stats.streaks.longestStreak { longestStreak = stats.streaks.longestStreak }
        if totalReadingDays != stats.streaks.totalReadingDays { totalReadingDays = stats.streaks.totalReadingDays }
        if completedKhatmasCount != stats.completedKhatmasCount { completedKhatmasCount = stats.completedKhatmasCount }
    }

    func allSurahProgress(library: MushafLibrary) -> [SurahProgress] {
        Self.surahProgress(db: db, khatmaId: activeKhatma.id, surahs: library.surahs)
    }

    func statsOverview(library: MushafLibrary) -> ReadingStatsOverview {
        Self.overview(db: db, inputs: statsInputs(), surahs: library.surahs, surahAyahCounts: library.surahAyahCounts)
    }

    /// Everything the Statistics screen reads from the database. It is gathered off the main thread: each query waits
    /// for the database lock, which a running sync or merge can hold for seconds, and waiting for it on the main
    /// thread froze the screen. The values the tracker already publishes are captured here, on the main actor.
    func loadStatisticsSnapshot(library: MushafLibrary) async -> StatisticsSnapshot {
        let db = self.db
        let inputs = statsInputs()
        let surahs = library.surahs
        let surahAyahCounts = library.surahAyahCounts
        return await Task.detached(priority: .userInitiated) {
            StatisticsSnapshot(
                overview: Self.overview(db: db, inputs: inputs, surahs: surahs, surahAyahCounts: surahAyahCounts),
                surahsProgress: Self.surahProgress(db: db, khatmaId: inputs.khatma.id, surahs: surahs),
                weeklyDays: Self.weekReadingDays(db: db),
                recentDays: db.allReadingDays()
            )
        }.value
    }

    struct StatisticsSnapshot: Sendable {
        let overview: ReadingStatsOverview
        let surahsProgress: [SurahProgress]
        let weeklyDays: [WeeklyDayStatus]
        let recentDays: [ReadingDayRecord]
    }

    struct StatsInputs: Sendable {
        let khatma: KhatmaRecord
        let currentStreak: Int
        let longestStreak: Int
        let totalReadingDays: Int
        let completedKhatmasCount: Int
        let totalAyahsRead: Int
    }

    private func statsInputs() -> StatsInputs {
        StatsInputs(
            khatma: activeKhatma,
            currentStreak: currentStreak,
            longestStreak: longestStreak,
            totalReadingDays: totalReadingDays,
            completedKhatmasCount: completedKhatmasCount,
            totalAyahsRead: totalAyahsRead
        )
    }

    nonisolated static func surahProgress(db: QuranReadingDatabase, khatmaId: String, surahs: [Surah]) -> [SurahProgress] {
        let counts = db.readAyahsCountsBySurah(khatmaId: khatmaId)
        return surahs.map { surah in
            SurahProgress(
                surahNumber: surah.number,
                surahName: surah.name,
                readAyahsCount: counts[surah.number] ?? 0,
                totalAyahsCount: surah.ayahCount,
                firstPage: surah.firstPage
            )
        }
    }

    nonisolated static func overview(db: QuranReadingDatabase, inputs: StatsInputs, surahs: [Surah],
                                     surahAyahCounts: [Int: Int]) -> ReadingStatsOverview {
        let totalQuranAyahs = surahs.map(\.ayahCount).reduce(0, +)
        let pagesRead = db.readPagesCount(khatmaId: inputs.khatma.id)
        let completedSurahs = db.completedSurahsCount(khatmaId: inputs.khatma.id, surahAyahCounts: surahAyahCounts)
        let lifetimeAyahs = max(inputs.totalAyahsRead, db.lifetimeReadAyahsCount())
        let lifetimeSeconds = db.lifetimeReadingSeconds()

        return ReadingStatsOverview(
            currentKhatma: inputs.khatma,
            currentStreak: inputs.currentStreak,
            longestStreak: inputs.longestStreak,
            totalReadingDays: inputs.totalReadingDays,
            completedKhatmasCount: inputs.completedKhatmasCount,
            totalAyahsReadInCurrentKhatma: inputs.totalAyahsRead,
            totalQuranAyahs: totalQuranAyahs > 0 ? totalQuranAyahs : 6236,
            totalPagesReadInCurrentKhatma: pagesRead,
            completedSurahsCount: completedSurahs,
            lifetimeAyahsRead: lifetimeAyahs,
            lifetimeReadingSeconds: lifetimeSeconds
        )
    }
}

extension QuranReadingDatabase {
    func bookmarkedPageNumbers() -> Set<Int> {
        var pages = Set<Int>()
        for b in allBookmarks(type: .page) {
            pages.insert(b.page)
        }
        return pages
    }
}
