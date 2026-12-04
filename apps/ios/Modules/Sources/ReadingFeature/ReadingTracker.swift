import AppFoundation
import Foundation
import MushafCore
import Observation
import SwiftUI
import UIKit

@MainActor
@Observable
public final class ReadingTracker {
    public static let shared = ReadingTracker()

    public private(set) var activeKhatma: KhatmaRecord
    public private(set) var khatmaPercent: Double = 0.0
    public private(set) var totalAyahsRead: Int = 0
    public private(set) var currentStreak: Int = 0
    public private(set) var longestStreak: Int = 0
    public private(set) var totalReadingDays: Int = 0
    public private(set) var completedKhatmasCount: Int = 0
    public var showingKhatmaCelebration: Bool = false
    public var completedKhatmaRecord: KhatmaRecord? = nil
    public private(set) var bookmarksVersion: Int = 0

    @ObservationIgnored public let repository: ReadingRepository
    @ObservationIgnored public let sync: any ReadingSyncPort
    @ObservationIgnored private let db: QuranReadingDatabase

    @ObservationIgnored private var currentPage: Int?
    @ObservationIgnored private var pageStartTime: Date?
    @ObservationIgnored private var currentPageAyahs: [(surah: Int, ayah: Int, page: Int)] = []
    @ObservationIgnored private var creditedAyahsCount: Int = 0
    @ObservationIgnored private var inFlightTargetCount: Int = 0
    @ObservationIgnored private var isFullPageCompleted: Bool = false
    @ObservationIgnored private var pageSessionID: UInt64 = 0
    @ObservationIgnored private var fullCompletionTimer: Timer?
    @ObservationIgnored private var periodicTickTimer: Timer?
    @ObservationIgnored private var isAppActive: Bool = true
    @ObservationIgnored private var keepScreenAwake: Bool = true
    @ObservationIgnored private var cachedTotalQuranAyahs: Int = 6236

    public var currentPageSessionID: UInt64 { pageSessionID }

    public init(
        database: QuranReadingDatabase = .shared,
        sync: any ReadingSyncPort = NoReadingSync(),
        repository: ReadingRepository? = nil
    ) {
        self.db = database
        self.sync = sync
        self.repository = repository ?? ReadingRepository(database: database)
        self.activeKhatma = database.getOrCreateActiveKhatma()
        refreshStats()
        refreshBookmarksCache()
    }

    // MARK: - Screen Awake Lifecycle

    public func configureScreenAwake(enabled: Bool, scenePhase: ScenePhase) {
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

    public func pageDidChange(to page: Int, metadata: any QuranMetadataPort) {
        // 1. Flush any uncredited dwell progress on the previous page under its own session ID.
        flushCurrentPageDwell(metadata: metadata)

        // 2. Advance monotonic session ID so any suspended write from the old page cannot credit this new page.
        pageSessionID &+= 1
        self.currentPage = page
        self.pageStartTime = Date()
        self.creditedAyahsCount = 0
        self.inFlightTargetCount = 0
        self.isFullPageCompleted = false

        let items = uniqueAyahs(on: page, metadata: metadata)
        self.currentPageAyahs = items

        let totalQuranAyahs = metadata.surahs.map(\.ayahCount).reduce(0, +)
        if totalQuranAyahs > 0 {
            self.cachedTotalQuranAyahs = totalQuranAyahs
        }

        guard !items.isEmpty else { return }
        startDwellTimers(for: page, sessionID: pageSessionID, completeAfter: 30.0)
    }

    /// Whether a page is being timed right now (it is not while the app is inactive or the reader is covered).
    public var isTimingPage: Bool { pageStartTime != nil }

    /// Continues timing the current page when the app becomes active again. Not a page turn: the ayahs already
    /// credited stay credited and the clock picks up where the earned share left off, so nothing is counted twice.
    public func resumeCurrentPage(metadata: any QuranMetadataPort) {
        guard let page = currentPage, pageStartTime == nil, !isFullPageCompleted, !currentPageAyahs.isEmpty else { return }
        let totalQuranAyahs = metadata.surahs.map(\.ayahCount).reduce(0, +)
        if totalQuranAyahs > 0 {
            self.cachedTotalQuranAyahs = totalQuranAyahs
        }
        let earned = 30.0 * Double(creditedAyahsCount) / Double(currentPageAyahs.count)
        pageStartTime = Date().addingTimeInterval(-earned)
        inFlightTargetCount = creditedAyahsCount
        startDwellTimers(for: page, sessionID: pageSessionID, completeAfter: max(1.0, 30.0 - earned))
    }

    private func startDwellTimers(for page: Int, sessionID: UInt64, completeAfter: TimeInterval) {
        fullCompletionTimer?.invalidate()
        fullCompletionTimer = Timer.scheduledTimer(withTimeInterval: completeAfter, repeats: false) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self, self.currentPage == page, self.pageSessionID == sessionID else { return }
                self.completeFullPage(page: page, sessionID: sessionID)
            }
        }

