import Foundation
import MushafCore

/// Navigation routes within `MemorizationView`.
public enum MemorizationRoute: Hashable, Sendable {
    case surahList
    case surahDetail(Int)
    case pageGrid
    case ayahList(AyahFilter)
    case history
    case backup
}

/// Filter criteria for `AyahStatusListView` and `AyahListQuery`.
public enum AyahFilter: Hashable, Sendable {
    case status(MemorizationStatus)
    case dueForReview
    case currentlyLearning
}

/// Pure query logic for filtering ayat by status, review due date, or learning state.
public enum AyahListQuery: Sendable {
    public static func keys(
        filter: AyahFilter,
        records: [AyahKey: AyahMemorizationRecord],
        index: QuranIndex,
        now: Date
    ) -> [AyahKey] {
        index.ayahKeys.filter { key in
            switch filter {
            case let .status(status):
                let currentStatus = records[key]?.status ?? .notMemorized
                return currentStatus == status
            case .dueForReview:
                guard let record = records[key] else { return false }
                return ReviewEngine.isDue(record, now: now)
            case .currentlyLearning:
                return records[key]?.isCurrentlyLearning == true
            }
        }
    }

    public static func grouped(
        filter: AyahFilter,
        records: [AyahKey: AyahMemorizationRecord],
        index: QuranIndex,
        now: Date
    ) -> [AyahSurahGroup] {
        let matching = keys(filter: filter, records: records, index: index, now: now)
        var groups: [AyahSurahGroup] = []
        for key in matching {
            let page = index.page(of: key) ?? 1
            if var lastSurah = groups.last, lastSurah.surah == key.surah {
                if var lastPage = lastSurah.pages.last, lastPage.page == page {
                    lastPage.keys.append(key)
                    lastSurah.pages[lastSurah.pages.count - 1] = lastPage
                } else {
                    lastSurah.pages.append(AyahPageGroup(page: page, keys: [key]))
                }
                groups[groups.count - 1] = lastSurah
            } else {
                groups.append(AyahSurahGroup(surah: key.surah, pages: [AyahPageGroup(page: page, keys: [key])]))
            }
        }
        return groups
    }
}

/// Pure summary helper for finding the dominant status transition of a batch.
public enum MemorizationHistorySummary: Sendable {
    public static func dominantTransition(events: [ChangeEvent]) -> (from: MemorizationStatus, to: MemorizationStatus)? {
        guard !events.isEmpty else { return nil }

        struct Pair: Hashable {
            let from: MemorizationStatus
            let to: MemorizationStatus
        }

        var counts: [Pair: Int] = [:]
        for event in events {
            let from = event.before?.status ?? .notMemorized
            let to = event.after.status
            counts[Pair(from: from, to: to), default: 0] += 1
        }

        var bestPair: Pair?
        var bestCount = -1

        for (pair, count) in counts {
            if count > bestCount {
                bestPair = pair
                bestCount = count
            } else if count == bestCount, let current = bestPair {
                if pair.from.rawValue < current.from.rawValue {
                    bestPair = pair
                } else if pair.from.rawValue == current.from.rawValue && pair.to.rawValue < current.to.rawValue {
                    bestPair = pair
                }
            }
        }

        guard let best = bestPair else { return nil }
        return (best.from, best.to)
    }
}

/// Immutable due-review snapshot displayed on `DashboardView`.
public struct DueReviewSnapshot: Equatable, Sendable {
    public let dueAyat: [AyahKey]
    public let dueCount: Int
    public let overdueSurahs: [DueReview.SurahDue]

    public static let empty = DueReviewSnapshot(dueAyat: [], dueCount: 0, overdueSurahs: [])

    public init(dueAyat: [AyahKey], dueCount: Int, overdueSurahs: [DueReview.SurahDue]) {
        self.dueAyat = dueAyat
        self.dueCount = dueCount
        self.overdueSurahs = overdueSurahs
    }

    public static func compute(records: [AyahKey: AyahMemorizationRecord], now: Date, limit: Int = 3) -> DueReviewSnapshot {
        let due = DueReview.dueAyat(records: records, now: now)
        let overdue = DueReview.mostOverdueSurahs(records: records, now: now, limit: limit)
        return DueReviewSnapshot(dueAyat: due, dueCount: due.count, overdueSurahs: overdue)
    }
}

/// A goal definition paired with its precomputed progress snapshot.
public struct GoalEntry: Identifiable, Equatable, Sendable {
    public let goal: GoalDefinition
    public let progress: GoalProgress
    public var id: UUID { goal.id }

    public init(goal: GoalDefinition, progress: GoalProgress) {
        self.goal = goal
        self.progress = progress
    }
}

