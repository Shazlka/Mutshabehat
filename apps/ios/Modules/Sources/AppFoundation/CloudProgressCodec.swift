import CryptoKit
import Foundation
import SQLite3

public enum CloudError: LocalizedError, Equatable, Sendable {
    case unavailable, signIn, sessionExpired, invalidData, changed, connection

    public var errorDescription: String? {
        switch self {
        case .unavailable: "خدمة المزامنة غير مهيأة في هذا الإصدار."
        case .signIn: "تعذر تسجيل الدخول. حاول مرة أخرى."
        case .sessionExpired: "انتهت جلسة السحابة. يرجى تسجيل الدخول مرة أخرى."
        case .invalidData: "تعذر قراءة بيانات التقدم."
        case .changed: "تغيّرت البيانات أثناء المزامنة. أعد المحاولة."
        case .connection: "تعذر الاتصال بالمزامنة. تقدّمك محفوظ على الجهاز."
        }
    }
}

public typealias ProgressSnapshot = [String: [[String?]]]

public enum ProgressDataset: String, CaseIterable, Sendable {
    case khatma, memorization

    public var tables: [String] {
        switch self {
        case .khatma: ["khatmas", "khatma_read_ayahs", "reading_days", "reading_days_legacy",
                       "reading_activity_events", "reading_deletions"]
        case .memorization: ["memorization_ayahs", "memorization_batches", "memorization_events",
                             "memorization_goals", "memorization_meta"]
        }
    }

    public var title: String { self == .khatma ? "الختمة" : "الحفظ" }

    /// The columns of every synced table, in the one order the cloud format uses. They are read and written by name,
    /// never with `SELECT *`: a table keeps the column order it was created or migrated with, and that differs between
    /// installs (an older iPhone database has `last_read_at` before `seconds_read` in `reading_days`).
    public static let columns: [String: [String]] = [
        "khatmas": ["id", "khatma_number", "started_at", "completed_at", "status", "percent_complete"],
        "khatma_read_ayahs": ["khatma_id", "surah", "ayah", "page", "read_at"],
        "reading_days": ["date_string", "ayahs_read", "pages_read", "seconds_read", "last_read_at"],
        "reading_days_legacy": ["date_string", "ayahs_read", "pages_read", "seconds_read", "last_read_at"],
        "reading_activity_events": ["id", "date_string", "ayahs_read", "pages_read", "seconds_read", "recorded_at"],
        "reading_deletions": ["kind", "khatma_number", "surah", "ayah", "page", "deleted_at"],
        "memorization_ayahs": ["surah", "ayah", "status", "review_strength", "is_learning", "first_memorized_at",
                               "last_status_changed_at", "last_reviewed_at", "next_review_at", "review_count",
                               "successful_review_count", "consecutive_successful_reviews", "error_count", "updated_at"],
        "memorization_batches": ["id", "created_at", "kind", "label", "scope_json", "ayah_count", "device_id",
                                 "counts_for_streak", "gain_ayahs", "undone_at", "undoes_batch_id"],
        "memorization_events": ["id", "batch_id", "surah", "ayah", "at", "old_status", "new_status", "old_strength",
                                "new_strength", "before_json", "after_json"],
        "memorization_goals": ["id", "json"],
        "memorization_meta": ["key", "value"],
    ]

    public static let primaryKeyColumns: [String: [Int]] = [
        "khatmas": [0],
        "khatma_read_ayahs": [0, 1, 2],
        "reading_days": [0],
        "reading_days_legacy": [0],
        "reading_activity_events": [0],
        "reading_deletions": [0, 1, 2, 3, 4],
        "memorization_ayahs": [0, 1],
        "memorization_batches": [0],
        "memorization_events": [1, 2, 3],
        "memorization_goals": [0],
        "memorization_meta": [0],
    ]

    private static func list(_ table: String) -> String {
        (columns[table] ?? []).map { "\"\($0)\"" }.joined(separator: ", ")
    }

    public func hasProgress(_ snapshot: ProgressSnapshot) -> Bool {
        tables.contains { table in
            switch table {
            case "khatmas": snapshot[table, default: []].contains { $0[4] == "completed" }
            case "memorization_meta": !snapshot[table, default: []].isEmpty
            default: !snapshot[table, default: []].isEmpty
            }
        }
    }

