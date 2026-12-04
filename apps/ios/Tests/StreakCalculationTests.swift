import Foundation
import SQLite3
import XCTest
@testable import Mutshabehat

/// Streak math: the pure function must match the original formatter/Calendar loop exactly,
/// and the database entry point must stay fast with two years of history.
final class StreakCalculationTests: XCTestCase {
    // MARK: - Reference (the original loop, copied verbatim from recalculateStreaks)

    private func referenceStreaks(days: [String], today todayStr: String) -> (current: Int, longest: Int) {
        guard !days.isEmpty else { return (0, 0) }

        let calendar = Calendar.autoupdatingCurrent
        var streak = 0
        var maxStreak = 0
        var prevDate: Date? = nil

        for dayStr in days {
            guard let curDate = QuranReadingDatabase.dayFormatter.date(from: dayStr) else { continue }
            if let prev = prevDate {
                let diff = calendar.dateComponents([.day], from: prev, to: curDate).day ?? 0
                if diff == 1 {
                    streak += 1
                } else if diff > 1 {
                    streak = 1
                }
            } else {
                streak = 1
            }
            maxStreak = max(maxStreak, streak)
            prevDate = curDate
        }

        guard let lastRecordedStr = days.last,
              let lastRecordedDate = QuranReadingDatabase.dayFormatter.date(from: lastRecordedStr),
              let todayDate = QuranReadingDatabase.dayFormatter.date(from: todayStr) else {
            return (0, maxStreak)
        }

        let diffFromToday = calendar.dateComponents([.day], from: lastRecordedDate, to: todayDate).day ?? 0
        var activeStreak = 0
        if diffFromToday <= 0 {
            activeStreak = streak
        } else if diffFromToday == 1 {
            activeStreak = streak
        } else {
            activeStreak = 0
        }
        return (activeStreak, maxStreak)
    }

    // MARK: - Generators

    private struct SplitMix64 {
        var state: UInt64
        mutating func next() -> UInt64 {
            state &+= 0x9E37_79B9_7F4A_7C15
            var z = state
            z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
            z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
            return z ^ (z >> 31)
        }
        mutating func int(_ range: ClosedRange<Int>) -> Int {
            range.lowerBound + Int(next() % UInt64(range.upperBound - range.lowerBound + 1))
        }
    }