        periodicTickTimer?.invalidate()
        periodicTickTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            Task { @MainActor [weak self] in
                guard let self,
                      self.currentPage == page,
                      self.pageSessionID == sessionID,
                      !self.isFullPageCompleted else { return }
                self.checkProportionalDwellTick(sessionID: sessionID)
            }
        }
    }

    private func checkProportionalDwellTick(sessionID: UInt64) {
        guard pageSessionID == sessionID,
              let startTime = pageStartTime,
              currentPage != nil,
              !isFullPageCompleted else { return }
        let elapsed = Date().timeIntervalSince(startTime)
        let total = currentPageAyahs.count
        guard total > 0 else { return }

        if elapsed >= 30.0 {
            completeFullPage(page: currentPage ?? 1, sessionID: sessionID)
            return
        }

        guard elapsed >= 1.0 else { return }

        let ratio = min(1.0, elapsed / 30.0)
        let targetCount = Int(Double(total) * ratio)
        let highWater = max(creditedAyahsCount, inFlightTargetCount)
        if targetCount > highWater {
            let ayahsToCredit = Array(currentPageAyahs.prefix(targetCount))
            inFlightTargetCount = targetCount
            let totalAyahs = cachedTotalQuranAyahs
            Task { @MainActor [weak self] in
                guard let self else { return }
                await self.recordDwellAyahs(
                    ayahsToCredit,
                    expectedSessionID: sessionID,
                    totalQuranAyahs: totalAyahs,
                    isFullPage: false,
                    seconds: 0
                )
            }
        }
    }

    /// Flushes earned reading progress for the current page when switching pages or backgrounding.
    /// Formula:
    /// - 30 seconds or more = page completed (100% of ayahs on page).
    /// - Less than 30 seconds = proportional completion:
    ///   e.g. 6 ayahs on page, 12 seconds elapsed -> Int(6 * 12/30) = 2 ayahs completed.
    public func flushCurrentPageDwell(metadata: any QuranMetadataPort) {
        fullCompletionTimer?.invalidate()
        fullCompletionTimer = nil
        periodicTickTimer?.invalidate()
        periodicTickTimer = nil

        let totalQuranAyahs = metadata.surahs.map(\.ayahCount).reduce(0, +)
        if totalQuranAyahs > 0 {
            self.cachedTotalQuranAyahs = totalQuranAyahs
        }

        guard currentPage != nil,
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

        let capturedSessionID = pageSessionID
        let capturedKhatmaID = activeKhatma.id
        let total = currentPageAyahs.count
        let dwellSeconds = min(300, max(1, Int(elapsed)))
        let capturedTotalAyahs = cachedTotalQuranAyahs

        if elapsed >= 30.0 {
            let ayahsToCredit = currentPageAyahs
            inFlightTargetCount = total
            Task { @MainActor [weak self] in
                guard let self else { return }
                await self.recordFlushAyahs(
                    ayahsToCredit,
                    khatmaId: capturedKhatmaID,
                    sessionID: capturedSessionID,
                    totalQuranAyahs: capturedTotalAyahs,
                    isFullPage: true,
                    seconds: max(30, dwellSeconds)
                )
            }
        } else {
            let ratio = min(1.0, elapsed / 30.0)
            let targetCount = Int(Double(total) * ratio)
            if targetCount > creditedAyahsCount {
                let ayahsToCredit = Array(currentPageAyahs.prefix(targetCount))
                inFlightTargetCount = max(inFlightTargetCount, targetCount)
                Task { @MainActor [weak self] in
                    guard let self else { return }
                    await self.recordFlushAyahs(
                        ayahsToCredit,
                        khatmaId: capturedKhatmaID,
                        sessionID: capturedSessionID,
                        totalQuranAyahs: capturedTotalAyahs,
                        isFullPage: false,
                        seconds: dwellSeconds
                    )
                }
            }
        }
    }

    private func completeFullPage(page: Int, sessionID: UInt64, elapsedSeconds: Int = 30) {
        guard pageSessionID == sessionID, !isFullPageCompleted, !currentPageAyahs.isEmpty else { return }
        let total = currentPageAyahs.count
        guard inFlightTargetCount < total || creditedAyahsCount < total else { return }
        let items = currentPageAyahs
        inFlightTargetCount = total
        let totalAyahs = cachedTotalQuranAyahs

        Task { @MainActor [weak self] in
            guard let self else { return }
            await self.recordDwellAyahs(
                items,
                expectedSessionID: sessionID,
                totalQuranAyahs: totalAyahs,
                isFullPage: true,
                seconds: max(30, elapsedSeconds)
            )
        }
    }

    /// Async dwell recording guarded by monotonic `pageSessionID`.
    /// Never credits a newly turned page if `expectedSessionID != pageSessionID`.
    @discardableResult
    public func recordDwellAyahs(
        _ items: [(surah: Int, ayah: Int, page: Int)],
        expectedSessionID: UInt64,
        totalQuranAyahs: Int,
        isFullPage: Bool,
        seconds: Int = 0
    ) async -> Bool {
        guard pageSessionID == expectedSessionID else { return false }
        guard !items.isEmpty else { return true }
        if totalQuranAyahs > 0 {
            cachedTotalQuranAyahs = totalQuranAyahs
        }

        let khatmaId = activeKhatma.id
        let newAyahsCount = try? await repository.recordReading(
            khatmaId: khatmaId,
            items: items,
            at: Date(),
            pagesCount: isFullPage ? 1 : 0,
            seconds: seconds,
            activityAyahs: { $0 }
        )

        guard let newAyahsCount else {
            if pageSessionID == expectedSessionID {
                inFlightTargetCount = creditedAyahsCount
            }
            return false
        }

        // Critical guard: if the page changed while the write was suspended, never credit the new page's dwell counters.
        guard pageSessionID == expectedSessionID else {
            if newAyahsCount > 0 {
                await refreshStatsAsync()
            }
            return false
        }

        creditedAyahsCount = max(creditedAyahsCount, items.count)
        if isFullPage {
            isFullPageCompleted = true
            fullCompletionTimer?.invalidate()
            fullCompletionTimer = nil
            periodicTickTimer?.invalidate()
            periodicTickTimer = nil
        }

        if newAyahsCount > 0 {
            await refreshStatsAsync()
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

    private func recordFlushAyahs(
        _ items: [(surah: Int, ayah: Int, page: Int)],
        khatmaId: String,
        sessionID: UInt64,
        totalQuranAyahs: Int,
        isFullPage: Bool,
        seconds: Int
    ) async {
        guard !items.isEmpty else { return }
        if totalQuranAyahs > 0 {
            cachedTotalQuranAyahs = totalQuranAyahs
        }

        guard let newAyahsCount = try? await repository.recordReading(
            khatmaId: khatmaId,
            items: items,
            at: Date(),
            pagesCount: isFullPage ? 1 : 0,
            seconds: seconds,
            activityAyahs: { $0 }
        ) else {
            if pageSessionID == sessionID {
                inFlightTargetCount = creditedAyahsCount
            }
            return
        }

        if pageSessionID == sessionID {
            creditedAyahsCount = max(creditedAyahsCount, items.count)
            if isFullPage {
                isFullPageCompleted = true
            }
        }

        if newAyahsCount > 0 {
            await refreshStatsAsync()
            if totalAyahsRead >= cachedTotalQuranAyahs {
                triggerKhatmaCompletion()
            } else {
                sync.pushReadingToICloud()
            }
        }
    }

    public func reloadFromDatabase() {
        self.activeKhatma = db.getOrCreateActiveKhatma()
        refreshStats()
        refreshBookmarksCache()
    }

    public func markSurahCompleted(_ surahNumber: Int, completed: Bool = true, metadata: any QuranMetadataPort) {
        let totalQuranAyahs = metadata.surahs.map(\.ayahCount).reduce(0, +)
        self.cachedTotalQuranAyahs = totalQuranAyahs > 0 ? totalQuranAyahs : 6236

        if completed {
            let maxAyahs = metadata.surahAyahCounts[surahNumber] ?? 0
            if maxAyahs > 0 {
                let currentRead = db.readAyahsCountForSurah(khatmaId: activeKhatma.id, surah: surahNumber)
                guard currentRead < maxAyahs else {
                    return
                }
                var items: [(surah: Int, ayah: Int, page: Int)] = []
                items.reserveCapacity(maxAyahs)
                for a in 1...maxAyahs {
                    let p = metadata.page(of: AyahKey(surah: surahNumber, ayah: a)) ?? 1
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

    public func triggerKhatmaCompletion() {
        if let completed = db.completeActiveKhatma(khatmaId: activeKhatma.id) {
            completedKhatmaRecord = completed
            showingKhatmaCelebration = true
            // Start next Khatma at 0%
            activeKhatma = db.getOrCreateActiveKhatma()
            refreshStats()
            sync.pushReadingToICloud()
        }
    }

    // MARK: - Manual Reading Session Recording (Unified Helpers)

    @discardableResult
    public func recordManualSession(
        fromSurah: Int,
        fromAyah: Int,
        toSurah: Int,
        toAyah: Int,
        sessionDate: Date,
        durationMinutes: Int,
        fromMemory: Bool,
        metadata: any QuranMetadataPort
    ) -> Int {
        let items = ayahsInRange(
            fromSurah: fromSurah,
            fromAyah: fromAyah,
            toSurah: toSurah,
            toAyah: toAyah,
            metadata: metadata
        )
        return commitManualSession(
            items: items,
            sessionDate: sessionDate,
            durationMinutes: durationMinutes,
            pageCount: Set(items.map(\.page)).count,
            fromMemory: fromMemory
        )
    }

    @discardableResult
    public func recordManualPageRangeSession(
        fromPage: Int,
        toPage: Int,
        sessionDate: Date,
        durationMinutes: Int,
        fromMemory: Bool,
        metadata: any QuranMetadataPort
    ) -> Int {
        let resolved = ayahsOnPages(fromPage: fromPage, toPage: toPage, metadata: metadata)
        return commitManualSession(
            items: resolved.items,
            sessionDate: sessionDate,
            durationMinutes: durationMinutes,
            pageCount: resolved.pageCount,
            fromMemory: fromMemory
        )
    }

    public func buildManualSessionAddition(
        fromSurah: Int,
        fromAyah: Int,
        toSurah: Int,
        toAyah: Int,
        durationMinutes: Int,
        label: String,
        metadata: any QuranMetadataPort
    ) -> PendingDayReadingAddition? {
        let items = ayahsInRange(
            fromSurah: fromSurah,
            fromAyah: fromAyah,
            toSurah: toSurah,
            toAyah: toAyah,
            metadata: metadata
        )
        guard !items.isEmpty else { return nil }
        return PendingDayReadingAddition(
            label: label,
            items: items,
            pageCount: Set(items.map(\.page)).count,
            durationMinutes: durationMinutes
        )
    }

    public func buildManualPageRangeAddition(
        fromPage: Int,
        toPage: Int,
        durationMinutes: Int,
        label: String,
        metadata: any QuranMetadataPort
    ) -> PendingDayReadingAddition? {
        let resolved = ayahsOnPages(fromPage: fromPage, toPage: toPage, metadata: metadata)
        guard !resolved.items.isEmpty else { return nil }
        return PendingDayReadingAddition(
            label: label,
            items: resolved.items,
            pageCount: resolved.pageCount,
            durationMinutes: durationMinutes
        )
    }

    private func uniqueAyahs(on page: Int, metadata: any QuranMetadataPort) -> [(surah: Int, ayah: Int, page: Int)] {
        guard let mushafPage = metadata.page(page) else { return [] }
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
        return items
    }

    private func ayahsInRange(
        fromSurah: Int,
        fromAyah: Int,
        toSurah: Int,
        toAyah: Int,
        metadata: any QuranMetadataPort
    ) -> [(surah: Int, ayah: Int, page: Int)] {
        var items: [(surah: Int, ayah: Int, page: Int)] = []
        let startS = min(fromSurah, toSurah)
        let endS = max(fromSurah, toSurah)

        for s in startS...endS {
            let maxAyahs = metadata.surahAyahCounts[s] ?? 0
            let startA = (s == startS) ? max(1, fromAyah) : 1
            let endA = (s == endS) ? min(maxAyahs, toAyah) : maxAyahs
            guard startA <= endA else { continue }
            for a in startA...endA {
                let p = metadata.page(of: AyahKey(surah: s, ayah: a)) ?? 1
                items.append((surah: s, ayah: a, page: p))
            }
        }
        return items
    }

    private func ayahsOnPages(
        fromPage: Int,
        toPage: Int,
        metadata: any QuranMetadataPort
    ) -> (items: [(surah: Int, ayah: Int, page: Int)], pageCount: Int) {
        let p1 = max(1, min(fromPage, toPage))
        let p2 = min(mushafPageCount, max(fromPage, toPage))
        var items: [(surah: Int, ayah: Int, page: Int)] = []
        for p in p1...p2 {
            items.append(contentsOf: uniqueAyahs(on: p, metadata: metadata))
        }
        return (items, p2 - p1 + 1)
    }

    /// Records a logged session: the ayahs as read on its date, the day's activity, then completion or a cloud push.
    /// Returns how many ayahs the session covered (0 when it covered none).
    private func commitManualSession(
        items: [(surah: Int, ayah: Int, page: Int)],
        sessionDate: Date,
        durationMinutes: Int,
        pageCount: Int,
        fromMemory: Bool
    ) -> Int {
        _ = fromMemory
        guard !items.isEmpty else { return 0 }

        let sessionSeconds = max(60, durationMinutes * 60)
        let itemCount = items.count
        // The read ayahs and the day's activity are one transaction; a failure stores neither and reports 0.
        guard db.recordReading(
            khatmaId: activeKhatma.id,
            items: items,
            at: sessionDate,
            pagesCount: pageCount,
            seconds: sessionSeconds,
            activityAyahs: { max(1, $0 > 0 ? $0 : itemCount) }
        ) != nil else { return 0 }
        refreshStats()

        if totalAyahsRead >= cachedTotalQuranAyahs {
            triggerKhatmaCompletion()
        } else {
            sync.pushReadingToICloud()
        }

        return items.count
    }

    public func dayDetail(for dateString: String) -> ReadingDayDetail {
        db.dayDetail(for: dateString, khatmaId: activeKhatma.id)
    }

    @discardableResult
    public func applyDayEdits(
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

    @discardableResult
    public func applyDayEditsAsync(
        dateString: String,
        removedSurahAyahs: [(surah: Int, ayahs: [Int], pageCount: Int)],
        removedEventIds: [String],
        removeLegacy: Bool,
        additions: [PendingDayReadingAddition],
        on date: Date,
        pushToICloud: Bool = true
    ) async -> Bool {
        let khatmaId = activeKhatma.id
        let ok = (try? await repository.applyDayEdits(
            khatmaId: khatmaId,
            dateString: dateString,
            removedSurahAyahs: removedSurahAyahs,
            removedEventIds: removedEventIds,
            removeLegacy: removeLegacy,
            additions: additions,
            on: date
        )) ?? false
        guard ok else { return false }
        await refreshStatsAsync()
        if !additions.isEmpty && totalAyahsRead >= cachedTotalQuranAyahs {
            triggerKhatmaCompletion()
        } else if pushToICloud {
            sync.pushReadingToICloud()
        }
        return true
    }

    public func currentWeekReadingDays() -> [WeeklyDayStatus] {
        let calendar = Calendar.autoupdatingCurrent
        let today = Date()
        guard let sevenDaysAgo = calendar.date(byAdding: .day, value: -6, to: today) else { return [] }
        let readSet = db.readingDaysSet(startingFrom: sevenDaysAgo, endingAt: today)
        let secondsMap = db.readingSecondsMap(startingFrom: sevenDaysAgo, endingAt: today)

        var result: [WeeklyDayStatus] = []
        result.reserveCapacity(7)
        for offset in 0..<7 {
            guard let d = calendar.date(byAdding: .day, value: offset, to: sevenDaysAgo) else { continue }
            let dateStr = SharedDateFormatters.shared.dayKey(from: d)
            let dayName = SharedDateFormatters.shared.formattedDate(from: d, format: "EEEE", language: .arabic)
            let dayNum = SharedDateFormatters.shared.formattedDate(from: d, format: "d", language: .arabic)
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

    public func nextUnreadAyah(for surahNumber: Int, metadata: any QuranMetadataPort) -> Int {
        let total = metadata.surahAyahCounts[surahNumber] ?? 0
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

    public func nextUnreadPage(for surah: Surah, metadata: any QuranMetadataPort) -> Int {
        let unreadAyah = nextUnreadAyah(for: surah.number, metadata: metadata)
        if unreadAyah > 1, let targetPage = metadata.page(of: AyahKey(surah: surah.number, ayah: unreadAyah)) {
            return targetPage
        }
        return surah.firstPage
    }

    // MARK: - Bookmarks

    public func refreshBookmarksCache() {
        bookmarksVersion += 1
    }

    public func isAyahBookmarked(surah: Int, ayah: Int) -> Bool {
        db.isAyahBookmarked(surah: surah, ayah: ayah)
    }

    public func isPageBookmarked(page: Int) -> Bool {
        db.isPageBookmarked(page: page)
    }

    public func bookmarkedAyahs(on page: Int) -> Set<AyahKey> {
        db.bookmarkedAyahs(on: page)
    }

    public func toggleAyahBookmark(surah: Int, ayah: Int, page: Int, note: String? = nil) {
        if isAyahBookmarked(surah: surah, ayah: ayah) {
            db.removeBookmark(type: .ayah, surah: surah, ayah: ayah, page: page)
        } else {
            db.addBookmark(type: .ayah, surah: surah, ayah: ayah, page: page, note: note)
        }
        refreshBookmarksCache()
        sync.scheduleDebouncedReadingPush()
    }

    public func togglePageBookmark(page: Int, surah: Int, ayah: Int, note: String? = nil) {
        if isPageBookmarked(page: page) {
            db.removeBookmark(type: .page, surah: surah, ayah: ayah, page: page)
        } else {
            db.addBookmark(type: .page, surah: surah, ayah: ayah, page: page, note: note)
        }
        refreshBookmarksCache()
        sync.scheduleDebouncedReadingPush()
    }

    public func removeBookmark(id: String) {
        db.removeBookmark(id: id)
        refreshBookmarksCache()
        sync.scheduleDebouncedReadingPush()
    }

    public func removeBookmarkAsync(id: String) async {
        try? await repository.removeBookmark(id: id)
        refreshBookmarksCache()
        sync.scheduleDebouncedReadingPush()
    }

    public func allBookmarks(type: BookmarkType? = nil, query: String? = nil) -> [QuranBookmark] {
        db.allBookmarks(type: type, query: query)
    }

    // MARK: - Statistics & Queries

    public func refreshStats() {
        let read = db.readAyahsCount(khatmaId: activeKhatma.id)
        if totalAyahsRead != read { totalAyahsRead = read }
        let percent = KhatmaProgress.percent(
            pagesRead: db.readPagesCount(khatmaId: activeKhatma.id),
            allAyahsRead: cachedTotalQuranAyahs > 0 && read >= cachedTotalQuranAyahs
        )
        if khatmaPercent != percent { khatmaPercent = percent }

        let streaks = db.calculateStreaks(asOf: Date())
        if currentStreak != streaks.currentStreak { currentStreak = streaks.currentStreak }
        if longestStreak != streaks.longestStreak { longestStreak = streaks.longestStreak }
        if totalReadingDays != streaks.totalReadingDays { totalReadingDays = streaks.totalReadingDays }
        let completed = db.completedKhatmasCount()
        if completedKhatmasCount != completed { completedKhatmasCount = completed }
    }

    public func refreshStatsAsync() async {
        let khatmaId = activeKhatma.id
        let totalQuran = cachedTotalQuranAyahs
        guard let snapshot = try? await repository.trackerStatsSnapshot(khatmaId: khatmaId, totalQuranAyahs: totalQuran) else {
            return
        }
        if totalAyahsRead != snapshot.totalAyahsRead { totalAyahsRead = snapshot.totalAyahsRead }
        if khatmaPercent != snapshot.khatmaPercent { khatmaPercent = snapshot.khatmaPercent }
        if currentStreak != snapshot.currentStreak { currentStreak = snapshot.currentStreak }
        if longestStreak != snapshot.longestStreak { longestStreak = snapshot.longestStreak }
        if totalReadingDays != snapshot.totalReadingDays { totalReadingDays = snapshot.totalReadingDays }
        if completedKhatmasCount != snapshot.completedKhatmasCount { completedKhatmasCount = snapshot.completedKhatmasCount }
    }

    public func allSurahProgress(metadata: any QuranMetadataPort) -> [SurahProgress] {
        let counts = db.readAyahsCountsBySurah(khatmaId: activeKhatma.id)
        return metadata.surahs.map { surah in
            let readCount = counts[surah.number] ?? 0
            return SurahProgress(
                surahNumber: surah.number,
                surahName: surah.name,
                readAyahsCount: readCount,
                totalAyahsCount: surah.ayahCount,
                firstPage: surah.firstPage
            )
        }
    }

    public func statsOverview(metadata: any QuranMetadataPort) -> ReadingStatsOverview {
        let totalQuranAyahs = metadata.surahs.map(\.ayahCount).reduce(0, +)
        let pagesRead = db.readPagesCount(khatmaId: activeKhatma.id)
        let completedSurahs = db.completedSurahsCount(khatmaId: activeKhatma.id, surahAyahCounts: metadata.surahAyahCounts)

        let lifetimeAyahs = max(totalAyahsRead, db.lifetimeReadAyahsCount())
        let lifetimeSeconds = db.lifetimeReadingSeconds()

        return ReadingStatsOverview(
            currentKhatma: activeKhatma,
            currentStreak: currentStreak,
            longestStreak: longestStreak,
            totalReadingDays: totalReadingDays,
            completedKhatmasCount: completedKhatmasCount,
            totalAyahsReadInCurrentKhatma: totalAyahsRead,
            totalQuranAyahs: totalQuranAyahs > 0 ? totalQuranAyahs : 6236,
            totalPagesReadInCurrentKhatma: pagesRead,
            completedSurahsCount: completedSurahs,
            lifetimeAyahsRead: lifetimeAyahs,
            lifetimeReadingSeconds: lifetimeSeconds
        )
    }
}