    public func capture(_ db: OpaquePointer) throws -> ProgressSnapshot {
        var result: ProgressSnapshot = [:]
        for table in tables {
            let filter = table == "memorization_meta" ? " WHERE key IN ('milestones_seen','quran_completed_at')" : ""
            var statement: OpaquePointer?
            defer { sqlite3_finalize(statement) }
            try check(sqlite3_prepare_v2(db, "SELECT \(Self.list(table)) FROM \(table)\(filter)", -1, &statement, nil))
            let count = sqlite3_column_count(statement)
            var rows: [[String?]] = []
            var status = sqlite3_step(statement)
            while status == SQLITE_ROW {
                rows.append((0..<count).map { index in
                    guard let bytes = sqlite3_column_text(statement, index) else { return nil }
                    return String(decoding: UnsafeBufferPointer(start: bytes, count: Int(sqlite3_column_bytes(statement, index))), as: UTF8.self)
                })
                status = sqlite3_step(statement)
            }
            try check(status, expected: SQLITE_DONE)
            result[table] = rows.sorted { left, right in
                left.lexicographicallyPrecedes(right) { ($0 ?? "") < ($1 ?? "") }
            }
        }
        return result
    }

    public func replace(_ snapshot: ProgressSnapshot, in db: OpaquePointer) throws {
        guard Set(snapshot.keys) == Set(tables) else { throw CloudError.invalidData }
        try check(sqlite3_exec(db, "BEGIN IMMEDIATE", nil, nil, nil))
        do {
            for table in tables.reversed() {
                let filter = table == "memorization_meta" ? " WHERE key IN ('milestones_seen','quran_completed_at')" : ""
                try check(sqlite3_exec(db, "DELETE FROM \(table)\(filter)", nil, nil, nil))
            }
            for table in tables {
                for row in snapshot[table, default: []] {
                    if table == "memorization_meta",
                       !["milestones_seen", "quran_completed_at"].contains(row.first.flatMap { $0 } ?? "") {
                        throw CloudError.invalidData
                    }
                    guard row.count == Self.columns[table]?.count else { throw CloudError.invalidData }
                    let placeholders = Array(repeating: "?", count: row.count).joined(separator: ",")
                    var statement: OpaquePointer?
                    defer { sqlite3_finalize(statement) }
                    try check(sqlite3_prepare_v2(db, "INSERT INTO \(table) (\(Self.list(table))) VALUES (\(placeholders))", -1, &statement, nil))
                    for (index, value) in row.enumerated() {
                        let slot = Int32(index + 1)
                        if let value {
                            try check(sqlite3_bind_text(statement, slot, value, -1, unsafeBitCast(-1, to: sqlite3_destructor_type.self)))
                        } else {
                            try check(sqlite3_bind_null(statement, slot))
                        }
                    }
                    try check(sqlite3_step(statement), expected: SQLITE_DONE)
                }
            }
            try check(sqlite3_exec(db, "COMMIT", nil, nil, nil))
        } catch {
            sqlite3_exec(db, "ROLLBACK", nil, nil, nil)
            throw error
        }
    }

    public static func fingerprint(_ snapshot: ProgressSnapshot) throws -> String {
        canonicalFingerprint(snapshot, sortedKeys: true, escapeSlash: false)
    }

    public static func canonicalJson(_ snapshot: ProgressSnapshot, sortedKeys: Bool = true, escapeSlash: Bool = false) -> String {
        var out = "{"
        let keys = sortedKeys ? snapshot.keys.sorted() : Array(snapshot.keys)
        for (tableIdx, table) in keys.enumerated() {
            if tableIdx > 0 { out.append(",") }
            appendJsonString(table, to: &out, escapeSlash: escapeSlash)
            out.append(":[")
            let rows = snapshot[table] ?? []
            for (rowIdx, row) in rows.enumerated() {
                if rowIdx > 0 { out.append(",") }
                out.append("[")
                for (colIdx, cell) in row.enumerated() {
                    if colIdx > 0 { out.append(",") }
                    if let cell {
                        appendJsonString(cell, to: &out, escapeSlash: escapeSlash)
                    } else {
                        out.append("null")
                    }
                }
                out.append("]")
            }
            out.append("]")
        }
        out.append("}")
        return out
    }

    private static func appendJsonString(_ value: String, to out: inout String, escapeSlash: Bool) {
        out.append("\"")
        for scalar in value.unicodeScalars {
            switch scalar.value {
            case 0x22: out.append("\\\"")
            case 0x5C: out.append("\\\\")
            case 0x2F where escapeSlash: out.append("\\/")
            case 0x08: out.append("\\b")
            case 0x0C: out.append("\\f")
            case 0x0A: out.append("\\n")
            case 0x0D: out.append("\\r")
            case 0x09: out.append("\\t")
            case 0x00..<0x20:
                out.append(String(format: "\\u%04x", scalar.value))
            default:
                out.unicodeScalars.append(scalar)
            }
        }
        out.append("\"")
    }

