import CryptoKit
import Foundation
import SQLite3

typealias ProgressSnapshot = [String: [[String?]]]

enum ProgressDataset: String, CaseIterable {
    case khatma, memorization

    var tables: [String] {
        switch self {
        case .khatma: ["khatmas", "khatma_read_ayahs", "reading_days", "reading_days_legacy",
                       "reading_activity_events", "reading_deletions"]
        case .memorization: ["memorization_ayahs", "memorization_batches", "memorization_events",
                             "memorization_goals", "memorization_meta"]
        }
    }

    var title: String { self == .khatma ? "الختمة" : "الحفظ" }

    /// The columns of every synced table, in the one order the cloud format uses. They are read and written by name,
    /// never with `SELECT *`: a table keeps the column order it was created or migrated with, and that differs between
    /// installs (an older iPhone database has `last_read_at` before `seconds_read` in `reading_days`).
    static let columns: [String: [String]] = [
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

    private static func list(_ table: String) -> String {
        (columns[table] ?? []).map { "\"\($0)\"" }.joined(separator: ", ")
    }

    func hasProgress(_ snapshot: ProgressSnapshot) -> Bool {
        tables.contains { table in
            switch table {
            case "khatmas": snapshot[table, default: []].contains { $0[4] == "completed" }
            case "memorization_meta": !snapshot[table, default: []].isEmpty
            default: !snapshot[table, default: []].isEmpty
            }
        }
    }

    func capture(_ db: OpaquePointer) throws -> ProgressSnapshot {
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

    func replace(_ snapshot: ProgressSnapshot, in db: OpaquePointer) throws {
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

    static func fingerprint(_ snapshot: ProgressSnapshot) throws -> String {
        canonicalFingerprint(snapshot, sortedKeys: true, escapeSlash: false)
    }

    static func canonicalJson(_ snapshot: ProgressSnapshot, sortedKeys: Bool = true, escapeSlash: Bool = false) -> String {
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

    static func canonicalFingerprint(_ snapshot: ProgressSnapshot, sortedKeys: Bool = true, escapeSlash: Bool = false) -> String {
        let json = canonicalJson(snapshot, sortedKeys: sortedKeys, escapeSlash: escapeSlash)
        return SHA256.hash(data: Data(json.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    /// Writes only the rows that changed between `current` and `target` in one SQLite transaction.
    /// Falls back to full table replacement when no prior snapshot exists or when most rows changed.
    func applyChanges(from current: ProgressSnapshot?, to target: ProgressSnapshot, in db: OpaquePointer) throws {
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

fileprivate func captureReadOnlySnapshot(at fileURL: URL, dataset: ProgressDataset) throws -> ProgressSnapshot {
    var connection: OpaquePointer?
    let flags = SQLITE_OPEN_READONLY | SQLITE_OPEN_NOMUTEX
    guard sqlite3_open_v2(fileURL.path, &connection, flags, nil) == SQLITE_OK, let connection else {
        if let connection { sqlite3_close_v2(connection) }
        throw CloudError.invalidData
    }
    defer { sqlite3_close_v2(connection) }

    guard sqlite3_busy_timeout(connection, 2_000) == SQLITE_OK,
          sqlite3_exec(connection, "BEGIN DEFERRED;", nil, nil, nil) == SQLITE_OK else {
        throw CloudError.invalidData
    }
    do {
        let snapshot = try dataset.capture(connection)
        guard sqlite3_exec(connection, "COMMIT;", nil, nil, nil) == SQLITE_OK else {
            throw CloudError.invalidData
        }
        return snapshot
    } catch {
        sqlite3_exec(connection, "ROLLBACK;", nil, nil, nil)
        throw error
    }
}

/// Runs CPU-heavy snapshot work away from the main actor: on a large database each hash, diff or merge takes
/// hundreds of milliseconds, and a sync does several, which froze the screen that started it.
func offMain<T: Sendable>(_ work: @escaping @Sendable () throws -> T) async throws -> T {
    try await Task.detached(priority: .userInitiated, operation: work).value
}

extension QuranReadingDatabase {
    /// Writes `snapshot` only if the database still equals `expected`, checking and writing under one lock so that
    /// reading recorded in the meantime can never be overwritten. `stamp` is read before the lock is released.
    nonisolated func applyCloudSnapshot(_ snapshot: ProgressSnapshot, expecting expected: ProgressSnapshot,
                                        stamp: @Sendable () -> UInt64?) throws -> (ProgressSnapshot, UInt64?) {
        lock.lock()
        defer { lock.unlock() }
        guard let db else { throw CloudError.invalidData }
        guard try ProgressDataset.khatma.capture(db) == expected else { throw CloudError.changed }
        try ProgressDataset.khatma.applyChanges(from: expected, to: snapshot, in: db)
        return (try ProgressDataset.khatma.capture(db), stamp())
    }

    nonisolated func readOnlyCloudSnapshot() throws -> ProgressSnapshot {
        try captureReadOnlySnapshot(at: fileURL, dataset: .khatma)
    }

    func cloudSnapshot(replacing snapshot: ProgressSnapshot? = nil, current: ProgressSnapshot? = nil) throws -> ProgressSnapshot {
        lock.lock()
        defer { lock.unlock() }
        guard let db else { throw CloudError.invalidData }
        if let snapshot {
            if let current {
                try ProgressDataset.khatma.applyChanges(from: current, to: snapshot, in: db)
            } else {
                try ProgressDataset.khatma.replace(snapshot, in: db)
            }
        }
        return try ProgressDataset.khatma.capture(db)
    }
}

extension MemorizationDatabase {
    nonisolated func applyCloudSnapshot(_ snapshot: ProgressSnapshot, expecting expected: ProgressSnapshot,
                                        stamp: @Sendable () -> UInt64?) throws -> (ProgressSnapshot, UInt64?) {
        lock.lock()
        defer { lock.unlock() }
        let db = try writableDatabaseLocked()
        guard try ProgressDataset.memorization.capture(db) == expected else { throw CloudError.changed }
        try ProgressDataset.memorization.applyChanges(from: expected, to: snapshot, in: db)
        return (try ProgressDataset.memorization.capture(db), stamp())
    }

    nonisolated func readOnlyCloudSnapshot() throws -> ProgressSnapshot {
        try captureReadOnlySnapshot(at: fileURL, dataset: .memorization)
    }

    func cloudSnapshot(replacing snapshot: ProgressSnapshot? = nil, current: ProgressSnapshot? = nil) throws -> ProgressSnapshot {
        lock.lock()
        defer { lock.unlock() }
        let db = try writableDatabaseLocked()
        if let snapshot {
            if let current {
                try ProgressDataset.memorization.applyChanges(from: current, to: snapshot, in: db)
            } else {
                try ProgressDataset.memorization.replace(snapshot, in: db)
            }
        }
        return try ProgressDataset.memorization.capture(db)
    }
}
