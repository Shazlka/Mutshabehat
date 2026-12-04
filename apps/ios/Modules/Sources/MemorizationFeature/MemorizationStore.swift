import Foundation
import MushafCore
import Observation

/// The app-facing owner of memorization: keeps a fast synchronous cache of ayah records and page progress for the
/// reader, while offloading heavy analytics and history queries onto `MemorizationRepository` guarded by monotonic
/// `dataRevision`.
@MainActor
@Observable
public final class MemorizationStore {
    public struct ApplyResult: Equatable, Sendable {
        public let batch: BatchRecord
        /// Milestones this batch crossed that had not been reported before.
        public let milestones: [Milestone]

        public init(batch: BatchRecord, milestones: [Milestone]) {
            self.batch = batch
            self.milestones = milestones
        }
    }

    public let index: QuranIndex
    public let policy: MemorizationPolicy
    public let database: MemorizationDatabase
    public let repository: MemorizationRepository

    @ObservationIgnored private let clock: @MainActor () -> Date
    @ObservationIgnored private let calendar: Calendar
    @ObservationIgnored private let defaults: UserDefaults
    @ObservationIgnored private var records: [AyahKey: AyahMemorizationRecord]
    @ObservationIgnored private var hasLoadedRecords: Bool
    @ObservationIgnored private var snapshotCache: (revision: Int, value: MemorizationSnapshot)?
    @ObservationIgnored private var pageProgressCache: (revision: Int, pages: [Int: MemorizationPageProgress])
    @ObservationIgnored private var analyticsRevision: Int = -1
    @ObservationIgnored private var analyticsTask: Task<Void, Never>?
    @ObservationIgnored private var activeChartRange: ProgressRange = .days30
    @ObservationIgnored private var suppressChangeNotification = false

    /// Bumped after every successful write or reload, so observers re-read what they show.
    public private(set) var version = 0 {
        didSet {
            if !suppressChangeNotification { onDataChanged?() }
        }
    }

    /// Monotonically incremented on every mutation or reload so stale async completions are dropped.
    public private(set) var dataRevision = 0

    /// True once initial records and dashboard analytics have finished loading (zero-flash UITest readiness gate).
    public private(set) var isLoaded = false

    /// Precomputed surah progress keyed by surah number for the current `dataRevision`.
    public private(set) var surahProgressByNumber: [Int: SurahProgress] = [:]

    /// Precomputed progress for `currentPosition`.
    public private(set) var currentPositionProgress: (mastered: Int, total: Int)?

    @ObservationIgnored private var currentPositionCache: (from: AyahKey, to: AyahKey)?
    @ObservationIgnored private var quranCompletedAtCache: Date?
    @ObservationIgnored private var cachedStreak = StreakSummary(current: 0, longest: 0)
    @ObservationIgnored private var cachedSuggestion: Suggestion?
    @ObservationIgnored private var dashboardAnalytics = DashboardAnalyticsSnapshot.empty

    /// Called after every change of the data (used to schedule sync or backup).
    @ObservationIgnored public var onDataChanged: (() -> Void)?

    public static let bannerMarkKey = "memorization:show-banner-mark:v1"
    public static let ayahMarkerKey = "memorization:show-ayah-marker:v1"

    public var showsBannerMark: Bool {
        didSet { defaults.set(showsBannerMark, forKey: Self.bannerMarkKey) }
    }

    public var showsAyahMarker: Bool {
        didSet { defaults.set(showsAyahMarker, forKey: Self.ayahMarkerKey) }
    }

