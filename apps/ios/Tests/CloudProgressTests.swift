import Foundation
import XCTest
@testable import Mutshabehat

final class CloudProgressTests: XCTestCase {
    func testKhatmaSnapshotPreservesActivityAndAcceptsWholeSecondDates() throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let db = QuranReadingDatabase(url: directory.appending(path: "reading.sqlite"))
        let timestamp = "2026-11-24T02:00:00Z"
        var snapshot = try db.cloudSnapshot()
        snapshot["khatmas"] = [["android-khatma", "1", timestamp, nil, "active", "0.0"]]
        snapshot["khatma_read_ayahs"] = [["android-khatma", "1", "1", "1", timestamp]]
        _ = try db.cloudSnapshot(replacing: snapshot)

        let khatma = db.getOrCreateActiveKhatma()
        XCTAssertEqual(khatma.startedAt, ISO8601DateFormatter().date(from: timestamp))
        XCTAssertEqual(db.readAyahsCount(khatmaId: khatma.id), 1)
    }

    /// An older database has `last_read_at` before `seconds_read` in reading_days; the exchange must not depend on it.
    func testCaptureAndReplaceUseColumnNamesNotPositions() throws {
        let directory = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: directory) }
        let db = QuranReadingDatabase(url: directory.appending(path: "reading.sqlite"))
        var snapshot = try db.cloudSnapshot()
        // Canonical order: date, ayahs, pages, seconds, last_read_at.
        snapshot["reading_days"] = [["2026-10-02", "518", "81", "30", "2026-10-02T11:35:39.192Z"]]
        _ = try db.cloudSnapshot(replacing: snapshot)
        XCTAssertEqual(try db.cloudSnapshot()["reading_days"], snapshot["reading_days"])
        XCTAssertEqual(ProgressDataset.columns["reading_days"], ["date_string", "ayahs_read", "pages_read", "seconds_read", "last_read_at"])
        XCTAssertThrowsError(try db.cloudSnapshot(replacing: snapshot.merging(["reading_days": [["2026-10-02", "1"]]]) { $1 }),
                             "a row with the wrong number of values must be rejected")
    }

    func testInvalidImportPreservesProgressAndDeviceIdentity() throws {
        let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).sqlite")
        defer { try? FileManager.default.removeItem(at: file) }
        let db = MemorizationDatabase(url: file)
        let device = db.deviceID
        var existing = try db.cloudSnapshot()
        existing["memorization_goals"] = [["goal-1", "{}"]]
        XCTAssertEqual(try db.cloudSnapshot(replacing: existing), existing)

        var invalid = existing
        invalid["memorization_meta"] = [["device_id", "other-device"]]
        XCTAssertThrowsError(try db.cloudSnapshot(replacing: invalid))
        XCTAssertEqual(try db.cloudSnapshot(), existing)
        XCTAssertEqual(db.deviceID, device)
    }

    func testIncrementalSQLiteApplyChangesPreservesAndUpdatesRows() throws {
        let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).sqlite")
        defer { try? FileManager.default.removeItem(at: file) }
        let db = QuranReadingDatabase(url: file)
        let khatma = db.getOrCreateActiveKhatma()
        _ = db.recordReadAyahs(khatmaId: khatma.id, items: [(1, 1, 1), (1, 2, 1), (1, 3, 1)])
        let initial = try db.cloudSnapshot()

        var updated = initial
        updated["khatma_read_ayahs"] = [
            [khatma.id, "1", "1", "1", "2026-12-02T10:00:00Z"],
            [khatma.id, "1", "4", "1", "2026-12-02T10:05:00Z"],
        ]
        updated["reading_deletions"] = [["ayah", String(khatma.khatmaNumber), "1", "2", "1", "2026-12-02T10:05:00Z"]]
        let applied = try db.cloudSnapshot(replacing: updated, current: initial)
        XCTAssertEqual(applied, updated)
    }

    func testIncrementalSQLiteApplyChangesNeverTriggersCascadeDeleteWhenUpdatingKhatmaRows() throws {
        let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).sqlite")
        defer { try? FileManager.default.removeItem(at: file) }
        let db = QuranReadingDatabase(url: file)
        let khatma = db.getOrCreateActiveKhatma()
        _ = db.recordReadAyahs(khatmaId: khatma.id, items: [(1, 1, 1), (1, 2, 1), (1, 3, 1), (1, 4, 1)])
        let initial = try db.cloudSnapshot()

        // Android sends "0" instead of "0.0" for percent_complete; incremental update to khatmas must update in-place
        // without firing ON DELETE CASCADE on khatma_read_ayahs.
        var target = initial
        target["khatmas"] = initial["khatmas"]?.map { row in
            var copy = row
            copy[5] = "0"
            return copy
        }
        let after = try db.cloudSnapshot(replacing: target, current: initial)
        XCTAssertEqual(after["khatma_read_ayahs"]?.count, 4)
        XCTAssertEqual(after["khatma_read_ayahs"], initial["khatma_read_ayahs"])
    }

    func testIncrementalSQLiteApplyChangesPreservesMemorizationEventsWhenUpdatingBatch() throws {
        let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID().uuidString).sqlite")
        defer { try? FileManager.default.removeItem(at: file) }
        let db = MemorizationDatabase(url: file)
        var initial = try db.cloudSnapshot()
        initial["memorization_batches"] = [["batch-1", "100", "update", "الفاتحة", "{}", "2", "ios", "1", "2", nil, nil]]
        initial["memorization_events"] = [
            ["1", "batch-1", "1", "1", "100", nil, "2", nil, "3", nil, "{}"],
            ["2", "batch-1", "1", "2", "100", nil, "2", nil, "3", nil, "{}"],
        ]
        _ = try db.cloudSnapshot(replacing: initial)

        var target = initial
        target["memorization_batches"] = [["batch-1", "100", "update", "الفاتحة (معدّل)", "{}", "2", "ios", "1", "2", nil, nil]]
        let after = try db.cloudSnapshot(replacing: target, current: initial)
        XCTAssertEqual(after["memorization_events"]?.count, 2)
        XCTAssertEqual(after["memorization_batches"]?.first?[3], "الفاتحة (معدّل)")
    }

    func testThreeWayMergeForMemorizationDeduplicatesEventIDsAndKeepsNewerAyah() throws {
        let base = ProgressDataset.memorization.emptySnapshot()
        var local = base
        local["memorization_ayahs"] = [
            ["1", "1", "2", "3", "0", nil, "100", "100", "200", "1", "1", "1", "0", "100"],
            ["1", "2", "1", "1", "1", nil, "100", nil, nil, "0", "0", "0", "0", "100"],
        ]
        local["memorization_batches"] = [
            ["batch-local", "100", "update", "الفاتحة", "{}", "2", "ios", "1", "2", nil, nil],
        ]
        local["memorization_events"] = [
            ["1", "batch-local", "1", "1", "100", nil, "2", nil, "3", nil, "{}"],
        ]
        local["memorization_meta"] = [["milestones_seen", "surah:1"]]

        var remote = base
        remote["memorization_ayahs"] = [
            ["1", "1", "3", "4", "0", "50", "200", "200", "400", "2", "2", "2", "0", "200"],
            ["2", "1", "2", "3", "0", nil, "150", "150", "300", "1", "1", "1", "0", "150"],
        ]
        remote["memorization_batches"] = [
            ["batch-remote", "200", "update", "البقرة", "{}", "2", "android", "1", "2", nil, nil],
        ]
        remote["memorization_events"] = [
            ["1", "batch-remote", "2", "1", "150", nil, "2", nil, "3", nil, "{}"],
        ]
        remote["memorization_meta"] = [["milestones_seen", "percent:10"], ["quran_completed_at", "2026-12-02T08:00:00Z"]]

        let merged = try ProgressDataset.memorization.merge(base: base, local: local, remote: remote)
        let ayahs = merged["memorization_ayahs"] ?? []
        XCTAssertEqual(ayahs.count, 3)
        // Ayah 1:1 takes remote (updated_at 200 > 100).
        XCTAssertEqual(ayahs.first(where: { $0[0] == "1" && $0[1] == "1" })?[2], "3")
        // Ayah 1:2 preserved from local; 2:1 preserved from remote.
        XCTAssertNotNil(ayahs.first(where: { $0[0] == "1" && $0[1] == "2" }))
        XCTAssertNotNil(ayahs.first(where: { $0[0] == "2" && $0[1] == "1" }))

        // Events have unique SQLite AUTOINCREMENT IDs despite both devices starting at id = 1.
        let eventIDs = (merged["memorization_events"] ?? []).compactMap { $0[0] }
        XCTAssertEqual(eventIDs.count, 2)
        XCTAssertEqual(Set(eventIDs).count, 2)
        XCTAssertEqual(merged["memorization_meta"], [
            ["milestones_seen", "percent:10,surah:1"],
            ["quran_completed_at", "2026-12-02T08:00:00Z"],
        ])
    }

    func testThreeWayKhatmaMergeAlignsInitialUUIDsAndPropagatesDeletions() throws {
        let base = ProgressDataset.khatma.emptySnapshot()
        var local = base
        local["khatmas"] = [["local-khatma", "1", "2026-12-01T00:00:00Z", nil, "active", "0.0"]]
        local["khatma_read_ayahs"] = [
            ["local-khatma", "1", "1", "1", "2026-12-02T09:00:00Z"],
            ["local-khatma", "1", "2", "1", "2026-12-02T09:00:00Z"],
        ]
        var remote = base
        remote["khatmas"] = [["remote-khatma", "1", "2026-12-01T00:00:00Z", nil, "active", "0.0"]]
        remote["khatma_read_ayahs"] = [
            ["remote-khatma", "1", "3", "1", "2026-12-02T09:01:00Z"],
        ]
        remote["reading_deletions"] = [
            ["ayah", "1", "1", "2", "1", "2026-12-02T09:05:00Z"],
        ]

        let merged = try ProgressDataset.khatma.merge(base: base, local: local, remote: remote)
        XCTAssertEqual(merged["khatmas"]?.count, 1)
        XCTAssertEqual(merged["khatmas"]?.first?[0], "remote-khatma")
        let readKeys = (merged["khatma_read_ayahs"] ?? []).map { "\($0[0] ?? ""):\($0[1] ?? ""):\($0[2] ?? "")" }
        // Ayah 1:2 was deleted remotely after local read_at -> removed; 1:1 and 1:3 unified under remote-khatma.
        XCTAssertEqual(readKeys, ["remote-khatma:1:1", "remote-khatma:1:3"])
    }

    @MainActor
    func testFirebaseDeltaSyncWritesAndReadsOnlyDifferences() async throws {
        var docs: [String: [String: Any]] = [:]
        var getPaths: [String] = []
        var counter = 0

        let client = try FirebaseProgress(uid: "user-123") { url, method, body in
            let path = url.absoluteString
                .replacingOccurrences(of: "https://firestore.googleapis.com/v1/projects/qiraat-mobile-sync/databases/(default)/documents", with: "")
                .split(separator: "?").first.map(String.init) ?? ""
            if method == "GET" {
                getPaths.append(path)
                guard let stored = docs[path] else {
                    let err = try JSONSerialization.data(withJSONObject: ["error": ["status": "NOT_FOUND"]])
                    return (404, err)
                }
                return (200, try JSONSerialization.data(withJSONObject: stored))
            }
            if method == "PATCH" {
                let obj = try JSONSerialization.jsonObject(with: body ?? Data()) as! [String: Any]
                let current = docs[path]
                let query = url.query ?? ""
                if query.contains("currentDocument.exists=false"), current != nil {
                    return (409, try JSONSerialization.data(withJSONObject: ["error": ["status": "ALREADY_EXISTS"]]))
                }
                counter += 1
                var next = obj
                next["updateTime"] = "t-\(counter)"
                docs[path] = next
                return (200, try JSONSerialization.data(withJSONObject: next))
            }
            if method == "POST", path.hasSuffix(":commit") {
                let root = try JSONSerialization.jsonObject(with: body ?? Data()) as! [String: Any]
                let writes = root["writes"] as? [[String: Any]] ?? []
                var writeResults: [[String: Any]] = []
                for w in writes {
                    if let del = w["delete"] as? String {
                        let rel = del.replacingOccurrences(of: "projects/qiraat-mobile-sync/databases/(default)/documents", with: "")
                        docs.removeValue(forKey: rel)
                        writeResults.append([:])
                        continue
                    }
                    let update = w["update"] as! [String: Any]
                    let fullName = update["name"] as! String
                    let rel = fullName.replacingOccurrences(of: "projects/qiraat-mobile-sync/databases/(default)/documents", with: "")
                    var existing = docs[rel]
                    if let cond = w["currentDocument"] as? [String: Any] {
                        if (cond["exists"] as? Bool) == false && existing != nil {
                            return (409, try JSONSerialization.data(withJSONObject: ["error": ["status": "ALREADY_EXISTS"]]))
                        }
                        if let expectedTime = cond["updateTime"] as? String, (existing?["updateTime"] as? String) != expectedTime {
                            return (409, try JSONSerialization.data(withJSONObject: ["error": ["status": "FAILED_PRECONDITION"]]))
                        }
                    }
                    counter += 1
                    let fields = update["fields"] as! [String: Any]
                    if let mask = (w["updateMask"] as? [String: Any])?["fieldPaths"] as? [String] {
                        var mergedFields = (existing?["fields"] as? [String: Any]) ?? [:]
                        for key in mask {
                            if let v = fields[key] { mergedFields[key] = v }
                        }
                        existing = ["name": fullName, "fields": mergedFields, "updateTime": "t-\(counter)"]
                    } else {
                        existing = ["name": fullName, "fields": fields, "updateTime": "t-\(counter)"]
                    }
                    docs[rel] = existing
                    writeResults.append(["updateTime": "t-\(counter)"])
                }
                return (200, try JSONSerialization.data(withJSONObject: ["writeResults": writeResults]))
            }
            return (500, Data())
        }

        // Write large baseline goal + 1 batch -> stored as compressed delta/checkpoint rev 1.
        var snap1 = ProgressDataset.memorization.emptySnapshot()
        snap1["memorization_goals"] = [["goal-1", String(repeating: "أ", count: 5000)]]
        let w1 = try await client.write(.memorization, snapshot: snap1, previousSnapshot: ProgressDataset.memorization.emptySnapshot(), revision: 0)
        XCTAssertEqual(w1.revision, 1)
        XCTAssertTrue(w1.usedV2)

        // Write a tiny 1-ayah update -> writes only deltas/2 (no chunk writes!).
        var snap2 = snap1
        snap2["memorization_ayahs"] = [["1", "1", "2", "3", "0", nil, "100", "100", "200", "1", "1", "1", "0", "100"]]
        let w2 = try await client.write(.memorization, snapshot: snap2, previousSnapshot: snap1, cachedEnvelope: w1.envelope, revision: 1)
        XCTAssertEqual(w2.revision, 2)
        XCTAssertNotNil(docs["/users/user-123/progress/memorization/deltas/2"])
        XCTAssertNil(docs["/users/user-123/progress/memorization/uploads"])

        // Receiving device at rev 1 reads ONLY manifest + deltas/2 (never downloads goal-1 again!).
        getPaths.removeAll()
        let readRes = try await client.read(.memorization, known: 1, knownSnapshot: snap1)
        XCTAssertEqual(readRes.revision, 2)
        XCTAssertFalse(readRes.unchanged)
        XCTAssertEqual(readRes.snapshot, snap2)
        XCTAssertEqual(getPaths, [
            "/users/user-123/progress/memorization",
            "/users/user-123/progress/memorization/deltas/2",
        ])

        // Meta document reflects memorizationRev == 2 in 1 single read.
        let meta = try await client.readMeta()
        XCTAssertEqual(meta?[.memorization], 2)

        // Push 19 more incremental deltas (reaches compaction threshold 20 at rev 21): clears old deltas & compacts into chunk.
        var prevSnap = snap2
        var curEnv = w2.envelope
        var curRev = w2.revision
        for idx in 1...19 {
            var nextSnap = prevSnap
            var existingAyahs = nextSnap["memorization_ayahs"] ?? []
            existingAyahs.append(["1", String(idx + 1), "2", "3", "0", nil, "100", "100", "200", "1", "1", "1", "0", String(100 + idx)])
            nextSnap["memorization_ayahs"] = existingAyahs
            let out = try await client.write(.memorization, snapshot: nextSnap, previousSnapshot: prevSnap, cachedEnvelope: curEnv, revision: curRev)
            curRev = out.revision
            curEnv = out.envelope
            prevSnap = nextSnap
        }
        XCTAssertEqual(curRev, 21)
        XCTAssertEqual(curEnv?.manifest.baseRevision, 21)
        XCTAssertEqual(curEnv?.manifest.deltaCount, 0)
        XCTAssertFalse(docs.keys.contains(where: { $0.contains("/deltas/") }))
        XCTAssertTrue(docs.keys.contains(where: { $0.contains("/chunks/") }))

        // Lagging device at rev 5 (< baseRevision 21) catches up from checkpoint cleanly.
        let caughtUp = try await client.read(.memorization, known: 5, knownSnapshot: nil)
        XCTAssertEqual(caughtUp.revision, 21)
        XCTAssertEqual(caughtUp.snapshot, prevSnap)
    }

    @MainActor
    func testFirebaseUploadCutOffBeforeItsCommitDoesNotBlockLaterUploads() async throws {
        let server = MemoryFirestore()
        let client = try FirebaseProgress(uid: "user-123", send: server.handle)
        func read(_ ayahs: Int) -> ProgressSnapshot {
            var value = ProgressDataset.khatma.emptySnapshot()
            value["khatmas"] = [["k-1", "1", "2026-12-01T00:00:00Z", nil, "active", "0.0"]]
            value["khatma_read_ayahs"] = (1...ayahs).map { ["k-1", "1", String($0), "1", "2026-12-02T00:00:00Z"] }
            return value
        }
        let first = try await client.write(.khatma, snapshot: read(1), revision: 0)

        // The delta for revision 2 is stored, then the connection drops before the manifest is committed.
        server.failManifestCommits = true
        do {
            _ = try await client.write(.khatma, snapshot: read(2), previousSnapshot: read(1),
                                       cachedEnvelope: first.envelope, revision: 1)
            XCTFail("the interrupted upload must fail")
        } catch {}
        server.failManifestCommits = false
        XCTAssertTrue(server.docs.keys.contains { $0.hasSuffix("/deltas/2") })

        // The person keeps reading, so the next upload differs from the one left behind.
        let second = try await client.write(.khatma, snapshot: read(3), previousSnapshot: read(1),
                                            cachedEnvelope: first.envelope, revision: 1)
        XCTAssertEqual(second.revision, 2)
        let fresh = try await client.read(.khatma, known: 0)
        XCTAssertEqual(fresh.snapshot, read(3))
        XCTAssertFalse(server.docs.keys.contains { $0.hasSuffix("/deltas/2") })

        // And syncing carries on with small deltas afterwards.
        let third = try await client.write(.khatma, snapshot: read(4), previousSnapshot: read(3),
                                           cachedEnvelope: second.envelope, revision: 2)
        XCTAssertEqual(third.revision, 3)
        let followed = try await client.read(.khatma, known: 2, knownSnapshot: read(3))
        XCTAssertEqual(followed.snapshot, read(4))
    }

    @MainActor
    func testFirebaseCheckpointRemovesOldChunksAndDeltasBeyondOneBatch() async throws {
        let server = MemoryFirestore()
        let client = try FirebaseProgress(uid: "user-123", send: server.handle)
        let base = "/users/user-123/progress/khatma"
        let upload = String(repeating: "a", count: 32)
        // A 32-chunk checkpoint at revision 1 plus deltas 2...20 is 51 documents, over one batch of 50.
        for index in 0..<32 { server.docs["\(base)/uploads/\(upload)/chunks/\(String(format: "%02d", index))"] = [:] }
        for revision in 2...20 { server.docs["\(base)/deltas/\(revision)"] = [:] }
        let old = FirebaseProgressManifest(
            schemaVersion: 2, dataset: "khatma", revision: 20, baseRevision: 1, uploadId: upload, chunkCount: 32,
            byteCount: 32 * FirebaseProgressManifest.chunkSize, sha256: String(repeating: "b", count: 64), deltaCount: 19
        )
        _ = try await client.write(.khatma, snapshot: ProgressDataset.khatma.emptySnapshot(),
                                   cachedEnvelope: FirebaseManifestEnvelope(manifest: old, updateTime: nil), revision: 20)
        XCTAssertFalse(server.docs.keys.contains { $0.contains("/deltas/") || $0.contains(upload) })
    }

    @MainActor
    func testFirebaseFallsBackToV1WhenV2RulesReturnPermissionDenied() async throws {
        var docs: [String: [String: Any]] = [:]
        var counter = 0
        let client = try FirebaseProgress(uid: "user-v1") { url, method, body in
            let path = url.absoluteString
                .replacingOccurrences(of: "https://firestore.googleapis.com/v1/projects/qiraat-mobile-sync/databases/(default)/documents", with: "")
                .split(separator: "?").first.map(String.init) ?? ""
            if method == "GET" {
                if path.hasSuffix("/meta") {
                    return (403, try JSONSerialization.data(withJSONObject: ["error": ["status": "PERMISSION_DENIED"]]))
                }
                guard let stored = docs[path] else {
                    return (404, try JSONSerialization.data(withJSONObject: ["error": ["status": "NOT_FOUND"]]))
                }
                return (200, try JSONSerialization.data(withJSONObject: stored))
            }
            if method == "PATCH" {
                counter += 1
                var next = try JSONSerialization.jsonObject(with: body ?? Data()) as! [String: Any]
                next["updateTime"] = "t-\(counter)"
                docs[path] = next
                return (200, try JSONSerialization.data(withJSONObject: next))
            }
            if method == "POST", path.hasSuffix(":commit") {
                return (403, try JSONSerialization.data(withJSONObject: ["error": ["status": "PERMISSION_DENIED"]]))
            }
            return (500, Data())
        }

        var snap = ProgressDataset.memorization.emptySnapshot()
        snap["memorization_goals"] = [["g1", "note"]]
        let out = try await client.write(.memorization, snapshot: snap, previousSnapshot: ProgressDataset.memorization.emptySnapshot(), revision: 0)
        XCTAssertFalse(out.usedV2)
        XCTAssertEqual(out.revision, 1)
        XCTAssertTrue(docs.keys.contains(where: { $0.contains("/chunks/") }))
        let roundtrip = try await client.read(.memorization, known: 0)
        XCTAssertEqual(roundtrip.revision, 1)
        XCTAssertEqual(roundtrip.snapshot, snap)
    }

    func testCanonicalKhatmaFingerprintMatchesAndroidAndAcceptsLegacyHashes() throws {
        var snap = ProgressDataset.khatma.emptySnapshot()
        snap["khatmas"] = [["id/1", "1", "2026-12-03T10:00:00Z", nil, "active", "0.0"]]
        snap["reading_deletions"] = [
            ["bookmark:page", "0", "101", "2", "600", "2026-11-10T15:53:38Z"],
            ["surah", "3", "49", "0", "0", "2026-10-17T01:04:47Z"],
        ]
        XCTAssertEqual(
            try ProgressDataset.fingerprint(snap),
            "eb62623a5c862336f82a8171833477f467a7fe6ebdacb911ca18ca6eef4092b1"
        )
        XCTAssertTrue(ProgressDataset.khatma.hashMatches(snap, expected: "eb62623a5c862336f82a8171833477f467a7fe6ebdacb911ca18ca6eef4092b1"))
        XCTAssertTrue(ProgressDataset.khatma.hashMatches(
            snap,
            expected: ProgressDataset.canonicalFingerprint(snap, sortedKeys: true, escapeSlash: true)
        ))
    }
}