/// Immutable analytics payload computed off the main thread for `DashboardView`, `ProgressSection`, and `GoalsSection`.
public struct DashboardAnalyticsSnapshot: Equatable, Sendable {
    public let revision: Int
    public let streak: StreakSummary
    public let suggestion: Suggestion?
    public let dueReview: DueReviewSnapshot
    public let recentBatches: [BatchRecord]
    public let weekGains: PeriodGains
    public let monthGains: PeriodGains
    public let goalEntries: [GoalEntry]
    public let seriesByRange: [ProgressRange: [ProgressPoint]]
    public let learningSurahs: Set<Int>
    public let dueSurahs: Set<Int>

    public static let empty = DashboardAnalyticsSnapshot(
        revision: 0,
        streak: StreakSummary(current: 0, longest: 0),
        suggestion: nil,
        dueReview: .empty,
        recentBatches: [],
        weekGains: PeriodGains(newAyat: 0, pageEquivalents: 0, surahsCompleted: 0),
        monthGains: PeriodGains(newAyat: 0, pageEquivalents: 0, surahsCompleted: 0),
        goalEntries: [],
        seriesByRange: [:],
        learningSurahs: [],
        dueSurahs: []
    )

    public init(
        revision: Int,
        streak: StreakSummary,
        suggestion: Suggestion?,
        dueReview: DueReviewSnapshot,
        recentBatches: [BatchRecord],
        weekGains: PeriodGains,
        monthGains: PeriodGains,
        goalEntries: [GoalEntry],
        seriesByRange: [ProgressRange: [ProgressPoint]],
        learningSurahs: Set<Int>,
        dueSurahs: Set<Int>
    ) {
        self.revision = revision
        self.streak = streak
        self.suggestion = suggestion
        self.dueReview = dueReview
        self.recentBatches = recentBatches
        self.weekGains = weekGains
        self.monthGains = monthGains
        self.goalEntries = goalEntries
        self.seriesByRange = seriesByRange
        self.learningSurahs = learningSurahs
        self.dueSurahs = dueSurahs
    }
}

/// A pre-aggregated batch row for `HistoryView`.
public struct HistoryBatchItem: Identifiable, Equatable, Sendable {
    public let index: Int
    public let batch: BatchRecord
    public let dominantTransition: StatusTransition?
    public var id: UUID { batch.id }

    public init(index: Int, batch: BatchRecord, dominantTransition: StatusTransition?) {
        self.index = index
        self.batch = batch
        self.dominantTransition = dominantTransition
    }
}

/// Day section in `HistoryView`.
public struct HistoryDayGroup: Identifiable, Equatable, Sendable {
    public let day: Date
    public let items: [HistoryBatchItem]
    public var id: Date { day }

    public init(day: Date, items: [HistoryBatchItem]) {
        self.day = day
        self.items = items
    }
}

/// Page sub-group in `AyahStatusListView`.
public struct AyahPageGroup: Identifiable, Equatable, Sendable {
    public let page: Int
    public var keys: [AyahKey]
    public var id: Int { page }

    public init(page: Int, keys: [AyahKey]) {
        self.page = page
        self.keys = keys
    }
}

/// Surah section in `AyahStatusListView`.
public struct AyahSurahGroup: Identifiable, Equatable, Sendable {
    public let surah: Int
    public var pages: [AyahPageGroup]
    public var id: Int { surah }

    public init(surah: Int, pages: [AyahPageGroup]) {
        self.surah = surah
        self.pages = pages
    }
}

/// Precomputed detail snapshot for `SurahDetailView`.
public struct SurahDetailSnapshot: Equatable, Sendable {
    public let surah: Int
    public let progress: SurahProgress
    public let runs: [AyahRun]
    public let pagesRange: ClosedRange<Int>?
    public let lastReviewAt: Date?
    public let weakestDisplayedStrength: ReviewStrength?
    public let lastMemorizedAyah: Int?

    public init(
        surah: Int,
        progress: SurahProgress,
        runs: [AyahRun],
        pagesRange: ClosedRange<Int>?,
        lastReviewAt: Date?,
        weakestDisplayedStrength: ReviewStrength?,
        lastMemorizedAyah: Int?
    ) {
        self.surah = surah
        self.progress = progress
        self.runs = runs
        self.pagesRange = pagesRange
        self.lastReviewAt = lastReviewAt
        self.weakestDisplayedStrength = weakestDisplayedStrength
        self.lastMemorizedAyah = lastMemorizedAyah
    }
}

/// Lightweight backup status summary injected by the host app without coupling to `BackupRestore`.
public struct MemorizationBackupStatus: Equatable, Sendable {
    public let needsAttention: Bool
    public let folderAvailable: Bool

    public init(needsAttention: Bool, folderAvailable: Bool) {
        self.needsAttention = needsAttention
        self.folderAvailable = folderAvailable
    }
}
