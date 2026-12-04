import AppFoundation
import Dispatch
import Foundation
import MushafCore

/// Initial record + metadata load result returned by `MemorizationRepository`.
public struct MemorizationInitialPayload: Sendable {
    public let records: [AyahKey: AyahMemorizationRecord]
    public let currentFromRaw: String?
    public let currentToRaw: String?
    public let quranCompletedAtRaw: String?

    public init(
        records: [AyahKey: AyahMemorizationRecord],
        currentFromRaw: String?,
        currentToRaw: String?,
        quranCompletedAtRaw: String?
    ) {
        self.records = records
        self.currentFromRaw = currentFromRaw
        self.currentToRaw = currentToRaw
        self.quranCompletedAtRaw = quranCompletedAtRaw
    }
}

/// Result of background analytics computation for `MemorizationStore`.
public struct MemorizationAnalyticsPayload: Sendable {
    public let snapshot: MemorizationSnapshot
    public let surahProgressByNumber: [Int: SurahProgress]
    public let pageProgressCache: [Int: MemorizationPageProgress]
    public let analytics: DashboardAnalyticsSnapshot

    public init(
        snapshot: MemorizationSnapshot,
        surahProgressByNumber: [Int: SurahProgress],
        pageProgressCache: [Int: MemorizationPageProgress],
        analytics: DashboardAnalyticsSnapshot
    ) {
        self.snapshot = snapshot
        self.surahProgressByNumber = surahProgressByNumber
        self.pageProgressCache = pageProgressCache
        self.analytics = analytics
    }
}