    public init(
        database: MemorizationDatabase,
        index: QuranIndex,
        policy: MemorizationPolicy = .standard,
        clock: @escaping @MainActor () -> Date = { Date() },
        calendar: Calendar = .autoupdatingCurrent,
        defaults: UserDefaults = .standard,
        deferInitialLoad: Bool = false
    ) {
        self.database = database
        self.repository = MemorizationRepository(database: database)
        self.index = index
        self.policy = policy
        self.clock = clock
        self.calendar = calendar
        self.defaults = defaults
        self.showsBannerMark = defaults.object(forKey: Self.bannerMarkKey) as? Bool ?? true
        self.showsAyahMarker = defaults.object(forKey: Self.ayahMarkerKey) as? Bool ?? false
        self.pageProgressCache = (0, [:])

        if deferInitialLoad {
            self.records = [:]
            self.hasLoadedRecords = false
            self.isLoaded = false
        } else {
            let loadedRecords = database.loadRecords()
            self.records = loadedRecords
            self.hasLoadedRecords = true
            self.currentPositionCache = Self.parseCurrentPosition(
                fromRaw: database.meta(Self.currentFromKey),
                toRaw: database.meta(Self.currentToKey)
            )
            self.quranCompletedAtCache = database.meta("quran_completed_at").flatMap(BackupCoding.date(from:))
            self.currentPositionProgress = Self.computeCurrentPositionProgress(
                range: self.currentPositionCache,
                records: loadedRecords,
                index: index
            )
            let now = clock()
            self.cachedStreak = StreakCalculator.summary(
                qualifyingDays: database.qualifyingDays(calendar: calendar),
                now: now,
                calendar: calendar
            )
            self.cachedSuggestion = SuggestionEngine.suggest(
                records: loadedRecords,
                index: index,
                now: now,
                calendar: calendar
            )
            self.dashboardAnalytics = DashboardAnalyticsSnapshot(
                revision: 0,
                streak: self.cachedStreak,
                suggestion: self.cachedSuggestion,
                dueReview: DueReviewSnapshot.compute(records: loadedRecords, now: now, limit: 3),
                recentBatches: database.batches(limit: 3, offset: 0),
                weekGains: PeriodGains(newAyat: 0, pageEquivalents: 0, surahsCompleted: 0),
                monthGains: PeriodGains(newAyat: 0, pageEquivalents: 0, surahsCompleted: 0),
                goalEntries: [],
                seriesByRange: [:],
                learningSurahs: Set(loadedRecords.values.filter(\.isCurrentlyLearning).map(\.surah)),
                dueSurahs: Set(loadedRecords.values.filter { ReviewEngine.isDue($0, now: now) }.map(\.surah))
            )
            self.isLoaded = false
        }
    }

    /// Why memorization cannot be saved (a failed schema migration), or nil when it can.
    public var storageProblem: String? { database.failedMigration }

    // MARK: - Async Lifecycle & Offloaded Analytics

    /// Loads initial records (if deferred) and computes full dashboard analytics on `MemorizationRepository`.
    /// Drops stale results if `dataRevision` changed while work was in flight.
    public func load(chartRange: ProgressRange = .days30) async {
        activeChartRange = chartRange
        if !hasLoadedRecords {
            do {
                let payload = try await repository.loadInitialPayload()
                guard !Task.isCancelled else { return }
                if !hasLoadedRecords {
                    records = payload.records
                    hasLoadedRecords = true
                    currentPositionCache = Self.parseCurrentPosition(
                        fromRaw: payload.currentFromRaw,
                        toRaw: payload.currentToRaw
                    )
                    quranCompletedAtCache = payload.quranCompletedAtRaw.flatMap(BackupCoding.date(from:))
                    currentPositionProgress = Self.computeCurrentPositionProgress(
                        range: currentPositionCache,
                        records: records,
                        index: index
                    )
                    dataRevision += 1
                    suppressChangeNotification = true
                    version += 1
                    suppressChangeNotification = false
                }
            } catch {
                return
            }
        }

        await refreshAnalytics(chartRange: chartRange, markLoaded: true)
    }

    /// Ensures initial records and analytics have been loaded once for the current `dataRevision`.
    public func loadIfNeeded(chartRange: ProgressRange = .days30) async {
        if !isLoaded || analyticsRevision != dataRevision {
            await load(chartRange: chartRange)
        }
    }

