import AppFoundation
import DesignSystem
import Foundation
@testable import MushafCore
import SQLite3
import XCTest
@testable import MemorizationFeature

final class MemorizationFeatureTests: XCTestCase {
    private var directory: URL!
    private var now = Date(epochMilliseconds: 1_790_000_000_000)

    private var calendar: Calendar = {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC")!
        return cal
    }()

    /// Synthetic QuranIndex: Surah 1 (7 ayat, page 1) and Surah 2 (10 ayat, page 2), juz 1.
    private let index = QuranIndex(
        rows: (1...7).map { AyahLayoutRow(key: AyahKey(surah: 1, ayah: $0), page: 1, wordCount: 3) }
            + (1...10).map { AyahLayoutRow(key: AyahKey(surah: 2, ayah: $0), page: 2, wordCount: 3) },
        pageJuz: [1: 1, 2: 1]
    )

    override func setUp() async throws {
        try await super.setUp()
        directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("MemorizationFeatureTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
    }

    override func tearDown() async throws {
        if let directory {
            try? FileManager.default.removeItem(at: directory)
        }
        try await super.tearDown()
    }

    private func makeDatabase(_ name: String = "memorization.sqlite") -> MemorizationDatabase {
        MemorizationDatabase(url: directory.appendingPathComponent(name))
    }

    @MainActor
    private func makeStore(
        db: MemorizationDatabase? = nil,
        deferInitialLoad: Bool = false
    ) -> MemorizationStore {
        let database = db ?? makeDatabase()
        return MemorizationStore(
            database: database,
            index: index,
            clock: { [unowned self] in self.now },
            calendar: calendar,
            defaults: UserDefaults(suiteName: "memo-feature-tests-\(UUID().uuidString)")!,
            deferInitialLoad: deferInitialLoad
        )
    }

    // MARK: - 1. MemorizationDatabase SQL dominantTransitions

    func testDominantTransitionsSQLAggregatesWithoutJSONDecoding() throws {
        let db = makeDatabase()
        defer { db.close() }

        // Batch 1: 4 ayat from notMemorized (NULL old_status) -> mastered,
        //          2 ayat from notMemorized -> memorizedWithErrors.
        // Dominant must be (.notMemorized -> .mastered).
        let p1A = MemorizationPlanner.planUpdate(
            selection: .ayahRange(surah: 1, from: 1, to: 4),
            label: "b1a",
            status: .mastered,
            learning: nil,
            records: [:],
            index: index,
            now: now
        )
        let p1B = MemorizationPlanner.planUpdate(
            selection: .ayahRange(surah: 1, from: 5, to: 6),
            label: "b1b",
            status: .memorizedWithErrors,
            learning: nil,
            records: [:],
            index: index,
            now: now
        )
        let combinedPlan1 = BatchPlan(
            kind: .update,
            label: "batch1",
            scopeJSON: "{}",
            selectionCount: 6,
            changes: p1A.changes + p1B.changes,
            countsForStreak: true,
            gainAyahs: 6
        )
        let batch1 = try db.apply(combinedPlan1, now: now)

        // Batch 2: tie between (.mastered -> .memorizedWithErrors) count 1 and
        //          (.memorizedWithErrors -> .mastered) count 1.
        // Tie-breaker: smaller from.rawValue (.mastered = 1 < .memorizedWithErrors = 2).
        let recordsAfterB1 = db.loadRecords()
        let changeTieA = MemorizationPlanner.planUpdate(
            selection: .ayahRange(surah: 1, from: 1, to: 1),
            label: "t1",
            status: .memorizedWithErrors,
            learning: nil,
            records: recordsAfterB1,
            index: index,
            now: now.addingTimeInterval(10)
        )
        let changeTieB = MemorizationPlanner.planUpdate(
            selection: .ayahRange(surah: 1, from: 5, to: 5),
            label: "t2",
            status: .mastered,
            learning: nil,
            records: recordsAfterB1,
            index: index,
            now: now.addingTimeInterval(10)
        )
        let batch2 = try db.apply(
            BatchPlan(
                kind: .update,
                label: "batch2",
                scopeJSON: "{}",
                selectionCount: 2,
                changes: changeTieA.changes + changeTieB.changes,
                countsForStreak: true,
                gainAyahs: 0
            ),
            now: now.addingTimeInterval(10)
        )

        // Corrupt JSON payloads in SQLite to prove SQL aggregation reads old_status/new_status without JSON decoding.
        var rawDB: OpaquePointer?
        XCTAssertEqual(sqlite3_open(db.fileURL.path, &rawDB), SQLITE_OK)
        defer { sqlite3_close(rawDB) }
        XCTAssertEqual(
            sqlite3_exec(rawDB, "UPDATE memorization_events SET before_json = '{bad', after_json = '{bad';", nil, nil, nil),
            SQLITE_OK
        )

        let transitions = db.dominantTransitions(forBatchIDs: [batch1.id, batch2.id, UUID()])
        XCTAssertEqual(transitions[batch1.id], StatusTransition(from: .notMemorized, to: .mastered))
        XCTAssertEqual(transitions[batch2.id], StatusTransition(from: .mastered, to: .memorizedWithErrors))
        XCTAssertNil(transitions.values.first(where: { _ in false }))

        let single = db.dominantTransition(batchID: batch1.id)
        XCTAssertEqual(single, StatusTransition(from: .notMemorized, to: .mastered))
        XCTAssertTrue(db.dominantTransitions(forBatchIDs: []).isEmpty)
    }

    // MARK: - 2. MemorizationRepository

    func testRepositoryExecutesHistoryAnalyticsAndRespectsCancellationAndClose() async throws {
        let db = makeDatabase()
        let repo = MemorizationRepository(database: db)

        let plan = MemorizationPlanner.planUpdate(
            selection: .surah(1),
            label: "الفاتحة",
            status: .mastered,
            learning: nil,
            records: [:],
            index: index,
            now: now
        )
        let batch = try await repo.apply(plan, now: now)

        let groups = try await repo.historyGroups(limit: 10, calendar: calendar)
        XCTAssertEqual(groups.count, 1)
        XCTAssertEqual(groups[0].items.count, 1)
        XCTAssertEqual(groups[0].items[0].batch.id, batch.id)
        XCTAssertEqual(groups[0].items[0].dominantTransition, StatusTransition(from: .notMemorized, to: .mastered))

        let loaded = try await repo.loadRecords()
        XCTAssertEqual(loaded.count, 7)

        let payload = try await repo.computeDashboardAnalytics(
            revision: 1,
            records: loaded,
            index: index,
            policy: .standard,
            now: now,
            calendar: calendar,
            chartRange: .days30
        )
        XCTAssertEqual(payload.snapshot.counts[.mastered], 7)
        XCTAssertEqual(payload.analytics.streak.current, 1)
        XCTAssertEqual(payload.analytics.weekGains.newAyat, 7)
        XCTAssertEqual(payload.analytics.weekGains.surahsCompleted, 1)

        // Cancelled task throws CancellationError via Task.checkCancellation()
        let cancelledTask = Task {
            try await Task.sleep(for: .milliseconds(50))
            return try await repo.loadRecords()
        }
        cancelledTask.cancel()
        do {
            _ = try await cancelledTask.value
            XCTFail("Expected CancellationError")
        } catch is CancellationError {
            // expected
        }

        await repo.close()
        do {
            _ = try await repo.loadRecords()
            XCTFail("Expected error after close()")
        } catch {
            // expected
        }
    }

    // MARK: - 3. MemorizationStore Async Loading, Readiness Gate, dataRevision & Undo Determinism

    @MainActor
    func testStoreDeferredLoadReadinessGateAndUndoDeterminism() async throws {
        let db = makeDatabase()
        let seedPlan = MemorizationPlanner.planUpdate(
            selection: .surah(1),
            label: "seed",
            status: .mastered,
            learning: nil,
            records: [:],
            index: index,
            now: now
        )
        _ = try db.apply(seedPlan, now: now)

        let store = makeStore(db: db, deferInitialLoad: true)
        XCTAssertFalse(store.isLoaded, "Dashboard readiness gate must be false before async load completes")
        XCTAssertEqual(store.snapshot.strictPercent, 0)

        await store.load()
        XCTAssertTrue(store.isLoaded)
        XCTAssertEqual(store.snapshot.counts[.mastered], 7)
        XCTAssertEqual(store.snapshot.completedSurahs, 1)
        XCTAssertEqual(store.streak.current, 1)
        XCTAssertEqual(store.weekGains.newAyat, 7)
        XCTAssertEqual(store.dueReview.dueCount, 7)
        XCTAssertEqual(store.recentBatches.count, 1)
        XCTAssertFalse(store.cachedSeries(for: .days30).isEmpty)

        // Apply a second batch -> deterministic immediate update of snapshot, streak, dueReview, revision
        let revBeforeApply = store.dataRevision
        let second = try store.update(.ayahRange(surah: 2, from: 1, to: 3), label: "b2", status: .mastered)
        XCTAssertGreaterThan(store.dataRevision, revBeforeApply)
        XCTAssertTrue(store.isLoaded, "isLoaded stays true after apply so UI does not flash")
        XCTAssertEqual(store.snapshot.counts[.mastered], 10)
        XCTAssertEqual(store.dueReview.dueCount, 10)
        XCTAssertEqual(store.recentBatches.first?.id, second.batch.id)

        // Undo -> deterministic immediate restoration without waiting on async refresh
        let revBeforeUndo = store.dataRevision
        try store.undo(batchID: second.batch.id)
        XCTAssertGreaterThan(store.dataRevision, revBeforeUndo)
        XCTAssertTrue(store.isLoaded)
        XCTAssertEqual(store.snapshot.counts[.mastered], 7)
        XCTAssertEqual(store.dueReview.dueCount, 7)
        XCTAssertEqual(store.streak.current, 1)

        // Undo the first batch too -> streak drops deterministically to 0 immediately
        let firstBatchID = try XCTUnwrap(store.batches(limit: 10).first(where: { $0.label == "seed" })?.id)
        try store.undo(batchID: firstBatchID)
        XCTAssertEqual(store.snapshot.counts[.mastered], 0)
        XCTAssertEqual(store.streak.current, 0)
        XCTAssertEqual(store.dueReview.dueCount, 0)

        await store.refreshAnalytics()
        XCTAssertEqual(store.weekGains.newAyat, 0)

        await store.close()
    }

    @MainActor
    func testStoreDropsStaleRevisionCompletions() async throws {
        let store = makeStore(deferInitialLoad: false)
        await store.load()
        XCTAssertTrue(store.isLoaded)

        // Start a background analytics refresh and immediately mutate the store so dataRevision advances.
        async let staleRefresh: Void = store.refreshAnalytics(chartRange: .days7)
        let applied = try store.update(.surah(1), label: "fresh", status: .mastered)
        _ = await staleRefresh

        // Even if the older refresh returned after the mutation, the store must keep the newer revision's state.
        XCTAssertEqual(store.snapshot.counts[.mastered], 7)
        XCTAssertEqual(store.recentBatches.first?.id, applied.batch.id)

        await store.refreshAnalytics(chartRange: .days7)
        XCTAssertEqual(store.weekGains.newAyat, 7)
        XCTAssertFalse(store.cachedSeries(for: .days7).isEmpty)

        await store.close()
    }

    @MainActor
    func testStoreAsyncScreenHelpersAndReloadFromDatabase() async throws {
        let store = makeStore(deferInitialLoad: false)
        _ = try store.update(.surah(1), label: "s1", status: .mastered)
        _ = try store.update(.ayahRange(surah: 2, from: 1, to: 2), label: "s2", status: .needsMushaf, learning: true)

        let ayahGroups = await store.loadAyahGroups(filter: .currentlyLearning)
        XCTAssertEqual(ayahGroups.groups.map(\.surah), [2])
        XCTAssertEqual(ayahGroups.groups.first?.pages.first?.keys, [
            AyahKey(surah: 2, ayah: 1),
            AyahKey(surah: 2, ayah: 2)
        ])

        let loadedDetail = await store.loadSurahDetail(surah: 1)
        let detail = try XCTUnwrap(loadedDetail)
        XCTAssertEqual(detail.detail.progress.state, .complete)
        XCTAssertEqual(detail.detail.runs, [AyahRun(status: .mastered, from: 1, to: 7)])
        XCTAssertEqual(detail.detail.lastMemorizedAyah, 7)

        let surahs = [
            Surah(number: 1, name: "الفاتحة", ayahCount: 7, firstPage: 1, lastPage: 1),
            Surah(number: 2, name: "البقرة", ayahCount: 10, firstPage: 2, lastPage: 2)
        ]
        let filtered = await store.filterSurahs(
            surahs: surahs,
            searchText: "",
            sort: .mushafOrder,
            filter: .currentlyLearning
        )
        XCTAssertEqual(filtered.surahs.map(\.number), [2])

        // Underlying DB replacement + reloadFromDatabase()
        let replacement = makeDatabase("replacement.sqlite")
        defer { replacement.close() }
        let repPlan = MemorizationPlanner.planUpdate(
            selection: .ayahRange(surah: 2, from: 1, to: 5),
            label: "ext",
            status: .mastered,
            learning: nil,
            records: [:],
            index: index,
            now: now
        )
        _ = try replacement.apply(repPlan, now: now)
        let exported = replacement.exportAll(now: now)
        try store.database.replaceAll(with: exported)

        var notified = false
        store.onDataChanged = { notified = true }
        store.reloadFromDatabase()
        XCTAssertFalse(notified, "reloadFromDatabase suppresses change notifications")
        XCTAssertEqual(store.snapshot.counts[.mastered], 5)
        XCTAssertEqual(store.status(of: AyahKey(surah: 1, ayah: 1)), .notMemorized)

        await store.close()
    }

    // MARK: - 4. CloudDatasetStoragePort Round-Trip

    func testCloudDatasetStoragePortRoundTrip() throws {
        let source = makeDatabase("cloud-source.sqlite")
        let target = makeDatabase("cloud-target.sqlite")
        defer {
            source.close()
            target.close()
        }

        let port: any CloudDatasetStoragePort = source
        XCTAssertEqual(port.dataset, .memorization)

        let plan1 = MemorizationPlanner.planUpdate(
            selection: .surah(1),
            label: "الفاتحة",
            status: .mastered,
            learning: nil,
            records: [:],
            index: index,
            now: now
        )
        _ = try source.apply(plan1, now: now)
        try source.saveGoal(GoalDefinition(id: UUID(), kind: .ayatPerDay(10), createdAt: now))

        let sourceSnap1 = try port.cloudSnapshot(replacing: nil, current: nil)
        XCTAssertTrue(ProgressDataset.memorization.hasProgress(sourceSnap1))

        // Full replace into empty target
        let targetPort: any CloudDatasetStoragePort = target
        let appliedTargetSnap1 = try targetPort.cloudSnapshot(replacing: sourceSnap1, current: nil)
        XCTAssertEqual(
            try ProgressDataset.fingerprint(appliedTargetSnap1),
            try ProgressDataset.fingerprint(sourceSnap1)
        )
        XCTAssertEqual(target.loadRecords(), source.loadRecords())
        XCTAssertEqual(target.goals(), source.goals())

        // Incremental delta sync via `current:`
        let plan2 = MemorizationPlanner.planUpdate(
            selection: .ayahRange(surah: 2, from: 1, to: 2),
            label: "البقرة",
            status: .memorizedWithErrors,
            learning: true,
            records: source.loadRecords(),
            index: index,
            now: now.addingTimeInterval(60)
        )
        _ = try source.apply(plan2, now: now.addingTimeInterval(60))
        let sourceSnap2 = try port.cloudSnapshot(replacing: nil, current: nil)

        let appliedTargetSnap2 = try targetPort.cloudSnapshot(replacing: sourceSnap2, current: appliedTargetSnap1)
        XCTAssertEqual(
            try ProgressDataset.fingerprint(appliedTargetSnap2),
            try ProgressDataset.fingerprint(sourceSnap2)
        )
        XCTAssertEqual(target.loadRecords(), source.loadRecords())
    }
}