    public static func canonicalFingerprint(_ snapshot: ProgressSnapshot, sortedKeys: Bool = true, escapeSlash: Bool = false) -> String {
        let json = canonicalJson(snapshot, sortedKeys: sortedKeys, escapeSlash: escapeSlash)
        return SHA256.hash(data: Data(json.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    /// Writes only the rows that changed between `current` and `target` in one SQLite transaction.
    /// Falls back to full table replacement when no prior snapshot exists or when most rows changed.
    public func applyChanges(from current: ProgressSnapshot?, to target: ProgressSnapshot, in db: OpaquePointer) throws {
        guard let current else {
            try replace(target, in: db)
            return
        }
        let delta = try diff(from: current, to: target)
        if delta.isEmpty { return }
        let changedRows = delta.tables.values.reduce(0) { $0 + $1.upserts.count + $1.deletes.count }
        let totalRows = max(1, target.values.reduce(0) { $0 + $1.count })
        if changedRows * 2 > totalRows && totalRows > 50 {
            try replace(target, in: db)
            return
        }
        try validate(target)
        try check(sqlite3_exec(db, "BEGIN IMMEDIATE", nil, nil, nil))
        do {
            for table in tables.reversed() {
                guard let keys = delta.tables[table]?.deletes, !keys.isEmpty,
                      let pkCols = Self.primaryKeyColumns[table],
                      let colNames = Self.columns[table] else { continue }
                let clause = pkCols.map { "\"\(colNames[$0])\" = ?" }.joined(separator: " AND ")
                let sql = "DELETE FROM \(table) WHERE \(clause)"
                for key in keys {
                    var statement: OpaquePointer?
                    defer { sqlite3_finalize(statement) }
                    try check(sqlite3_prepare_v2(db, sql, -1, &statement, nil))
                    for (idx, val) in key.enumerated() {
                        let slot = Int32(idx + 1)
                        if let val {
                            try check(sqlite3_bind_text(statement, slot, val, -1, unsafeBitCast(-1, to: sqlite3_destructor_type.self)))
                        } else {
                            try check(sqlite3_bind_null(statement, slot))
                        }
                    }
                    try check(sqlite3_step(statement), expected: SQLITE_DONE)
                }
            }
            for table in tables {
                guard let upserts = delta.tables[table]?.upserts, !upserts.isEmpty,
                      let colNames = Self.columns[table] else { continue }
                let pkCols = Self.primaryKeyColumns[table] ?? []
                let pkSet = Set(pkCols)
                let nonPkCols = colNames.indices.filter { !pkSet.contains($0) }
                let placeholders = Array(repeating: "?", count: colNames.count).joined(separator: ",")
                let insertSQL = "INSERT INTO \(table) (\(Self.list(table))) VALUES (\(placeholders))"
                let updateSQL: String? = if nonPkCols.isEmpty || pkCols.isEmpty {
                    nil
                } else {
                    "UPDATE \(table) SET \(nonPkCols.map { "\"\(colNames[$0])\" = ?" }.joined(separator: ", ")) WHERE \(pkCols.map { "\"\(colNames[$0])\" IS ?" }.joined(separator: " AND "))"
                }
                for row in upserts {
                    if table == "memorization_events", let rowID = row.first ?? nil {
                        // memorization_events has AUTOINCREMENT SQLite PK `id` while synced logically by (batch_id, surah, ayah).
                        var clearIDStmt: OpaquePointer?
                        defer { sqlite3_finalize(clearIDStmt) }
                        let clearSQL = "DELETE FROM memorization_events WHERE id = ? AND NOT (batch_id IS ? AND surah IS ? AND ayah IS ?)"
                        try check(sqlite3_prepare_v2(db, clearSQL, -1, &clearIDStmt, nil))
                        try bindValue(rowID, to: clearIDStmt, slot: 1)
                        try bindValue(row[1], to: clearIDStmt, slot: 2)
                        try bindValue(row[2], to: clearIDStmt, slot: 3)
                        try bindValue(row[3], to: clearIDStmt, slot: 4)
                        try check(sqlite3_step(clearIDStmt), expected: SQLITE_DONE)
                    }
                    var updatedExisting = false
                    if let updateSQL {
                        var updStmt: OpaquePointer?
                        defer { sqlite3_finalize(updStmt) }
                        try check(sqlite3_prepare_v2(db, updateSQL, -1, &updStmt, nil))
                        var slot: Int32 = 1
                        for idx in nonPkCols {
                            try bindValue(row[idx], to: updStmt, slot: slot)
                            slot += 1
                        }
                        for idx in pkCols {
                            try bindValue(row[idx], to: updStmt, slot: slot)
                            slot += 1
                        }
                        try check(sqlite3_step(updStmt), expected: SQLITE_DONE)
                        updatedExisting = sqlite3_changes(db) > 0
                    }
                    if !updatedExisting {
                        var insStmt: OpaquePointer?
                        defer { sqlite3_finalize(insStmt) }
                        let sql = (nonPkCols.isEmpty || pkCols.isEmpty)
                            ? "INSERT OR IGNORE INTO \(table) (\(Self.list(table))) VALUES (\(placeholders))"
                            : insertSQL
                        try check(sqlite3_prepare_v2(db, sql, -1, &insStmt, nil))
                        for (idx, val) in row.enumerated() {
                            try bindValue(val, to: insStmt, slot: Int32(idx + 1))
                        }
                        try check(sqlite3_step(insStmt), expected: SQLITE_DONE)
                    }
                }
            }
            for table in tables {
                let filter = table == "memorization_meta" ? " WHERE key IN ('milestones_seen','quran_completed_at')" : ""
                var countStmt: OpaquePointer?
                defer { sqlite3_finalize(countStmt) }
                try check(sqlite3_prepare_v2(db, "SELECT COUNT(*) FROM \(table)\(filter)", -1, &countStmt, nil))
                guard sqlite3_step(countStmt) == SQLITE_ROW else { throw CloudError.invalidData }
                let actual = Int(sqlite3_column_int64(countStmt, 0))
                guard actual == target[table, default: []].count else { throw CloudError.invalidData }
            }
            try check(sqlite3_exec(db, "COMMIT", nil, nil, nil))
        } catch {
            sqlite3_exec(db, "ROLLBACK", nil, nil, nil)
            throw error
        }
    }

    private func bindValue(_ val: String?, to statement: OpaquePointer?, slot: Int32) throws {
        if let val {
            try check(sqlite3_bind_text(statement, slot, val, -1, unsafeBitCast(-1, to: sqlite3_destructor_type.self)))
        } else {
            try check(sqlite3_bind_null(statement, slot))
        }
    }

    private func check(_ status: Int32, expected: Int32 = SQLITE_OK) throws {
        guard status == expected else { throw CloudError.invalidData }
    }
}

public struct ProgressTableDelta: Codable, Equatable, Sendable {
    public var upserts: [[String?]]
    public var deletes: [[String?]]