    /// Recomputes expensive dashboard analytics off the main thread, dropping completions whose `dataRevision` is stale.
    public func refreshAnalytics(chartRange: ProgressRange? = nil) async {
        await refreshAnalytics(chartRange: chartRange, markLoaded: true)
    }

    private func refreshAnalytics(chartRange: ProgressRange?, markLoaded: Bool) async {
        let range = chartRange ?? activeChartRange
        activeChartRange = range
        let capturedRevision = dataRevision
        let recordsSnapshot = records
        let now = clock()
        let currentIndex = index
        let currentPolicy = policy
        let currentCalendar = calendar

        do {
            let payload = try await repository.computeDashboardAnalytics(
                revision: capturedRevision,
                records: recordsSnapshot,
                index: currentIndex,
                policy: currentPolicy,
                now: now,
                calendar: currentCalendar,
                chartRange: range
            )
            guard !Task.isCancelled, capturedRevision == self.dataRevision else { return }
            applyAnalyticsPayload(payload, markLoaded: markLoaded)
        } catch {
            // Cancellation or closed repository: drop silently.
        }
    }

    private func applyAnalyticsPayload(_ payload: MemorizationAnalyticsPayload, markLoaded: Bool) {
        let revision = payload.analytics.revision
        snapshotCache = (revision, payload.snapshot)
        surahProgressByNumber = payload.surahProgressByNumber
        pageProgressCache = (revision, payload.pageProgressCache)
        cachedStreak = payload.analytics.streak
        cachedSuggestion = payload.analytics.suggestion

        var mergedSeries = dashboardAnalytics.revision == revision ? dashboardAnalytics.seriesByRange : [:]
        for (k, v) in payload.analytics.seriesByRange {
            mergedSeries[k] = v
        }
        dashboardAnalytics = DashboardAnalyticsSnapshot(
            revision: revision,
            streak: payload.analytics.streak,
            suggestion: payload.analytics.suggestion,
            dueReview: payload.analytics.dueReview,
            recentBatches: payload.analytics.recentBatches,
            weekGains: payload.analytics.weekGains,
            monthGains: payload.analytics.monthGains,
            goalEntries: payload.analytics.goalEntries,
            seriesByRange: mergedSeries,
            learningSurahs: payload.analytics.learningSurahs,
            dueSurahs: payload.analytics.dueSurahs
        )
        analyticsRevision = revision
        if markLoaded {
            isLoaded = true
        }
    }

    private func scheduleBackgroundAnalyticsRefresh() {
        analyticsTask?.cancel()
        let range = activeChartRange
        analyticsTask = Task { [weak self] in
            guard let self else { return }
            await self.refreshAnalytics(chartRange: range, markLoaded: self.isLoaded)
        }
    }

    /// Loads chart points for `range` off the main thread and caches them for `dataRevision`.
    public func loadSeriesIfNeeded(for range: ProgressRange) async {
        activeChartRange = range
        if dashboardAnalytics.revision == dataRevision, dashboardAnalytics.seriesByRange[range] != nil {
            return
        }
        let capturedRevision = dataRevision
        let recordsSnapshot = records
        let now = clock()
        do {
            let points = try await repository.computeSeries(
                range: range,
                records: recordsSnapshot,
                index: index,
                policy: policy,
                now: now,
                calendar: calendar
            )
            guard !Task.isCancelled, capturedRevision == self.dataRevision else { return }
            var seriesMap = dashboardAnalytics.revision == capturedRevision ? dashboardAnalytics.seriesByRange : [:]
            seriesMap[range] = points
            dashboardAnalytics = DashboardAnalyticsSnapshot(
                revision: capturedRevision,
                streak: dashboardAnalytics.streak,
                suggestion: dashboardAnalytics.suggestion,
                dueReview: dashboardAnalytics.dueReview,
                recentBatches: dashboardAnalytics.recentBatches,
                weekGains: dashboardAnalytics.weekGains,
                monthGains: dashboardAnalytics.monthGains,
                goalEntries: dashboardAnalytics.goalEntries,
                seriesByRange: seriesMap,
                learningSurahs: dashboardAnalytics.learningSurahs,
                dueSurahs: dashboardAnalytics.dueSurahs
            )
        } catch {
            // Cancelled or closed.
        }
    }