/// Serial background repository running SQLite reads/writes and heavy analytics on a dedicated `DispatchSerialQueue`
/// via `QueueSerialExecutor` so blocking database work never starves Swift's cooperative thread pool.
public actor MemorizationRepository {
    private let executor: QueueSerialExecutor
    private var database: MemorizationDatabase?
    private var isClosed = false

    public nonisolated var unownedExecutor: UnownedSerialExecutor {
        executor.asUnownedSerialExecutor()
    }

    public init(
        database: MemorizationDatabase,
        label: String = "com.qiraat.memorization.repository",
        qos: DispatchQoS = .userInitiated
    ) {
        self.executor = QueueSerialExecutor(label: label, qos: qos)
        self.database = database
    }

    public init(
        url: URL? = nil,
        migrations: [MemorizationMigration] = MemorizationMigrations.all,
        label: String = "com.qiraat.memorization.repository",
        qos: DispatchQoS = .userInitiated
    ) {
        self.executor = QueueSerialExecutor(label: label, qos: qos)
        self.database = MemorizationDatabase(url: url, migrations: migrations)
    }

    public func close() {
        isClosed = true
        database?.close()
        database = nil
    }

    private func requireDatabase() throws -> MemorizationDatabase {
        try Task.checkCancellation()
        guard !isClosed, let database else {
            throw MemorizationError.writeFailed("database closed")
        }
        return database
    }

    // MARK: - Basic Database Operations

    public func loadInitialPayload() throws -> MemorizationInitialPayload {
        let db = try requireDatabase()
        let records = db.loadRecords()
        try Task.checkCancellation()
        return MemorizationInitialPayload(
            records: records,
            currentFromRaw: db.meta("current_from"),
            currentToRaw: db.meta("current_to"),
            quranCompletedAtRaw: db.meta("quran_completed_at")
        )
    }

    public func loadRecords() throws -> [AyahKey: AyahMemorizationRecord] {
        let db = try requireDatabase()
        return db.loadRecords()
    }

    public func batches(limit: Int, offset: Int = 0) throws -> [BatchRecord] {
        let db = try requireDatabase()
        return db.batches(limit: limit, offset: offset)
    }

    public func dominantTransitions(forBatchIDs batchIDs: [UUID]) throws -> [UUID: StatusTransition] {
        let db = try requireDatabase()
        return db.dominantTransitions(forBatchIDs: batchIDs)
    }

    public func historyGroups(limit: Int, offset: Int = 0, calendar: Calendar) throws -> [HistoryDayGroup] {
        let db = try requireDatabase()
        let batches = db.batches(limit: limit, offset: offset)
        try Task.checkCancellation()
        let transitions = db.dominantTransitions(forBatchIDs: batches.map(\.id))
        try Task.checkCancellation()

        var groups: [HistoryDayGroup] = []
        var currentDay: Date?
        var currentItems: [HistoryBatchItem] = []

        for (index, batch) in batches.enumerated() {
            let day = calendar.startOfDay(for: batch.createdAt)
            let item = HistoryBatchItem(index: index, batch: batch, dominantTransition: transitions[batch.id])
            if let curr = currentDay, curr == day {
                currentItems.append(item)
            } else {
                if let curr = currentDay {
                    groups.append(HistoryDayGroup(day: curr, items: currentItems))
                }
                currentDay = day
                currentItems = [item]
            }
        }
        if let curr = currentDay {
            groups.append(HistoryDayGroup(day: curr, items: currentItems))
        }
        return groups
    }

    public func qualifyingDays(calendar: Calendar) throws -> Set<Date> {
        let db = try requireDatabase()
        return db.qualifyingDays(calendar: calendar)
    }

    public func goals() throws -> [GoalDefinition] {
        let db = try requireDatabase()
        return db.goals()
    }

    public func events(since: Date?) throws -> [ChangeEvent] {
        let db = try requireDatabase()
        return db.events(since: since)
    }

    public func events(batchID: UUID) throws -> [ChangeEvent] {
        let db = try requireDatabase()
        return db.events(batchID: batchID)
    }

    public func apply(_ plan: BatchPlan, now: Date) throws -> BatchRecord {
        let db = try requireDatabase()
        return try db.apply(plan, now: now)
    }

    public func undo(batchID: UUID, force: Bool, now: Date) throws -> BatchRecord {
        let db = try requireDatabase()
        return try db.undo(batchID: batchID, force: force, now: now)
    }

    public func saveGoal(_ goal: GoalDefinition) throws {
        let db = try requireDatabase()
        try db.saveGoal(goal)
    }

    public func deleteGoal(id: UUID) throws {
        let db = try requireDatabase()
        db.deleteGoal(id: id)
    }

    // MARK: - Offloaded Analytics

    public func computeDashboardAnalytics(
        revision: Int,
        records: [AyahKey: AyahMemorizationRecord],
        index: QuranIndex,
        policy: MemorizationPolicy,
        now: Date,
        calendar: Calendar,
        chartRange: ProgressRange
    ) throws -> MemorizationAnalyticsPayload {
        let db = try requireDatabase()
        try Task.checkCancellation()

        let snapshot = MemorizationStatisticsService.snapshot(records: records, index: index, policy: policy)
        let surahProgressByNumber = Dictionary(uniqueKeysWithValues: snapshot.surahs.map { ($0.surah, $0) })
        let pageProgressCache = Dictionary(uniqueKeysWithValues: snapshot.pages.map { ($0.page, $0) })
        try Task.checkCancellation()

        let qualifying = db.qualifyingDays(calendar: calendar)
        let streak = StreakCalculator.summary(qualifyingDays: qualifying, now: now, calendar: calendar)
        let suggestion = SuggestionEngine.suggest(records: records, index: index, now: now, calendar: calendar)
        let dueReview = DueReviewSnapshot.compute(records: records, now: now, limit: 3)
        let recentBatches = db.batches(limit: 3, offset: 0)
        try Task.checkCancellation()

        let weekStart = calendar.dateInterval(of: .weekOfYear, for: now)?.start ?? calendar.startOfDay(for: now)
        let monthStart = calendar.dateInterval(of: .month, for: now)?.start ?? calendar.startOfDay(for: now)
        let weekBefore = Date(epochMilliseconds: weekStart.epochMilliseconds - 1)
        let monthBefore = Date(epochMilliseconds: monthStart.epochMilliseconds - 1)

        let seriesFirst: Date? = chartRange == .all
            ? nil
            : HistoryAnalytics.sampleDates(range: chartRange, now: now, firstEventAt: nil, calendar: calendar).first

        let earliestEventNeeded: Date?
        if chartRange == .all {
            earliestEventNeeded = nil
        } else {
            let candidates = [weekBefore, monthBefore, seriesFirst].compactMap { $0 }
            earliestEventNeeded = candidates.min()
        }

        let allRelevantEvents = db.events(since: earliestEventNeeded)
        try Task.checkCancellation()

        let weekEvents = allRelevantEvents.filter { $0.at >= weekBefore }
        let monthEvents = allRelevantEvents.filter { $0.at >= monthBefore }
        let weekGains = HistoryAnalytics.gains(from: weekBefore, to: now, current: records, events: weekEvents, index: index, policy: policy)
        let monthGains = HistoryAnalytics.gains(from: monthBefore, to: now, current: records, events: monthEvents, index: index, policy: policy)
        try Task.checkCancellation()

        let storedGoals = db.goals()
        let goalSince = min(weekStart, calendar.startOfDay(for: now)).addingTimeInterval(-1)
        let goalEvents = allRelevantEvents.filter { $0.at >= goalSince }
        let goalEntries = storedGoals.map { goal in
            let progress = GoalEngine.progress(
                goal,
                snapshot: snapshot,
                records: records,
                events: goalEvents,
                index: index,
                now: now,
                calendar: calendar
            )
            return GoalEntry(goal: goal, progress: progress)
        }
        try Task.checkCancellation()

        let seriesEvents: [ChangeEvent]
        if let seriesFirst {
            seriesEvents = allRelevantEvents.filter { $0.at >= seriesFirst }
        } else {
            seriesEvents = allRelevantEvents
        }
        let seriesPoints = HistoryAnalytics.series(
            range: chartRange,
            now: now,
            current: records,
            events: seriesEvents,
            index: index,
            policy: policy,
            calendar: calendar
        )

        var learningSurahs = Set<Int>()
        var dueSurahs = Set<Int>()
        for record in records.values {
            if record.isCurrentlyLearning { learningSurahs.insert(record.surah) }
            if ReviewEngine.isDue(record, now: now) { dueSurahs.insert(record.surah) }
        }

        let analytics = DashboardAnalyticsSnapshot(
            revision: revision,
            streak: streak,
            suggestion: suggestion,
            dueReview: dueReview,
            recentBatches: recentBatches,
            weekGains: weekGains,
            monthGains: monthGains,
            goalEntries: goalEntries,
            seriesByRange: [chartRange: seriesPoints],
            learningSurahs: learningSurahs,
            dueSurahs: dueSurahs
        )

        return MemorizationAnalyticsPayload(
            snapshot: snapshot,
            surahProgressByNumber: surahProgressByNumber,
            pageProgressCache: pageProgressCache,
            analytics: analytics
        )
    }

    public func computeSeries(
        range: ProgressRange,
        records: [AyahKey: AyahMemorizationRecord],
        index: QuranIndex,
        policy: MemorizationPolicy,
        now: Date,
        calendar: Calendar
    ) throws -> [ProgressPoint] {
        let db = try requireDatabase()
        try Task.checkCancellation()
        let first: Date? = range == .all
            ? nil
            : HistoryAnalytics.sampleDates(range: range, now: now, firstEventAt: nil, calendar: calendar).first
        let events = db.events(since: first)
        try Task.checkCancellation()
        return HistoryAnalytics.series(
            range: range,
            now: now,
            current: records,
            events: events,
            index: index,
            policy: policy,
            calendar: calendar
        )
    }

    public func computeAyahGroups(
        filter: AyahFilter,
        records: [AyahKey: AyahMemorizationRecord],
        index: QuranIndex,
        now: Date
    ) throws -> [AyahSurahGroup] {
        try Task.checkCancellation()
        return AyahListQuery.grouped(filter: filter, records: records, index: index, now: now)
    }

    public func computeSurahDetail(
        surah: Int,
        cachedProgress: SurahProgress?,
        records: [AyahKey: AyahMemorizationRecord],
        index: QuranIndex,
        policy: MemorizationPolicy,
        now: Date
    ) throws -> SurahDetailSnapshot {
        try Task.checkCancellation()
        let ayat = index.ayat(ofSurah: surah)
        let progress: SurahProgress
        if let cachedProgress {
            progress = cachedProgress
        } else {
            var counts = Dictionary(uniqueKeysWithValues: MemorizationStatus.allCases.map { ($0, 0) })
            var weighted = 0.0
            for key in ayat {
                let status = records[key]?.status ?? .notMemorized
                counts[status, default: 0] += 1
                weighted += policy.weight(status)
            }
            let total = ayat.count
            let mastered = counts[.mastered, default: 0]
            let canRecite = mastered + counts[.memorizedWithErrors, default: 0]
            let state: SurahState = (total > 0 && mastered == total) ? .complete : (counts[.notMemorized, default: 0] == total ? .none : .partial)
            progress = SurahProgress(
                surah: surah,
                ayahCount: total,
                counts: counts,
                strictPercent: total > 0 ? Double(mastered) / Double(total) * 100 : 0,
                learningPercent: total > 0 ? weighted / Double(total) * 100 : 0,
                state: state,
                isCompleteIncludingErrors: total > 0 && canRecite == total
            )
        }

        let runs = MemorizationStatisticsService.runs(forSurah: surah, records: records, index: index)
        try Task.checkCancellation()

        let lastReviewAt = ayat.compactMap { records[$0]?.lastReviewedAt }.max()
        let memorized = ayat.filter { key in
            let s = records[key]?.status ?? .notMemorized
            return s == .mastered || s == .memorizedWithErrors
        }

        let weakestDisplayedStrength: ReviewStrength?
        if memorized.isEmpty {
            weakestDisplayedStrength = nil
        } else {
            weakestDisplayedStrength = memorized.compactMap { key -> ReviewStrength? in
                guard let record = records[key] else { return .notReviewed }
                return ReviewEngine.displayedStrength(of: record, now: now)
            }.max(by: { $0.rawValue < $1.rawValue }) ?? .notReviewed
        }

        let lastMemorizedAyah = memorized.map(\.ayah).max()

        return SurahDetailSnapshot(
            surah: surah,
            progress: progress,
            runs: runs,
            pagesRange: index.pages(ofSurah: surah),
            lastReviewAt: lastReviewAt,
            weakestDisplayedStrength: weakestDisplayedStrength,
            lastMemorizedAyah: lastMemorizedAyah
        )
    }
}