    public init(upserts: [[String?]], deletes: [[String?]]) {
        self.upserts = upserts
        self.deletes = deletes
    }

    public var isEmpty: Bool { upserts.isEmpty && deletes.isEmpty }
}

public struct ProgressDelta: Codable, Equatable, Sendable {
    public var v: Int = 2
    public var tables: [String: ProgressTableDelta]

    public init(v: Int = 2, tables: [String: ProgressTableDelta]) {
        self.v = v
        self.tables = tables
    }

    public var isEmpty: Bool { tables.values.allSatisfy(\.isEmpty) }
}

public enum WireCompression: Sendable {
    public static let magic = Data([0x51, 0x5A, 0x44, 0x31]) // "QZD1"
    private static let maxDecompressedBytes = 32 * 1024 * 1024

    public static func compress(_ data: Data) -> Data {
        guard data.count > 64,
              let compressed = try? (data as NSData).compressed(using: .zlib) as Data,
              compressed.count + magic.count < data.count else {
            return data
        }
        return magic + compressed
    }

    public static func decompress(_ data: Data) throws -> Data {
        guard data.starts(with: magic) else { return data }
        let body = data.dropFirst(magic.count)
        guard let output = try? (body as NSData).decompressed(using: .zlib) as Data,
              output.count <= maxDecompressedBytes else {
            throw CloudError.invalidData
        }
        return output
    }
}

public extension ProgressDataset {
    func emptySnapshot() -> ProgressSnapshot {
        Dictionary(uniqueKeysWithValues: tables.map { ($0, []) })
    }

    static func sortRows(_ rows: [[String?]]) -> [[String?]] {
        rows.sorted { left, right in
            left.lexicographicallyPrecedes(right) { ($0 ?? "") < ($1 ?? "") }
        }
    }

    static func rowKey(_ row: [String?], table: String) -> [String?] {
        (primaryKeyColumns[table] ?? []).map { index in
            index < row.count ? row[index] : nil
        }
    }

    func validate(_ snapshot: ProgressSnapshot) throws {
        guard Set(snapshot.keys) == Set(tables) else { throw CloudError.invalidData }
        for (table, rows) in snapshot {
            guard let expectedColumns = Self.columns[table] else { throw CloudError.invalidData }
            for row in rows {
                guard row.count == expectedColumns.count,
                      row.allSatisfy({ $0.map { $0.utf16.count <= 256 * 1024 && !$0.contains("\0") } ?? true }) else {
                    throw CloudError.invalidData
                }
                if table == "memorization_meta",
                   !["milestones_seen", "quran_completed_at"].contains(row[0] ?? "") {
                    throw CloudError.invalidData
                }
            }
        }
    }