    /// Loads pre-grouped history batches with SQL-aggregated dominant transitions (zero JSON decoding).
    public func loadHistory(limit: Int = 200, offset: Int = 0) async -> [HistoryDayGroup] {
        do {
            return try await repository.historyGroups(limit: limit, offset: offset, calendar: calendar)
        } catch {
            return []
        }
    }

    /// Computes grouped ayat for `AyahStatusListView` off the main thread.
    public func loadAyahGroups(filter: AyahFilter) async -> (revision: Int, groups: [AyahSurahGroup]) {
        let capturedRevision = dataRevision
        let recordsSnapshot = records
        let now = clock()
        do {
            let groups = try await repository.computeAyahGroups(
                filter: filter,
                records: recordsSnapshot,
                index: index,
                now: now
            )
            return (capturedRevision, groups)
        } catch {
            return (capturedRevision, [])
        }
    }

    /// Computes detail runs and review metadata for `SurahDetailView` off the main thread.
    public func loadSurahDetail(surah: Int) async -> (revision: Int, detail: SurahDetailSnapshot)? {
        let capturedRevision = dataRevision
        let recordsSnapshot = records
        let cachedProgress = surahProgressByNumber[surah]
        let now = clock()
        do {
            let detail = try await repository.computeSurahDetail(
                surah: surah,
                cachedProgress: cachedProgress,
                records: recordsSnapshot,
                index: index,
                policy: policy,
                now: now
            )
            return (capturedRevision, detail)
        } catch {
            return nil
        }
    }

    /// Filters and sorts surahs off the main thread for `SurahListView`.
    public func filterSurahs(
        surahs: [Surah],
        searchText: String,
        sort: SurahSortOrder,
        filter: SurahFilter
    ) async -> (revision: Int, surahs: [Surah]) {
        let capturedRevision = dataRevision
        let progress = surahProgressByNumber.isEmpty
            ? Dictionary(uniqueKeysWithValues: snapshot.surahs.map { ($0.surah, $0) })
            : surahProgressByNumber
        let recordsSnapshot = records
        let now = clock()

        let result = await Task.detached(priority: .userInitiated) {
            SurahListQuery.apply(
                surahs: surahs,
                progress: progress,
                records: recordsSnapshot,
                searchText: searchText,
                sort: sort,
                filter: filter,
                now: now
            )
        }.value
        return (capturedRevision, result)
    }

    /// Counts reviewable ayat for `ReviewView` off the main thread.
    public func countReviewable(selection: MemorizationSelection, label: String) async -> (revision: Int, count: Int) {
        let capturedRevision = dataRevision
        let recordsSnapshot = records
        let currentIndex = index
        let currentPolicy = policy
        let now = clock()
        let count = await Task.detached(priority: .userInitiated) {
            MemorizationPlanner.planReview(
                selection: selection,
                label: label,
                result: .good,
                records: recordsSnapshot,
                index: currentIndex,
                now: now,
                policy: currentPolicy
            ).changes.count
        }.value
        return (capturedRevision, count)
    }

    public func close() async {
        analyticsTask?.cancel()
        analyticsTask = nil
        await repository.close()
    }

    // MARK: - Synchronous Cached State (Reader & View Fast-Path)

    public func record(of key: AyahKey) -> AyahMemorizationRecord? {
        _ = version
        return records[key]
    }

    public func status(of key: AyahKey) -> MemorizationStatus {
        _ = version
        return records[key]?.status ?? .notMemorized
    }

    /// Every statistic of the whole Quran, cached per `dataRevision`.
    public var snapshot: MemorizationSnapshot {
        let current = dataRevision
        if let cache = snapshotCache, cache.revision == current { return cache.value }
        let value = MemorizationStatisticsService.snapshot(records: records, index: index, policy: policy)
        snapshotCache = (current, value)
        surahProgressByNumber = Dictionary(uniqueKeysWithValues: value.surahs.map { ($0.surah, $0) })
        return value
    }

