import AppFoundation
import Foundation
import MushafCore

/// Off-MainActor repository for reading, khatma, activity, and bookmark persistence backed by a serial `DispatchSerialQueue`.
public actor ReadingRepository {
    public struct TrackerStatsSnapshot: Sendable {
        public let totalAyahsRead: Int
        public let khatmaPercent: Double
        public let currentStreak: Int
        public let longestStreak: Int
        public let totalReadingDays: Int
        public let completedKhatmasCount: Int

        public init(
            totalAyahsRead: Int,
            khatmaPercent: Double,
            currentStreak: Int,
            longestStreak: Int,
            totalReadingDays: Int,
            completedKhatmasCount: Int
        ) {
            self.totalAyahsRead = totalAyahsRead
            self.khatmaPercent = khatmaPercent
            self.currentStreak = currentStreak
            self.longestStreak = longestStreak
            self.totalReadingDays = totalReadingDays
            self.completedKhatmasCount = completedKhatmasCount
        }
    }

    private let executor: QueueSerialExecutor
    public nonisolated var unownedExecutor: UnownedSerialExecutor {
        executor.asUnownedSerialExecutor()
    }

    private let database: QuranReadingDatabase
    private var isClosed = false

    public init(
        database: QuranReadingDatabase = .shared,
        executor: QueueSerialExecutor = QueueSerialExecutor(label: "com.qiraat.reading.repository", qos: .userInitiated)
    ) {
        self.database = database
        self.executor = executor
    }

    /// Marks the repository as closed so subsequent async operations fail fast with `CancellationError`.
    public func close() {
        isClosed = true
    }

    private func ensureOpen() throws {
        try Task.checkCancellation()
        if isClosed {
            throw CancellationError()
        }
    }

    // MARK: - Reads

    public func activeKhatma() async throws -> KhatmaRecord {
        try ensureOpen()
        return database.getOrCreateActiveKhatma()
    }

    public func trackerStatsSnapshot(khatmaId: String, totalQuranAyahs: Int) async throws -> TrackerStatsSnapshot {
        try ensureOpen()
        let read = database.readAyahsCount(khatmaId: khatmaId)
        try ensureOpen()
        let pagesRead = database.readPagesCount(khatmaId: khatmaId)
        let percent = KhatmaProgress.percent(
            pagesRead: pagesRead,
            allAyahsRead: totalQuranAyahs > 0 && read >= totalQuranAyahs
        )
        try ensureOpen()
        let streaks = database.calculateStreaks(asOf: Date())
        let completed = database.completedKhatmasCount()
        return TrackerStatsSnapshot(
            totalAyahsRead: read,
            khatmaPercent: percent,
            currentStreak: streaks.currentStreak,
            longestStreak: streaks.longestStreak,
            totalReadingDays: streaks.totalReadingDays,
            completedKhatmasCount: completed
        )
    }

    public func statsOverview(
        surahAyahCounts: [Int: Int],
        totalQuranAyahs: Int? = nil
    ) async throws -> ReadingStatsOverview {
        try ensureOpen()
        let khatma = database.getOrCreateActiveKhatma()
        try ensureOpen()
        let totalAyahsInKhatma = database.readAyahsCount(khatmaId: khatma.id)
        let pagesRead = database.readPagesCount(khatmaId: khatma.id)
        try ensureOpen()
        let streaks = database.calculateStreaks(asOf: Date())
        let completedKhatmas = database.completedKhatmasCount()
        let completedSurahs = database.completedSurahsCount(khatmaId: khatma.id, surahAyahCounts: surahAyahCounts)
        try ensureOpen()
        let lifetimeAyahs = max(totalAyahsInKhatma, database.lifetimeReadAyahsCount())
        let lifetimeSeconds = database.lifetimeReadingSeconds()
        let totalQuran = totalQuranAyahs ?? surahAyahCounts.values.reduce(0, +)

        return ReadingStatsOverview(
            currentKhatma: khatma,
            currentStreak: streaks.currentStreak,
            longestStreak: streaks.longestStreak,
            totalReadingDays: streaks.totalReadingDays,
            completedKhatmasCount: completedKhatmas,
            totalAyahsReadInCurrentKhatma: totalAyahsInKhatma,
            totalQuranAyahs: totalQuran > 0 ? totalQuran : 6236,
            totalPagesReadInCurrentKhatma: pagesRead,
            completedSurahsCount: completedSurahs,
            lifetimeAyahsRead: lifetimeAyahs,
            lifetimeReadingSeconds: lifetimeSeconds
        )
    }

    public func allSurahProgress(surahs: [Surah]) async throws -> [SurahProgress] {
        try ensureOpen()
        let khatma = database.getOrCreateActiveKhatma()
        try ensureOpen()
        let counts = database.readAyahsCountsBySurah(khatmaId: khatma.id)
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

    public func currentWeekReadingDays(asOf date: Date = Date()) async throws -> [WeeklyDayStatus] {
        try ensureOpen()
        let calendar = Calendar.autoupdatingCurrent
        guard let sevenDaysAgo = calendar.date(byAdding: .day, value: -6, to: date) else { return [] }
        let readSet = database.readingDaysSet(startingFrom: sevenDaysAgo, endingAt: date)
        try ensureOpen()
        let secondsMap = database.readingSecondsMap(startingFrom: sevenDaysAgo, endingAt: date)

        var result: [WeeklyDayStatus] = []
        result.reserveCapacity(7)
        for offset in 0..<7 {
            guard let d = calendar.date(byAdding: .day, value: offset, to: sevenDaysAgo) else { continue }
            let dateStr = SharedDateFormatters.shared.dayKey(from: d)
            let dayName = SharedDateFormatters.shared.formattedDate(from: d, format: "EEEE", language: .arabic)
            let dayNum = SharedDateFormatters.shared.formattedDate(from: d, format: "d", language: .arabic)
            let isToday = calendar.isDate(d, inSameDayAs: date)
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

    public func allReadingDays() async throws -> [ReadingDayRecord] {
        try ensureOpen()
        return database.allReadingDays()
    }

    public func dayDetail(for dateString: String, khatmaId: String? = nil) async throws -> ReadingDayDetail {
        try ensureOpen()
        let resolvedKhatmaId = khatmaId ?? database.getOrCreateActiveKhatma().id
        try ensureOpen()
        return database.dayDetail(for: dateString, khatmaId: resolvedKhatmaId)
    }

    public func bookmarks(type: BookmarkType? = nil, query: String? = nil) async throws -> [QuranBookmark] {
        try ensureOpen()
        return database.allBookmarks(type: type, query: query)
    }

    public func buildBookmarkRowModels(
        bookmarks: [QuranBookmark],
        surahNames: [Int: String],
        pagesByNumber: [Int: MushafPage],
        language: AppLanguage = .arabic
    ) async throws -> [BookmarkRowModel] {
        try ensureOpen()
        return bookmarks.map { bookmark in
            let surahName = surahNames[bookmark.surah] ?? "سورة \(bookmark.surah)"
            let formattedDate = SharedDateFormatters.shared.mediumDateString(from: bookmark.createdAt, language: language)
            let preview: String?
            if let mushafPage = pagesByNumber[bookmark.page] {
                let words = mushafPage.lines
                    .lazy
                    .flatMap(\.words)
                    .filter { $0.ayahKey.surah == bookmark.surah && $0.ayahKey.ayah == bookmark.ayah && $0.charType == .word }
                    .prefix(8)
                    .map(\.textUthmani)
                preview = words.isEmpty ? nil : words.joined(separator: " ") + (words.count >= 8 ? "..." : "")
            } else {
                preview = nil
            }
            return BookmarkRowModel(
                bookmark: bookmark,
                surahName: surahName,
                formattedDate: formattedDate,
                ayahPreview: preview
            )
        }
    }

    // MARK: - Writes

    public func recordReading(
        khatmaId: String,
        items: [(surah: Int, ayah: Int, page: Int)],
        at date: Date = Date(),
        pagesCount: Int,
        seconds: Int,
        activityAyahs: @Sendable (Int) -> Int
    ) async throws -> Int? {
        try ensureOpen()
        return database.recordReading(
            khatmaId: khatmaId,
            items: items,
            at: date,
            pagesCount: pagesCount,
            seconds: seconds,
            activityAyahs: activityAyahs
        )
    }

    public func applyDayEdits(
        khatmaId: String,
        dateString: String,
        removedSurahAyahs: [(surah: Int, ayahs: [Int], pageCount: Int)],
        removedEventIds: [String],
        removeLegacy: Bool,
        additions: [PendingDayReadingAddition],
        on date: Date
    ) async throws -> Bool {
        try ensureOpen()
        return database.applyDayEdits(
            khatmaId: khatmaId,
            dateString: dateString,
            removedSurahAyahs: removedSurahAyahs,
            removedEventIds: removedEventIds,
            removeLegacy: removeLegacy,
            additions: additions,
            on: date
        )
    }

    public func removeBookmark(id: String) async throws {
        try ensureOpen()
        database.removeBookmark(id: id)
    }
}