    func diff(from base: ProgressSnapshot, to target: ProgressSnapshot) throws -> ProgressDelta {
        try validate(base)
        try validate(target)
        var tableDeltas: [String: ProgressTableDelta] = [:]
        for table in tables {
            let baseMap = Dictionary(base[table, default: []].map { (Self.rowKey($0, table: table), $0) },
                                     uniquingKeysWith: { _, latest in latest })
            let targetMap = Dictionary(target[table, default: []].map { (Self.rowKey($0, table: table), $0) },
                                       uniquingKeysWith: { _, latest in latest })
            var upserts: [[String?]] = []
            for (key, row) in targetMap where baseMap[key] != row {
                upserts.append(row)
            }
            var deletes: [[String?]] = []
            for key in baseMap.keys where targetMap[key] == nil {
                deletes.append(key)
            }
            if !upserts.isEmpty || !deletes.isEmpty {
                tableDeltas[table] = ProgressTableDelta(
                    upserts: Self.sortRows(upserts),
                    deletes: Self.sortRows(deletes)
                )
            }
        }
        return ProgressDelta(v: 2, tables: tableDeltas)
    }

    func applying(_ delta: ProgressDelta, to base: ProgressSnapshot) throws -> ProgressSnapshot {
        guard delta.v == 2 else { throw CloudError.invalidData }
        try validate(base)
        var result = emptySnapshot()
        for table in tables {
            var map = Dictionary(base[table, default: []].map { (Self.rowKey($0, table: table), $0) },
                                 uniquingKeysWith: { _, latest in latest })
            if let change = delta.tables[table] {
                let keyCount = Self.primaryKeyColumns[table]?.count ?? 0
                for key in change.deletes {
                    guard key.count == keyCount else { throw CloudError.invalidData }
                    map.removeValue(forKey: key)
                }
                let columnCount = Self.columns[table]?.count ?? 0
                for row in change.upserts {
                    guard row.count == columnCount,
                          row.allSatisfy({ $0.map { $0.utf16.count <= 256 * 1024 && !$0.contains("\0") } ?? true }) else {
                        throw CloudError.invalidData
                    }
                    if table == "memorization_meta",
                       !["milestones_seen", "quran_completed_at"].contains(row[0] ?? "") {
                        throw CloudError.invalidData
                    }
                    map[Self.rowKey(row, table: table)] = row
                }
            }
            result[table] = Self.sortRows(Array(map.values))
        }
        return result
    }

    func hashMatches(_ snapshot: ProgressSnapshot, expected: String) -> Bool {
        var candidates = [snapshot]
        if self == .khatma, let raw = snapshot["reading_deletions"], raw.count > 1 {
            var compat = snapshot
            compat["reading_deletions"] = raw.sorted {
                let lhs = $0.last.flatMap { $0 } ?? ""
                let rhs = $1.last.flatMap { $0 } ?? ""
                return lhs < rhs
            }
            candidates.append(compat)
        }
        for candidate in candidates {
            for sorted in [true, false] {
                for escapeSlash in [false, true] {
                    let candidateHash = sorted
                        ? ProgressDataset.canonicalFingerprint(candidate, sortedKeys: true, escapeSlash: escapeSlash)
                        : orderedFingerprint(candidate, escapeSlash: escapeSlash)
                    if candidateHash == expected {
                        return true
                    }
                }
            }
        }
        return false
    }

