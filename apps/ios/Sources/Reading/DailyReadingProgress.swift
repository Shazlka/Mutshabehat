import Foundation
import MushafCore
import SQLite3

struct DailyReadingProgress: Identifiable, Sendable {
    var id: String { dateString }
    let dateString: String
    let ayahs: Int
    let pages: Double
    let juz: Double
    let seconds: Int
    let isLegacy: Bool
}

extension QuranReadingDatabase {
    /// Activity rows provide time. Khatma rows provide coverage, once per credited ayah per khatma.
    func dailyProgress(using index: QuranIndex, on day: String? = nil) -> [DailyReadingProgress] {
        lock.lock()
        defer { lock.unlock() }
        guard let db else { return [] }

        let sql = """
        WITH credits AS (
            SELECT date(read_at, 'localtime') AS day, surah, ayah FROM khatma_read_ayahs
        ), dates AS (
            SELECT day FROM credits WHERE day IS NOT NULL
            UNION SELECT date_string FROM reading_days
        )
        SELECT dates.day, c.surah, c.ayah, COALESCE(d.seconds_read, 0),
               COALESCE(l.ayahs_read, 0), COALESCE(l.pages_read, 0)
        FROM dates
        LEFT JOIN credits c ON c.day = dates.day
        LEFT JOIN reading_days d ON d.date_string = dates.day
        LEFT JOIN reading_days_legacy l ON l.date_string = dates.day
        WHERE (?1 IS NULL OR dates.day = ?1)
        ORDER BY dates.day DESC, c.surah, c.ayah;
        """
        var statement: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &statement, nil) == SQLITE_OK else { return [] }
        defer { sqlite3_finalize(statement) }
        if let day { SQLiteBind.text(statement, 1, day) }

        var days: [DailyReadingProgress] = []
        var date = ""
        var ayahs = 0
        var pages = 0.0
        var juz = 0.0
        var seconds = 0
        var legacyAyahs = 0
        var legacyPages = 0
        func finishDay() {
            guard !date.isEmpty else { return }
            let usesLegacy = ayahs == 0 && (legacyAyahs > 0 || legacyPages > 0)
            days.append(DailyReadingProgress(
                dateString: date, ayahs: usesLegacy ? legacyAyahs : ayahs,
                pages: usesLegacy ? Double(legacyPages) : pages,
                juz: usesLegacy ? (legacyPages > 0 ? Double(legacyPages) * 30 / 604 : Double(legacyAyahs) * 30 / 6236) : juz,
                seconds: seconds, isLegacy: usesLegacy
            ))
        }
        while sqlite3_step(statement) == SQLITE_ROW {
            let next = sqliteColumnText(statement, 0)
            if next != date {
                finishDay()
                date = next
                ayahs = 0
                pages = 0
                juz = 0
                seconds = Int(sqlite3_column_int64(statement, 3))
                legacyAyahs = Int(sqlite3_column_int64(statement, 4))
                legacyPages = Int(sqlite3_column_int64(statement, 5))
            }
            guard sqlite3_column_type(statement, 1) != SQLITE_NULL else { continue }
            let key = AyahKey(surah: Int(sqlite3_column_int64(statement, 1)), ayah: Int(sqlite3_column_int64(statement, 2)))
            guard let page = index.page(of: key) else { continue }
            let fraction = index.weight(of: key)
            ayahs += 1
            pages += fraction
            if let part = index.juz(ofPage: page), let range = index.pages(ofJuz: part) {
                juz += fraction / Double(range.count)
            }
        }
        finishDay()
        return days
    }
}