    public func pageProgress(_ page: Int) -> MemorizationPageProgress {
        _ = version
        if pageProgressCache.revision == dataRevision, let cached = pageProgressCache.pages[page] {
            return cached
        }
        let computed = MemorizationStatisticsService.pageProgress(page: page, records: records, index: index)
        if pageProgressCache.revision != dataRevision {
            pageProgressCache = (dataRevision, [page: computed])
        } else {
            pageProgressCache.pages[page] = computed
        }
        return computed
    }

    /// The statuses of the ayat on one page, for the optional marker in the Mushaf (nil statuses are left out).
    public func statuses(onPage page: Int) -> [AyahKey: MemorizationStatus] {
        _ = version
        var result: [AyahKey: MemorizationStatus] = [:]
        for key in index.ayat(onPage: page) {
            if let status = records[key]?.status, status != .notMemorized { result[key] = status }
        }
        return result
    }

    public var allRecords: [AyahKey: AyahMemorizationRecord] {
        _ = version
        return records
    }

    public var streak: StreakSummary {
        _ = version
        return cachedStreak
    }

    public var suggestion: Suggestion? {
        _ = version
        return cachedSuggestion
    }

    public var dueReview: DueReviewSnapshot {
        _ = version
        return dashboardAnalytics.dueReview
    }

    public var recentBatches: [BatchRecord] {
        _ = version
        return dashboardAnalytics.recentBatches
    }

    public var weekGains: PeriodGains {
        _ = version
        return dashboardAnalytics.weekGains
    }

    public var monthGains: PeriodGains {
        _ = version
        return dashboardAnalytics.monthGains
    }

    public var goalEntries: [GoalEntry] {
        _ = version
        return dashboardAnalytics.goalEntries
    }

    public var learningSurahs: Set<Int> {
        _ = version
        return dashboardAnalytics.learningSurahs
    }

    public var dueSurahs: Set<Int> {
        _ = version
        return dashboardAnalytics.dueSurahs
    }

    public func cachedSeries(for range: ProgressRange) -> [ProgressPoint] {
        _ = version
        return dashboardAnalytics.seriesByRange[range] ?? []
    }

    // MARK: - Planning

    public func plan(
        _ selection: MemorizationSelection,
        label: String,
        status: MemorizationStatus,
        learning: Bool? = nil
    ) -> BatchPlan {
        MemorizationPlanner.planUpdate(
            selection: selection,
            label: label,
            status: status,
            learning: learning,
            records: records,
            index: index,
            now: clock()
        )
    }

    public func reviewPlan(_ selection: MemorizationSelection, label: String, result: ReviewResult) -> BatchPlan {
        MemorizationPlanner.planReview(
            selection: selection,
            label: label,
            result: result,
            records: records,
            index: index,
            now: clock(),
            policy: policy
        )
    }

    public func needsConfirmation(selection: MemorizationSelection, plan: BatchPlan) -> Bool {
        MemorizationPlanner.needsConfirmation(selection: selection, plan: plan, index: index, policy: policy)
    }

    // MARK: - Writing (Deterministic UI State Updates)

    /// Applies a plan as one atomic batch and reports the milestones it crossed for the first time.
    @discardableResult
    public func apply(_ plan: BatchPlan) throws -> ApplyResult {
        let before = snapshot
        let now = clock().normalizedToMilliseconds
        let batch = try database.apply(plan, now: now)
        for change in plan.changes { records[change.key] = change.after }
        hasLoadedRecords = true

        dataRevision += 1
        let after = MemorizationStatisticsService.snapshot(records: records, index: index, policy: policy)
        snapshotCache = (dataRevision, after)
        surahProgressByNumber = Dictionary(uniqueKeysWithValues: after.surahs.map { ($0.surah, $0) })
        pageProgressCache = (dataRevision, Dictionary(uniqueKeysWithValues: after.pages.map { ($0.page, $0) }))
        updateFastSyncAnalytics(now: now, snapshot: after)

        version += 1
        let milestones = reportNew(MemorizationPlanner.milestones(before: before, after: after, policy: policy))
        recordCompletionIfNeeded(after: after, now: now)
        scheduleBackgroundAnalyticsRefresh()
        return ApplyResult(batch: batch, milestones: milestones)
    }