    private static let utcCalendar: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "UTC")!
        return c
    }()

    private static func string(year: Int, month: Int, day: Int) -> String {
        String(format: "%04d-%02d-%02d", year, month, day)
    }

    private static func date(_ y: Int, _ m: Int, _ d: Int) -> Date {
        utcCalendar.date(from: DateComponents(year: y, month: m, day: d, hour: 12))!
    }

    private static func string(_ date: Date) -> String {
        let c = utcCalendar.dateComponents([.year, .month, .day], from: date)
        return string(year: c.year!, month: c.month!, day: c.day!)
    }

    private static func addDays(_ n: Int, to s: String) -> String {
        let y = Int(s.prefix(4))!, m = Int(s.dropFirst(5).prefix(2))!, d = Int(s.suffix(2))!
        return string(utcCalendar.date(byAdding: .day, value: n, to: date(y, m, d))!)
    }

    /// Starts chosen to hit month ends, Dec to Jan, and Feb 28/29 in leap and non-leap years (incl. 2024, 2100).
    private static let startDays: [String] = [
        "2024-02-25", "2024-02-28", "2024-02-29", "2023-02-26", "2023-02-28", "2100-02-26", "2100-02-28",
        "2000-02-27", "1900-02-27", "2023-12-28", "2024-12-30", "2099-12-29", "2023-01-29", "2023-03-30",
        "2024-04-29", "2024-07-30", "2025-10-30", "2026-11-28", "2026-12-01", "0001-01-01", "9998-12-30"
    ]

    private func generatedCases(count: Int) -> [[String]] {
        var rng = SplitMix64(state: 0xC0FFEE_1234)
        var cases: [[String]] = [[], ["2026-05-05"]]
        while cases.count < count {
            var current = rng.int(0...3) == 0
                ? Self.startDays[rng.int(0...(Self.startDays.count - 1))]
                : Self.addDays(rng.int(0...30_000), to: "1990-01-01")
            let length = rng.int(1...90)
            let style = rng.int(0...3)   // 0: tight, 1: mixed, 2: sparse, 3: long runs with rare gaps
            var days: [String] = [current]
            for _ in 1..<length {
                let gap: Int
                switch style {
                case 0: gap = rng.int(0...1)
                case 1: gap = rng.int(0...5)
                case 2: gap = rng.int(1...5)
                default: gap = rng.int(0...19) == 0 ? rng.int(2...5) : 1
                }
                if gap == 0 { days.append(current) } else { current = Self.addDays(gap, to: current); days.append(current) }
            }
            cases.append(days)
        }
        return cases
    }

    // MARK: - a. Golden equivalence

    func testPureFunctionMatchesTheOriginalLoopOnGeneratedCases() {
        let cases = generatedCases(count: 700)
        var checked = 0
        for days in cases {
            var todays: [String] = ["2026-06-15"]
            if let last = days.last {
                todays = [last, Self.addDays(1, to: last), Self.addDays(2, to: last), Self.addDays(-1, to: last),
                          Self.addDays(30, to: last)]
            }
            for today in todays {
                let expected = referenceStreaks(days: days, today: today)
                let actual = QuranReadingDatabase.streaks(sortedDayStrings: days, today: today)
                XCTAssertEqual(actual.current, expected.current, "current \(days.suffix(4)) today \(today)")
                XCTAssertEqual(actual.longest, expected.longest, "longest \(days.suffix(4)) today \(today)")
                checked += 1
            }
        }
        XCTAssertGreaterThanOrEqual(checked, 500)
    }

    func testPureFunctionMatchesTheOriginalLoopOnLeapAndYearBoundaries() {
        let runs: [[String]] = [
            ["2024-02-27", "2024-02-28", "2024-02-29", "2024-03-01"],
            ["2023-02-27", "2023-02-28", "2023-03-01"],
            ["2100-02-27", "2100-02-28", "2100-03-01"],
            ["2000-02-28", "2000-02-29", "2000-03-01"],
            ["2023-12-30", "2023-12-31", "2024-01-01", "2024-01-03"],
            ["2024-02-28", "2024-03-01"],
            ["2023-01-31", "2023-02-01"]
        ]
        for days in runs {
            for today in [days.last!, Self.addDays(1, to: days.last!), Self.addDays(2, to: days.last!), days.first!] {
                let expected = referenceStreaks(days: days, today: today)
                let actual = QuranReadingDatabase.streaks(sortedDayStrings: days, today: today)
                XCTAssertEqual(actual.current, expected.current, "\(days) today \(today)")
                XCTAssertEqual(actual.longest, expected.longest, "\(days) today \(today)")
            }
        }
    }

    func testPureFunctionMatchesTheOriginalLoopOnUnparseableInput() {
        let cases: [(days: [String], today: String)] = [
            (["garbage"], "2026-01-01"),
            (["2026-01-01", "garbage", "2026-01-02"], "2026-01-02"),
            (["2026-01-01", "2026-01-02", "garbage"], "2026-01-03"),
            (["2026-01-01", "2026-02-30", "2026-01-02"], "2026-01-02"),
            (["2023-02-28", "2023-02-29", "2023-03-01"], "2023-03-01"),
            (["2026-01-01", "2026-01-02"], "not a date"),
            (["", "2026-01-01"], "2026-01-01"),
            (["2026-04-30", "2026-04-31", "2026-05-01"], "2026-05-01"),
            (["2026-01-31", "2026-01-32", "2026-02-01"], "2026-02-01"),
            (["2026-01-01", "2026-00-10", "2026-01-02"], "2026-01-02"),
            (["2026-01-01", "2026-13-01", "2026-01-02"], "2026-01-02"),
            (["2026-01-01", "2026-01-00", "2026-01-02"], "2026-01-02"),
            (["2026-01-01", "2026-01-02"], "2026-02-30"),
            (["2026-01-01", "26-01-02", "2026-1-02", "2026-01-02x"], "2026-01-02"),
            ([], "2026-01-01")
        ]
        for (days, today) in cases {
            let expected = referenceStreaks(days: days, today: today)
            let actual = QuranReadingDatabase.streaks(sortedDayStrings: days, today: today)
            XCTAssertEqual(actual.current, expected.current, "\(days) today \(today)")
            XCTAssertEqual(actual.longest, expected.longest, "\(days) today \(today)")
        }
    }

    // MARK: - b. Through the database

    private func readDays(_ days: [String], into database: QuranReadingDatabase) {
        for day in days {
            let parts = day.split(separator: "-").map { Int($0)! }
            // Local noon of that civil day, so the stored string is exactly `day` in the device time zone.
            var components = DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 12)
            components.calendar = Calendar(identifier: .gregorian)
            components.timeZone = TimeZone.autoupdatingCurrent
            let date = components.date!
            database.recordDailyReadingActivity(ayahsCount: 5, pagesCount: 1, seconds: 60, on: date)
        }
    }

    private func localNoon(_ day: String) -> Date {
        let parts = day.split(separator: "-").map { Int($0)! }
        var components = DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 12)
        components.calendar = Calendar(identifier: .gregorian)
        components.timeZone = TimeZone.autoupdatingCurrent
        return components.date!
    }

    func testDatabaseStreakThroughToday() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        readDays(["2026-03-01", "2026-03-02", "2026-03-03", "2026-03-04"], into: fixture.database)
        let result = fixture.database.calculateStreaks(asOf: localNoon("2026-03-04"))
        XCTAssertEqual(result.currentStreak, 4)
        XCTAssertEqual(result.longestStreak, 4)
        XCTAssertEqual(result.totalReadingDays, 4)
    }

    func testDatabaseStreakEndingYesterdayStaysAlive() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        readDays(["2026-03-01", "2026-03-02", "2026-03-03"], into: fixture.database)
        let result = fixture.database.calculateStreaks(asOf: localNoon("2026-03-04"))
        XCTAssertEqual(result.currentStreak, 3)
        XCTAssertEqual(result.longestStreak, 3)
    }

    func testDatabaseStreakBrokenByAFullMissedDay() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        readDays(["2026-03-01", "2026-03-02", "2026-03-03"], into: fixture.database)
        let result = fixture.database.calculateStreaks(asOf: localNoon("2026-03-05"))
        XCTAssertEqual(result.currentStreak, 0)
        XCTAssertEqual(result.longestStreak, 3)
        XCTAssertEqual(result.totalReadingDays, 3)
    }

    func testDatabaseLongestStreakInThePastAndMonthBoundary() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        // 5-day run across Feb 28 / Feb 29 / Mar 1 (2024 is a leap year), a gap, then a 2-day run ending today.
        readDays(["2024-02-27", "2024-02-28", "2024-02-29", "2024-03-01", "2024-03-02",
                  "2024-03-10", "2024-03-11"], into: fixture.database)
        let result = fixture.database.calculateStreaks(asOf: localNoon("2024-03-11"))
        XCTAssertEqual(result.currentStreak, 2)
        XCTAssertEqual(result.longestStreak, 5)
        XCTAssertEqual(result.totalReadingDays, 7)
    }

    func testDatabaseRecordDailyReadingActivityReturnsTheStreak() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        readDays(["2025-12-30", "2025-12-31"], into: fixture.database)
        let result = fixture.database.recordDailyReadingActivity(ayahsCount: 1, pagesCount: 0, seconds: 5, on: localNoon("2026-01-01"))
        XCTAssertEqual(result.currentStreak, 3)
        XCTAssertEqual(result.longestStreak, 3)
    }

    func testDatabaseWritesLongestStreakMetadata() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        readDays(["2026-03-01", "2026-03-02", "2026-03-03", "2026-03-10"], into: fixture.database)
        _ = fixture.database.calculateStreaks(asOf: localNoon("2026-03-10"))
        // No public accessor exists for this key, so read it from the file directly.
        XCTAssertEqual(try metadataValue("longest_streak", at: fixture.database.databaseURL), "3")
        // The write keeps the maximum when a later calculation sees a shorter longest streak.
        XCTAssertEqual(fixture.database.calculateStreaks(asOf: localNoon("2026-03-10")).longestStreak, 3)
    }

    // MARK: - c. Performance

    func testCalculateStreaksIsFastWithTwoYearsOfHistory() throws {
        let fixture = try makeFixture()
        defer { fixture.cleanup() }
        var days: [String] = []
        var day = "2024-12-01"
        for i in 0..<730 {
            if i % 37 != 36 { days.append(day) }   // an occasional gap
            day = Self.addDays(1, to: day)
        }
        readDays(days, into: fixture.database)
        let today = localNoon(Self.addDays(-1, to: day))
        let reference = referenceStreaks(days: days, today: Self.addDays(-1, to: day))
        let first = fixture.database.calculateStreaks(asOf: today)
        XCTAssertEqual(first.currentStreak, reference.current)
        XCTAssertEqual(first.longestStreak, reference.longest)

        var millis: [Double] = []
        for _ in 0..<10 {
            let start = DispatchTime.now().uptimeNanoseconds
            _ = fixture.database.calculateStreaks(asOf: today)
            millis.append(Double(DispatchTime.now().uptimeNanoseconds - start) / 1e6)
        }
        let median = millis.sorted()[millis.count / 2]
        print("STREAKTIMING median ms: \(median) all: \(millis)")
        XCTAssertLessThan(median, 5, "calculateStreaks median \(median) ms")
    }

    // MARK: - Helpers

    private func metadataValue(_ key: String, at url: URL) throws -> String? {
        var handle: OpaquePointer?
        guard sqlite3_open_v2(url.path, &handle, SQLITE_OPEN_READONLY, nil) == SQLITE_OK else {
            throw NSError(domain: "StreakCalculationTests", code: 1)
        }
        defer { sqlite3_close(handle) }
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(handle, "SELECT value FROM reading_metadata WHERE key = ?;", -1, &stmt, nil) == SQLITE_OK else {
            throw NSError(domain: "StreakCalculationTests", code: 2)
        }
        defer { sqlite3_finalize(stmt) }
        sqlite3_bind_text(stmt, 1, key, -1, unsafeBitCast(-1, to: sqlite3_destructor_type.self))
        guard sqlite3_step(stmt) == SQLITE_ROW, let text = sqlite3_column_text(stmt, 0) else { return nil }
        return String(cString: text)
    }

    private func makeFixture() throws -> (database: QuranReadingDatabase, cleanup: () -> Void) {
        let directory = FileManager.default.temporaryDirectory
            .appendingPathComponent("streak-calculation-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let database = QuranReadingDatabase(url: directory.appendingPathComponent("reading.sqlite"))
        return (database, { try? FileManager.default.removeItem(at: directory) })
    }
}
