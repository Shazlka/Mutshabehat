import CryptoKit
import Foundation
import SQLite3

struct ProgressTableDelta: Codable, Equatable {
    var upserts: [[String?]]
    var deletes: [[String?]]

    var isEmpty: Bool { upserts.isEmpty && deletes.isEmpty }
}

struct ProgressDelta: Codable, Equatable {
    var v: Int = 2
    var tables: [String: ProgressTableDelta]

    var isEmpty: Bool { tables.values.allSatisfy(\.isEmpty) }
}

enum WireCompression {
    static let magic = Data([0x51, 0x5A, 0x44, 0x31]) // "QZD1"
    private static let maxDecompressedBytes = 32 * 1024 * 1024

    static func compress(_ data: Data) -> Data {
        guard data.count > 64,
              let compressed = try? (data as NSData).compressed(using: .zlib) as Data,
              compressed.count + magic.count < data.count else {
            return data
        }
        return magic + compressed
    }

    static func decompress(_ data: Data) throws -> Data {
        guard data.starts(with: magic) else { return data }
        let body = data.dropFirst(magic.count)
        guard let output = try? (body as NSData).decompressed(using: .zlib) as Data,
              output.count <= maxDecompressedBytes else {
            throw CloudError.invalidData
        }
        return output
    }
}

extension ProgressDataset {
    static let primaryKeyColumns: [String: [Int]] = [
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
