import AppFoundation
import Foundation
import MushafCore

public enum BookmarkType: String, Codable, Sendable, CaseIterable {
    case ayah
    case page

    public var title: String {
        switch self {
        case .ayah: "آية"
        case .page: "صفحة"
        }
    }
}

public struct QuranBookmark: Identifiable, Hashable, Sendable {
    public let id: String
    public let type: BookmarkType
    public let surah: Int
    public let ayah: Int
    public let page: Int
    public let note: String?
    public let createdAt: Date

    public init(
        id: String = UUID().uuidString,
        type: BookmarkType,
        surah: Int,
        ayah: Int,
        page: Int,
        note: String? = nil,
        createdAt: Date = Date()
    ) {
        self.id = id
        self.type = type
        self.surah = surah
        self.ayah = ayah
        self.page = page
        self.note = note
        self.createdAt = createdAt
    }

    public var ayahKey: AyahKey {
        AyahKey(surah: surah, ayah: ayah)
    }
}

public struct BookmarkRowModel: Identifiable, Hashable, Sendable {
    public var id: String { bookmark.id }
    public let bookmark: QuranBookmark
    public let surahName: String
    public let formattedDate: String
    public let ayahPreview: String?

    public init(
        bookmark: QuranBookmark,
        surahName: String,
        formattedDate: String,
        ayahPreview: String?
    ) {
        self.bookmark = bookmark
        self.surahName = surahName
        self.formattedDate = formattedDate
        self.ayahPreview = ayahPreview
    }
}

public struct KhatmaRecord: Identifiable, Hashable, Sendable {
    public let id: String
    public let khatmaNumber: Int
    public let startedAt: Date
    public let completedAt: Date?
    public let status: String // "active", "completed"
    public let percentComplete: Double

    public init(
        id: String = UUID().uuidString,
        khatmaNumber: Int,
        startedAt: Date = Date(),
        completedAt: Date? = nil,
        status: String = "active",
        percentComplete: Double = 0.0
    ) {
        self.id = id
        self.khatmaNumber = khatmaNumber
        self.startedAt = startedAt
        self.completedAt = completedAt
        self.status = status
        self.percentComplete = percentComplete
    }

    public var isCompleted: Bool {
        status == "completed"
    }

    public var durationInDays: Int {
        let end = completedAt ?? Date()
        let diff = Calendar.autoupdatingCurrent.dateComponents([.day], from: startedAt, to: end).day ?? 0
        return max(1, diff + 1)
    }
}

public struct ReadingDayRecord: Identifiable, Hashable, Sendable {
    public var id: String { dateString }
    public let dateString: String // YYYY-MM-DD
    public let ayahsRead: Int
    public let pagesRead: Int
    public let secondsRead: Int
    public let lastReadAt: Date

    public init(dateString: String, ayahsRead: Int, pagesRead: Int, secondsRead: Int = 0, lastReadAt: Date) {
        self.dateString = dateString
        self.ayahsRead = ayahsRead
        self.pagesRead = pagesRead
        self.secondsRead = secondsRead
        self.lastReadAt = lastReadAt
    }
}

public struct SurahProgress: Identifiable, Hashable, Sendable {
    public var id: Int { surahNumber }
    public let surahNumber: Int
    public let surahName: String
    public let readAyahsCount: Int
    public let totalAyahsCount: Int
    public let firstPage: Int

    public init(
        surahNumber: Int,
        surahName: String,
        readAyahsCount: Int,
        totalAyahsCount: Int,
        firstPage: Int
    ) {
        self.surahNumber = surahNumber
        self.surahName = surahName
        self.readAyahsCount = readAyahsCount
        self.totalAyahsCount = totalAyahsCount
        self.firstPage = firstPage
    }

    public var percentage: Double {
        guard totalAyahsCount > 0 else { return 0 }
        return (Double(readAyahsCount) / Double(totalAyahsCount)) * 100.0
    }

    public var isCompleted: Bool {
        readAyahsCount >= totalAyahsCount && totalAyahsCount > 0
    }