    @discardableResult
    public func update(
        _ selection: MemorizationSelection,
        label: String,
        status: MemorizationStatus,
        learning: Bool? = nil
    ) throws -> ApplyResult {
        try apply(plan(selection, label: label, status: status, learning: learning))
    }

    @discardableResult
    public func review(_ selection: MemorizationSelection, label: String, result: ReviewResult) throws -> ApplyResult {
        try apply(reviewPlan(selection, label: label, result: result))
    }

    /// Undoes a batch. When newer batches touched the same ayat this throws `.hasNewerChanges` unless `force`.
    public func undo(batchID: UUID, force: Bool = false) throws {
        let now = clock().normalizedToMilliseconds
        _ = try database.undo(batchID: batchID, force: force, now: now)
        records = database.loadRecords()
        hasLoadedRecords = true

        dataRevision += 1
        let after = MemorizationStatisticsService.snapshot(records: records, index: index, policy: policy)
        snapshotCache = (dataRevision, after)
        surahProgressByNumber = Dictionary(uniqueKeysWithValues: after.surahs.map { ($0.surah, $0) })
        pageProgressCache = (dataRevision, Dictionary(uniqueKeysWithValues: after.pages.map { ($0.page, $0) }))
        updateFastSyncAnalytics(now: now, snapshot: after)

        version += 1
        scheduleBackgroundAnalyticsRefresh()
    }

    /// After a restore or import changed the database underneath the store.
    public func reloadFromDatabase() {
        suppressChangeNotification = true
        defer { suppressChangeNotification = false }

        let now = clock()
        records = database.loadRecords()
        hasLoadedRecords = true
        currentPositionCache = Self.parseCurrentPosition(
            fromRaw: database.meta(Self.currentFromKey),
            toRaw: database.meta(Self.currentToKey)
        )
        quranCompletedAtCache = database.meta("quran_completed_at").flatMap(BackupCoding.date(from:))

        dataRevision += 1
        let after = MemorizationStatisticsService.snapshot(records: records, index: index, policy: policy)
        snapshotCache = (dataRevision, after)
        surahProgressByNumber = Dictionary(uniqueKeysWithValues: after.surahs.map { ($0.surah, $0) })
        pageProgressCache = (dataRevision, Dictionary(uniqueKeysWithValues: after.pages.map { ($0.page, $0) }))
        updateFastSyncAnalytics(now: now, snapshot: after)

        version += 1
        scheduleBackgroundAnalyticsRefresh()
    }

    private func updateFastSyncAnalytics(now: Date, snapshot: MemorizationSnapshot) {
        currentPositionProgress = Self.computeCurrentPositionProgress(
            range: currentPositionCache,
            records: records,
            index: index
        )
        let newStreak = StreakCalculator.summary(
            qualifyingDays: database.qualifyingDays(calendar: calendar),
            now: now,
            calendar: calendar
        )
        let newSuggestion = SuggestionEngine.suggest(records: records, index: index, now: now, calendar: calendar)
        let newDueReview = DueReviewSnapshot.compute(records: records, now: now, limit: 3)
        let newRecentBatches = database.batches(limit: 3, offset: 0)
        let newLearningSurahs = Set(records.values.filter(\.isCurrentlyLearning).map(\.surah))
        let newDueSurahs = Set(records.values.filter { ReviewEngine.isDue($0, now: now) }.map(\.surah))

        cachedStreak = newStreak
        cachedSuggestion = newSuggestion
        dashboardAnalytics = DashboardAnalyticsSnapshot(
            revision: dataRevision,
            streak: newStreak,
            suggestion: newSuggestion,
            dueReview: newDueReview,
            recentBatches: newRecentBatches,
            weekGains: dashboardAnalytics.weekGains,
            monthGains: dashboardAnalytics.monthGains,
            goalEntries: dashboardAnalytics.goalEntries,
            seriesByRange: dashboardAnalytics.seriesByRange,
            learningSurahs: newLearningSurahs,
            dueSurahs: newDueSurahs
        )
    }