    private func orderedFingerprint(_ snapshot: ProgressSnapshot, escapeSlash: Bool) -> String {
        var out = "{"
        for (tableIdx, table) in tables.enumerated() {
            if tableIdx > 0 { out.append(",") }
            let single = [table: snapshot[table] ?? []]
            let part = ProgressDataset.canonicalJson(single, sortedKeys: false, escapeSlash: escapeSlash)
            out.append(String(part.dropFirst().dropLast()))
        }
        out.append("}")
        return SHA256.hash(data: Data(out.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    /// 3-way semantic merge between `local` and `remote` relative to their common `base` snapshot.
    /// Propagates deletions while preserving concurrent progress on both devices without discarding edits.
    func merge(base: ProgressSnapshot, local: ProgressSnapshot, remote: ProgressSnapshot) throws -> ProgressSnapshot {
        try validate(base)
        try validate(local)
        try validate(remote)
        switch self {
        case .memorization:
            return Self.mergeMemorization(base: base, local: local, remote: remote)
        case .khatma:
            return Self.mergeKhatma(base: base, local: local, remote: remote)
        }
    }

    private static func keyed(_ rows: [[String?]], table: String) -> [[String?]: [String?]] {
        Dictionary(rows.map { (rowKey($0, table: table), $0) }, uniquingKeysWith: { _, latest in latest })
    }

    private static func threeWayRows(
        base: [[String?]],
        local: [[String?]],
        remote: [[String?]],
        table: String,
        resolveConflict: ([String?], [String?]) -> [String?]
    ) -> [[String?]] {
        let baseMap = keyed(base, table: table)
        let localMap = keyed(local, table: table)
        let remoteMap = keyed(remote, table: table)
        let allKeys = Set(baseMap.keys).union(localMap.keys).union(remoteMap.keys)
        var merged: [[String?]] = []
        for key in allKeys {
            let b = baseMap[key]
            let l = localMap[key]
            let r = remoteMap[key]
            let chosen: [String?]?
            if l == r {
                chosen = l
            } else if l == b {
                chosen = r
            } else if r == b {
                chosen = l
            } else if let lRow = l, let rRow = r {
                chosen = resolveConflict(lRow, rRow)
            } else {
                // One side deleted a row that the other side modified; keep the modification so data isn't silently lost.
                chosen = l ?? r
            }
            if let chosen { merged.append(chosen) }
        }
        return sortRows(merged)
    }

    private static func mergeMemorization(
        base: ProgressSnapshot,
        local: ProgressSnapshot,
        remote: ProgressSnapshot
    ) -> ProgressSnapshot {
        let ayahs = threeWayRows(
            base: base["memorization_ayahs", default: []],
            local: local["memorization_ayahs", default: []],
            remote: remote["memorization_ayahs", default: []],
            table: "memorization_ayahs"
        ) { lRow, rRow in
            let lUpdated = lRow[13].flatMap(Int64.init) ?? 0
            let rUpdated = rRow[13].flatMap(Int64.init) ?? 0
            if lUpdated > rUpdated { return lRow }
            if rUpdated > lUpdated { return rRow }
            return rRow
        }

        let batches = threeWayRows(
            base: base["memorization_batches", default: []],
            local: local["memorization_batches", default: []],
            remote: remote["memorization_batches", default: []],
            table: "memorization_batches"
        ) { lRow, rRow in
            let lUndone = lRow[9]
            let rUndone = rRow[9]
            if lUndone == nil && rUndone != nil { return rRow }
            if rUndone == nil && lUndone != nil { return lRow }
            return (lUndone ?? "") >= (rUndone ?? "") ? lRow : rRow
        }

        let rawEvents = threeWayRows(
            base: base["memorization_events", default: []],
            local: local["memorization_events", default: []],
            remote: remote["memorization_events", default: []],
            table: "memorization_events"
        ) { _, rRow in rRow }

        // Deduplicate SQLite AUTOINCREMENT id (col 0) across offline events created on different devices.
        let remoteIDs = Dictionary(remote["memorization_events", default: []].compactMap { row -> ([String?], String)? in
            guard let id = row[0] else { return nil }
            return (rowKey(row, table: "memorization_events"), id)
        }, uniquingKeysWith: { _, latest in latest })
        var usedIDs = Set<Int64>()
        var eventsWithPreferred = rawEvents.map { row -> [String?] in
            var copy = row
            if let remoteID = remoteIDs[rowKey(row, table: "memorization_events")] {
                copy[0] = remoteID
            }
            return copy
        }
        for row in eventsWithPreferred {
            if let parsed = row[0].flatMap(Int64.init), remoteIDs[rowKey(row, table: "memorization_events")] != nil {
                usedIDs.insert(parsed)
            }
        }
        var nextID = (usedIDs.max() ?? 0) + 1
        for i in eventsWithPreferred.indices {
            if remoteIDs[rowKey(eventsWithPreferred[i], table: "memorization_events")] != nil { continue }
            let existing = eventsWithPreferred[i][0].flatMap(Int64.init)
            if let id = existing, id > 0, !usedIDs.contains(id) {
                usedIDs.insert(id)
                if id >= nextID { nextID = id + 1 }
            } else {
                while usedIDs.contains(nextID) { nextID += 1 }
                eventsWithPreferred[i][0] = String(nextID)
                usedIDs.insert(nextID)
                nextID += 1
            }
        }

        let goals = threeWayRows(
            base: base["memorization_goals", default: []],
            local: local["memorization_goals", default: []],
            remote: remote["memorization_goals", default: []],
            table: "memorization_goals"
        ) { _, rRow in rRow }

        let meta = threeWayRows(
            base: base["memorization_meta", default: []],
            local: local["memorization_meta", default: []],
            remote: remote["memorization_meta", default: []],
            table: "memorization_meta"
        ) { lRow, rRow in
            let key = lRow[0] ?? ""
            let lVal = lRow[1] ?? ""
            let rVal = rRow[1] ?? ""
            if key == "milestones_seen" {
                let merged = Set(lVal.split(separator: ",").map(String.init))
                    .union(rVal.split(separator: ",").map(String.init))
                    .filter { !$0.isEmpty }
                    .sorted()
                    .joined(separator: ",")
                return [key, merged]
            }
            if key == "quran_completed_at" {
                if lVal.isEmpty { return rRow }
                if rVal.isEmpty { return lRow }
                return [key, min(lVal, rVal)]
            }
            return rRow
        }

        return [
            "memorization_ayahs": ayahs,
            "memorization_batches": batches,
            "memorization_events": sortRows(eventsWithPreferred),
            "memorization_goals": goals,
            "memorization_meta": meta,
        ]
    }

    private static func mergeKhatma(
        base: ProgressSnapshot,
        local: ProgressSnapshot,
        remote: ProgressSnapshot
    ) -> ProgressSnapshot {
        // Align auto-created offline khatma UUIDs by khatma_number when they do not exist in `base`.
        let alignedLocal = alignNewKhatmaIDs(base: base, local: local, remote: remote)

        let khatmas = threeWayRows(
            base: base["khatmas", default: []],
            local: alignedLocal["khatmas", default: []],
            remote: remote["khatmas", default: []],
            table: "khatmas"
        ) { lRow, rRow in
            let lCompleted = lRow[4] == "completed"
            let rCompleted = rRow[4] == "completed"
            let status = (lCompleted || rCompleted) ? "completed" : (rRow[4] ?? lRow[4] ?? "active")
            let startedAt = min(lRow[2] ?? "", rRow[2] ?? "")
            let completedAt = [lRow[3], rRow[3]].compactMap { $0 }.filter { !$0.isEmpty }.max()
            let percent = max(lRow[5].flatMap(Double.init) ?? 0.0, rRow[5].flatMap(Double.init) ?? 0.0)
            let pctString = status == "completed" ? "100.0" : (lRow[5].flatMap(Double.init) ?? 0.0 >= (rRow[5].flatMap(Double.init) ?? 0.0) ? lRow[5] : rRow[5])
            return [rRow[0], rRow[1], startedAt, completedAt, status, pctString ?? String(percent)]
        }

        let deletions = threeWayRows(
            base: base["reading_deletions", default: []],
            local: alignedLocal["reading_deletions", default: []],
            remote: remote["reading_deletions", default: []],
            table: "reading_deletions"
        ) { lRow, rRow in
            (lRow[5] ?? "") >= (rRow[5] ?? "") ? lRow : rRow
        }

        var readAyahs = threeWayRows(
            base: base["khatma_read_ayahs", default: []],
            local: alignedLocal["khatma_read_ayahs", default: []],
            remote: remote["khatma_read_ayahs", default: []],
            table: "khatma_read_ayahs"
        ) { lRow, rRow in
            (lRow[4] ?? "") >= (rRow[4] ?? "") ? lRow : rRow
        }

        // Apply reading_deletions tombstones to merged read ayahs.
        let khatmaNumberByID = Dictionary(khatmas.compactMap { row -> (String, String)? in
            guard let id = row[0], let num = row[1] else { return nil }
            return (id, num)
        }, uniquingKeysWith: { _, latest in latest })
        var surahDeletions: [[String]: String] = [:]
        var ayahDeletions: [[String]: String] = [:]
        for row in deletions {
            guard let kind = row[0], let num = row[1], let surah = row[2], let deletedAt = row[5] else { continue }
            if kind == "surah" {
                let k = [num, surah]
                surahDeletions[k] = max(surahDeletions[k] ?? "", deletedAt)
            } else if kind == "ayah", let ayah = row[3] {
                let k = [num, surah, ayah]
                ayahDeletions[k] = max(ayahDeletions[k] ?? "", deletedAt)
            }
        }
        if !surahDeletions.isEmpty || !ayahDeletions.isEmpty {
            readAyahs = readAyahs.filter { row in
                guard let kid = row[0], let num = khatmaNumberByID[kid],
                      let surah = row[1], let ayah = row[2] else { return true }
                let readAt = row[4] ?? ""
                if let deleted = surahDeletions[[num, surah]], deleted >= readAt { return false }
                if let deleted = ayahDeletions[[num, surah, ayah]], deleted >= readAt { return false }
                return true
            }
        }

        let legacy = threeWayRows(
            base: base["reading_days_legacy", default: []],
            local: alignedLocal["reading_days_legacy", default: []],
            remote: remote["reading_days_legacy", default: []],
            table: "reading_days_legacy"
        ) { lRow, rRow in
            [
                lRow[0],
                String(max(lRow[1].flatMap(Int.init) ?? 0, rRow[1].flatMap(Int.init) ?? 0)),
                String(max(lRow[2].flatMap(Int.init) ?? 0, rRow[2].flatMap(Int.init) ?? 0)),
                String(max(lRow[3].flatMap(Int.init) ?? 0, rRow[3].flatMap(Int.init) ?? 0)),
                max(lRow[4] ?? "", rRow[4] ?? ""),
            ]
        }

        let events = threeWayRows(
            base: base["reading_activity_events", default: []],
            local: alignedLocal["reading_activity_events", default: []],
            remote: remote["reading_activity_events", default: []],
            table: "reading_activity_events"
        ) { _, rRow in rRow }

        // Recompute reading_days deterministically from legacy + activity events for any event/legacy-backed day,
        // while preserving 3-way merged standalone reading_days rows (used in minimal synthetic snapshots).
        let legacyByDate = Dictionary(legacy.compactMap { row -> (String, [String?])? in
            guard let date = row[0] else { return nil }
            return (date, row)
        }, uniquingKeysWith: { _, latest in latest })
        var eventsByDate: [String: [[String?]]] = [:]
        for event in events {
            guard let date = event[1] else { continue }
            eventsByDate[date, default: []].append(event)
        }
        let derivedDates = Set(legacyByDate.keys).union(eventsByDate.keys)
        var readingDays = threeWayRows(
            base: base["reading_days", default: []],
            local: alignedLocal["reading_days", default: []],
            remote: remote["reading_days", default: []],
            table: "reading_days"
        ) { lRow, rRow in
            [
                lRow[0],
                String(max(lRow[1].flatMap(Int.init) ?? 0, rRow[1].flatMap(Int.init) ?? 0)),
                String(max(lRow[2].flatMap(Int.init) ?? 0, rRow[2].flatMap(Int.init) ?? 0)),
                String(max(lRow[3].flatMap(Int.init) ?? 0, rRow[3].flatMap(Int.init) ?? 0)),
                max(lRow[4] ?? "", rRow[4] ?? ""),
            ]
        }
        func intCol(_ row: [String?]?, _ index: Int) -> Int {
            guard let row, index < row.count, let str = row[index] else { return 0 }
            return Int(str) ?? 0
        }
        var daysMap = keyed(readingDays, table: "reading_days")
        for date in derivedDates {
            let leg = legacyByDate[date]
            let evs = eventsByDate[date] ?? []
            let totalAyahs = intCol(leg, 1) + evs.reduce(0) { $0 + intCol($1, 2) }
            let totalPages = intCol(leg, 2) + evs.reduce(0) { $0 + intCol($1, 3) }
            let totalSeconds = intCol(leg, 3) + evs.reduce(0) { $0 + intCol($1, 4) }
            let lastAt = ([leg?[4] ?? ""] + evs.map { $0[5] ?? "" }).max() ?? ""
            if totalAyahs <= 0 && totalPages <= 0 && totalSeconds <= 0 {
                daysMap.removeValue(forKey: [date])
            } else {
                daysMap[[date]] = [date, String(totalAyahs), String(totalPages), String(totalSeconds), lastAt]
            }
        }
        // Drop days whose only events/legacy were all deleted and no non-derived source existed.
        let baseOrSourceDerived = Set(base["reading_days_legacy", default: []].compactMap { $0[0] })
            .union(base["reading_activity_events", default: []].compactMap { $0[1] })
            .union(alignedLocal["reading_days_legacy", default: []].compactMap { $0[0] })
            .union(alignedLocal["reading_activity_events", default: []].compactMap { $0[1] })
            .union(remote["reading_days_legacy", default: []].compactMap { $0[0] })
            .union(remote["reading_activity_events", default: []].compactMap { $0[1] })
        for date in baseOrSourceDerived where !derivedDates.contains(date) {
            daysMap.removeValue(forKey: [date])
        }
        readingDays = sortRows(Array(daysMap.values))

        return [
            "khatmas": khatmas,
            "khatma_read_ayahs": readAyahs,
            "reading_days": readingDays,
            "reading_days_legacy": legacy,
            "reading_activity_events": events,
            "reading_deletions": deletions,
        ]
    }

    private static func alignNewKhatmaIDs(
        base: ProgressSnapshot,
        local: ProgressSnapshot,
        remote: ProgressSnapshot
    ) -> ProgressSnapshot {
        let baseIDs = Set(base["khatmas", default: []].compactMap { $0[0] })
        let remoteByNumber = Dictionary(remote["khatmas", default: []].compactMap { row -> (String, String)? in
            guard let num = row[1], let id = row[0] else { return nil }
            return (num, id)
        }, uniquingKeysWith: { first, _ in first })
        var remap: [String: String] = [:]
        for row in local["khatmas", default: []] {
            guard let localID = row[0], let num = row[1],
                  !baseIDs.contains(localID),
                  let remoteID = remoteByNumber[num],
                  remoteID != localID,
                  !baseIDs.contains(remoteID) else { continue }
            remap[localID] = remoteID
        }
        guard !remap.isEmpty else { return local }
        var copy = local
        copy["khatmas"] = sortRows(local["khatmas", default: []].map { row in
            guard let id = row[0], let mapped = remap[id] else { return row }
            var r = row; r[0] = mapped; return r
        })
        copy["khatma_read_ayahs"] = sortRows(local["khatma_read_ayahs", default: []].map { row in
            guard let id = row[0], let mapped = remap[id] else { return row }
            var r = row; r[0] = mapped; return r
        })
        return copy
    }
}