    public var isStarted: Bool {
        readAyahsCount > 0 && !isCompleted
    }

    public var remainingAyahsCount: Int {
        max(0, totalAyahsCount - readAyahsCount)
    }
}

public enum SurahProgressFilter: String, CaseIterable, Identifiable, Sendable {
    case all = "all"
    case remaining = "remaining"
    case completed = "completed"
    case started = "started"

    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .all: "الكل"
        case .remaining: "المتبقي"
        case .completed: "المكتمل"
        case .started: "قيد القراءة"
        }
    }
}

public struct WeeklyDayStatus: Identifiable, Hashable, Sendable {
    public var id: String { dateString }
    public let dateString: String
    public let dayNameAr: String // السبت، الأحد، ...
    public let dayNumber: String // ١، ٢، ...
    public let isRead: Bool
    public let isToday: Bool
    public let readingSeconds: Int

    public init(dateString: String, dayNameAr: String, dayNumber: String, isRead: Bool, isToday: Bool, readingSeconds: Int = 0) {
        self.dateString = dateString
        self.dayNameAr = dayNameAr
        self.dayNumber = dayNumber
        self.isRead = isRead
        self.isToday = isToday
        self.readingSeconds = readingSeconds
    }

    public var formattedDuration: String {
        guard isRead, readingSeconds > 0 else { return "—" }
        return DurationFormatter.string(seconds: readingSeconds, isArabic: true)
    }
}

public struct ReadingStatsOverview: Sendable {
    public let currentKhatma: KhatmaRecord
    public let currentStreak: Int
    public let longestStreak: Int
    public let totalReadingDays: Int
    public let completedKhatmasCount: Int
    public let totalAyahsReadInCurrentKhatma: Int
    public let totalQuranAyahs: Int
    public let totalPagesReadInCurrentKhatma: Int
    public let completedSurahsCount: Int
    public let lifetimeAyahsRead: Int
    public let lifetimeReadingSeconds: Int

    public init(
        currentKhatma: KhatmaRecord,
        currentStreak: Int,
        longestStreak: Int,
        totalReadingDays: Int,
        completedKhatmasCount: Int,
        totalAyahsReadInCurrentKhatma: Int,
        totalQuranAyahs: Int,
        totalPagesReadInCurrentKhatma: Int,
        completedSurahsCount: Int,
        lifetimeAyahsRead: Int,
        lifetimeReadingSeconds: Int = 0
    ) {
        self.currentKhatma = currentKhatma
        self.currentStreak = currentStreak
        self.longestStreak = longestStreak
        self.totalReadingDays = totalReadingDays
        self.completedKhatmasCount = completedKhatmasCount
        self.totalAyahsReadInCurrentKhatma = totalAyahsReadInCurrentKhatma
        self.totalQuranAyahs = totalQuranAyahs
        self.totalPagesReadInCurrentKhatma = totalPagesReadInCurrentKhatma
        self.completedSurahsCount = completedSurahsCount
        self.lifetimeAyahsRead = lifetimeAyahsRead
        self.lifetimeReadingSeconds = lifetimeReadingSeconds
    }

    public var lifetimeHours: Int {
        lifetimeReadingSeconds / 3600
    }

    public var lifetimeMinutes: Int {
        (lifetimeReadingSeconds % 3600) / 60
    }

    public var formattedLifetimeDuration: String {
        let formatIndic = ArabicDigits.string
        let h = lifetimeHours
        let m = lifetimeMinutes
        if h > 0 {
            if m > 0 {
                return "\(formatIndic(h)) س و \(formatIndic(m)) د"
            } else {
                return "\(formatIndic(h)) ساعة"
            }
        } else {
            return "\(formatIndic(max(1, m))) دقيقة"
        }
    }

    /// How far the khatma is, by pages (0…100); see `KhatmaProgress`.
    public var progressPercentage: Double {
        KhatmaProgress.percent(
            pagesRead: totalPagesReadInCurrentKhatma,
            allAyahsRead: totalQuranAyahs > 0 && totalAyahsReadInCurrentKhatma >= totalQuranAyahs
        )
    }