/// A minimal in-memory Firestore that honours create-only writes and `updateTime` preconditions.
@MainActor
private final class MemoryFirestore {
    var docs: [String: [String: Any]] = [:]
    /// Simulates losing the connection after the delta is stored and before the manifest is committed.
    var failManifestCommits = false
    private var counter = 0
    private let root = "projects/qiraat-mobile-sync/databases/(default)/documents"

    func handle(_ url: URL, _ method: String, _ body: Data?) async throws -> (Int, Data) {
        let path = url.absoluteString.replacingOccurrences(of: "https://firestore.googleapis.com/v1/\(root)", with: "")
            .split(separator: "?").first.map(String.init) ?? ""
        if method == "GET" {
            guard let stored = docs[path] else { return try reply(404, ["error": ["status": "NOT_FOUND"]]) }
            return try reply(200, stored)
        }
        let object = try XCTUnwrap(JSONSerialization.jsonObject(with: body ?? Data()) as? [String: Any])
        if method == "PATCH" {
            if (url.query ?? "").contains("currentDocument.exists=false"), docs[path] != nil {
                return try reply(409, ["error": ["status": "ALREADY_EXISTS"]])
            }
            docs[path] = object.merging(["updateTime": nextTime()]) { $1 }
            return try reply(200, object)
        }
        let writes = object["writes"] as? [[String: Any]] ?? []
        if failManifestCommits, writes.contains(where: { $0["updateMask"] != nil }) { throw URLError(.networkConnectionLost) }
        var results: [[String: Any]] = []
        for write in writes {
            if let name = write["delete"] as? String {
                docs[name.replacingOccurrences(of: root, with: "")] = nil
                results.append([:])
                continue
            }
            let update = try XCTUnwrap(write["update"] as? [String: Any])
            let name = try XCTUnwrap(update["name"] as? String).replacingOccurrences(of: root, with: "")
            let condition = write["currentDocument"] as? [String: Any]
            if condition?["exists"] as? Bool == false, docs[name] != nil {
                return try reply(409, ["error": ["status": "ALREADY_EXISTS"]])
            }
            if let expected = condition?["updateTime"] as? String, docs[name]?["updateTime"] as? String != expected {
                return try reply(400, ["error": ["status": "FAILED_PRECONDITION"]])
            }
            let time = nextTime()
            let kept = write["updateMask"] == nil ? [:] : docs[name]?["fields"] as? [String: Any] ?? [:]
            let fields = kept.merging(update["fields"] as? [String: Any] ?? [:]) { $1 }
            docs[name] = ["fields": fields, "updateTime": time]
            results.append(["updateTime": time])
        }
        return try reply(200, ["writeResults": results])
    }

    private func nextTime() -> String {
        counter += 1
        return "t-\(counter)"
    }

    private func reply(_ status: Int, _ value: [String: Any]) throws -> (Int, Data) {
        (status, try JSONSerialization.data(withJSONObject: value))
    }
}