    // MARK: - History (Direct Accessors for Tests & Non-View Callers)

    public func batches(limit: Int, offset: Int = 0) -> [BatchRecord] {
        _ = version
        return database.batches(limit: limit, offset: offset)
    }

    public func undoConflicts(batchID: UUID) -> [BatchRecord] { database.undoConflicts(batchID: batchID) }

    public func events(batchID: UUID) -> [ChangeEvent] { database.events(batchID: batchID) }

    public func events(since: Date?) -> [ChangeEvent] { database.events(since: since) }

    // MARK: - Goals and Progress Over Time

    public var goals: [GoalDefinition] {
        _ = version
        return database.goals()
    }

    public func addGoal(_ kind: GoalKind) throws {
        let now = clock().normalizedToMilliseconds
        let goal = GoalDefinition(id: UUID(), kind: kind, createdAt: now)
        try database.saveGoal(goal)
        dataRevision += 1
        let progress = goalProgress(goal)
        var entries = dashboardAnalytics.goalEntries
        entries.append(GoalEntry(goal: goal, progress: progress))
        dashboardAnalytics = DashboardAnalyticsSnapshot(
            revision: dataRevision,
            streak: dashboardAnalytics.streak,
            suggestion: dashboardAnalytics.suggestion,
            dueReview: dashboardAnalytics.dueReview,
            recentBatches: dashboardAnalytics.recentBatches,
            weekGains: dashboardAnalytics.weekGains,
            monthGains: dashboardAnalytics.monthGains,
            goalEntries: entries,
            seriesByRange: dashboardAnalytics.seriesByRange,
            learningSurahs: dashboardAnalytics.learningSurahs,
            dueSurahs: dashboardAnalytics.dueSurahs
        )
        version += 1
        scheduleBackgroundAnalyticsRefresh()
    }

    public func deleteGoal(_ id: UUID) {
        database.deleteGoal(id: id)
        dataRevision += 1
        let entries = dashboardAnalytics.goalEntries.filter { $0.id != id }
        dashboardAnalytics = DashboardAnalyticsSnapshot(
            revision: dataRevision,
            streak: dashboardAnalytics.streak,
            suggestion: dashboardAnalytics.suggestion,
            dueReview: dashboardAnalytics.dueReview,
            recentBatches: dashboardAnalytics.recentBatches,
            weekGains: dashboardAnalytics.weekGains,
            monthGains: dashboardAnalytics.monthGains,
            goalEntries: entries,
            seriesByRange: dashboardAnalytics.seriesByRange,
            learningSurahs: dashboardAnalytics.learningSurahs,
            dueSurahs: dashboardAnalytics.dueSurahs
        )
        version += 1
        scheduleBackgroundAnalyticsRefresh()
    }

    public func goalProgress(_ goal: GoalDefinition) -> GoalProgress {
        let now = clock()
        let weekStart = calendar.dateInterval(of: .weekOfYear, for: now)?.start ?? calendar.startOfDay(for: now)
        let since = min(weekStart, calendar.startOfDay(for: now)).addingTimeInterval(-1)
        return GoalEngine.progress(
            goal,
            snapshot: snapshot,
            records: records,
            events: database.events(since: since),
            index: index,
            now: now,
            calendar: calendar
        )
    }

    /// What was gained between `start` and now: new ayat, page-equivalents and surahs completed.
    public func gains(since start: Date) -> PeriodGains {
        let before = Date(epochMilliseconds: start.epochMilliseconds - 1)
        return HistoryAnalytics.gains(
            from: before,
            to: clock(),
            current: records,
            events: database.events(since: before),
            index: index,
            policy: policy
        )
    }