    public var remainingPages: Int {
        max(0, KhatmaProgress.totalPages - totalPagesReadInCurrentKhatma)
    }
}

/// The khatma counted in pages of the Mushaf, not in ayahs: a page is read once any of its ayahs is, and the
/// Mushaf has 604. The khatma itself still completes only when every ayah has been read, so the figure stays
/// below 100 until then.
public enum KhatmaProgress: Sendable {
    public static let totalPages = 604

    /// 0…100. `allAyahsRead` lets it reach 100; before that a page count that already touches every page shows 99.
    public static func percent(pagesRead: Int, allAyahsRead: Bool) -> Double {
        if allAyahsRead { return 100 }
        let pages = Double(min(max(pagesRead, 0), totalPages))
        return min(pages / Double(totalPages) * 100, 99)
    }
}

public struct CompletedSurahDayItem: Identifiable, Hashable, Sendable {
    public var id: Int { surahNumber }
    public let surahNumber: Int
    public let ayahs: [Int]
    public let pages: [Int]

    public init(surahNumber: Int, ayahs: [Int], pages: [Int]) {
        self.surahNumber = surahNumber
        self.ayahs = Array(Set(ayahs)).sorted()
        self.pages = Array(Set(pages)).sorted()
    }

    public var minPage: Int { pages.first ?? 1 }
    public var maxPage: Int { pages.last ?? minPage }

    public func formattedAyahRanges(isArabic: Bool) -> String {
        guard !ayahs.isEmpty else { return "" }
        var ranges: [(Int, Int)] = []
        var start = ayahs[0]
        var end = ayahs[0]
        for value in ayahs.dropFirst() {
            if value == end + 1 {
                end = value
            } else {
                ranges.append((start, end))
                start = value
                end = value
            }
        }
        ranges.append((start, end))
        let formatNumber: (Int) -> String = { isArabic ? ArabicDigits.string($0) : "\($0)" }
        let separator = isArabic ? "، " : ", "
        return ranges.map { pair in
            pair.0 == pair.1 ? formatNumber(pair.0) : "\(formatNumber(pair.0))–\(formatNumber(pair.1))"
        }.joined(separator: separator)
    }
}

public struct ReadingActivityEventRecord: Identifiable, Hashable, Sendable {
    public let id: String
    public let dateString: String
    public let ayahsRead: Int
    public let pagesRead: Int
    public let secondsRead: Int
    public let recordedAt: Date

    public init(id: String, dateString: String, ayahsRead: Int, pagesRead: Int, secondsRead: Int, recordedAt: Date) {
        self.id = id
        self.dateString = dateString
        self.ayahsRead = ayahsRead
        self.pagesRead = pagesRead
        self.secondsRead = secondsRead
        self.recordedAt = recordedAt
    }
}

public struct ReadingDayDetail: Sendable {
    public let dateString: String
    public let summary: ReadingDayRecord?
    public let completedSurahs: [CompletedSurahDayItem]
    public let activityEvents: [ReadingActivityEventRecord]
    public let legacyActivity: ReadingDayRecord?

    public init(
        dateString: String,
        summary: ReadingDayRecord?,
        completedSurahs: [CompletedSurahDayItem],
        activityEvents: [ReadingActivityEventRecord],
        legacyActivity: ReadingDayRecord?
    ) {
        self.dateString = dateString
        self.summary = summary
        self.completedSurahs = completedSurahs
        self.activityEvents = activityEvents
        self.legacyActivity = legacyActivity
    }
}

public struct PendingDayReadingAddition: Identifiable, Sendable {
    public let id = UUID()
    public let label: String
    public let items: [(surah: Int, ayah: Int, page: Int)]
    public let pageCount: Int
    public let durationMinutes: Int

    public init(label: String, items: [(surah: Int, ayah: Int, page: Int)], pageCount: Int, durationMinutes: Int) {
        self.label = label
        self.items = items
        self.pageCount = pageCount
        self.durationMinutes = durationMinutes
    }
}