    public var weekStart: Date {
        let now = clock()
        return calendar.dateInterval(of: .weekOfYear, for: now)?.start ?? calendar.startOfDay(for: now)
    }

    public var monthStart: Date {
        let now = clock()
        return calendar.dateInterval(of: .month, for: now)?.start ?? calendar.startOfDay(for: now)
    }

    /// Strict and learning percentages over time for a chart.
    public func series(_ range: ProgressRange) -> [ProgressPoint] {
        let now = clock()
        let first: Date? = range == .all
            ? nil
            : HistoryAnalytics.sampleDates(range: range, now: now, firstEventAt: nil, calendar: calendar).first
        return HistoryAnalytics.series(
            range: range,
            now: now,
            current: records,
            events: database.events(since: first),
            index: index,
            policy: policy,
            calendar: calendar
        )
    }

    // MARK: - Current Position and Completion

    private static let currentFromKey = "current_from"
    private static let currentToKey = "current_to"

    /// The range being learned now, shown on the dashboard.
    public var currentPosition: (from: AyahKey, to: AyahKey)? {
        get {
            _ = version
            return currentPositionCache
        }
        set {
            database.setMeta(Self.currentFromKey, newValue?.from.description ?? "")
            database.setMeta(Self.currentToKey, newValue?.to.description ?? "")
            currentPositionCache = newValue
            currentPositionProgress = Self.computeCurrentPositionProgress(
                range: newValue,
                records: records,
                index: index
            )
            dataRevision += 1
            version += 1
        }
    }

    private static func parseCurrentPosition(fromRaw: String?, toRaw: String?) -> (from: AyahKey, to: AyahKey)? {
        guard let from = fromRaw.flatMap(AyahKey.init),
              let to = toRaw.flatMap(AyahKey.init) else { return nil }
        return (from, to)
    }

    private static func computeCurrentPositionProgress(
        range: (from: AyahKey, to: AyahKey)?,
        records: [AyahKey: AyahMemorizationRecord],
        index: QuranIndex
    ) -> (mastered: Int, total: Int)? {
        guard let range else { return nil }
        let keys = index.ayat(from: range.from, to: range.to)
        let mastered = keys.filter { records[$0]?.status == .mastered }.count
        return (mastered, keys.count)
    }

    /// The first time every ayah was mastered; kept for good, never reset (memorization is not a khatma).
    public var quranCompletedAt: Date? {
        _ = version
        return quranCompletedAtCache
    }

    private func recordCompletionIfNeeded(after: MemorizationSnapshot, now: Date) {
        guard after.totalAyahs > 0, after.counts[.mastered] == after.totalAyahs,
              quranCompletedAtCache == nil,
              database.meta("quran_completed_at").map(\.isEmpty) ?? true else { return }
        database.setMeta("quran_completed_at", BackupCoding.string(from: now))
        quranCompletedAtCache = now
    }

    // MARK: - Milestones

    private static let seenKey = "milestones_seen"

    private func token(_ milestone: Milestone) -> String {
        switch milestone {
        case let .surahCompleted(number): "surah:\(number)"
        case let .juzCompleted(number): "juz:\(number)"
        case let .percent(value): "percent:\(value)"
        case .quranCompleted: "quran"
        }
    }

    /// Keeps only the milestones that were never reported, and remembers them.
    private func reportNew(_ milestones: [Milestone]) -> [Milestone] {
        guard !milestones.isEmpty else { return [] }
        var seen = Set((database.meta(Self.seenKey) ?? "").split(separator: ",").map(String.init))
        var fresh: [Milestone] = []
        for milestone in milestones where seen.insert(token(milestone)).inserted { fresh.append(milestone) }
        if !fresh.isEmpty { database.setMeta(Self.seenKey, seen.sorted().joined(separator: ",")) }
        return fresh
    }
}
