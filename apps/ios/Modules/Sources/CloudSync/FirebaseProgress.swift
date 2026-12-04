import AppFoundation
import CryptoKit
import Foundation

public struct FirebaseProgressManifest: Codable, Equatable, Sendable {
    public static let chunkSize = 512 * 1024
    public static let maxChunks = 32
    public static let maxDeltaBytes = 768 * 1024
    public static let compactionThreshold = 20

    public let schemaVersion: Int
    public let dataset: String
    public let revision: Int
    public let baseRevision: Int
    public let uploadId: String
    public let chunkCount: Int
    public let byteCount: Int
    public let sha256: String
    public let deltaCount: Int

    public init(
        schemaVersion: Int,
        dataset: String,
        revision: Int,
        baseRevision: Int = 0,
        uploadId: String,
        chunkCount: Int,
        byteCount: Int,
        sha256: String,
        deltaCount: Int = 0
    ) {
        self.schemaVersion = schemaVersion
        self.dataset = dataset
        self.revision = revision
        self.baseRevision = schemaVersion == 1 ? revision : baseRevision
        self.uploadId = uploadId
        self.chunkCount = chunkCount
        self.byteCount = byteCount
        self.sha256 = sha256
        self.deltaCount = schemaVersion == 1 ? 0 : deltaCount
    }

    public static func hash(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    public var isValid: Bool {
        let validRev = (1...Int(Int32.max)).contains(revision)
        guard validRev else { return false }
        if schemaVersion == 1 {
            return validCheckpointFields && chunkCount >= 1
        }
        guard schemaVersion == 2,
              (0...revision).contains(baseRevision),
              deltaCount == revision - baseRevision,
              (0...30).contains(deltaCount) else {
            return false
        }
        if baseRevision == 0 {
            return uploadId.isEmpty && sha256.isEmpty && chunkCount == 0 && byteCount == 0
        }
        return validCheckpointFields && chunkCount >= 1
    }

    private var validCheckpointFields: Bool {
        (1...Self.maxChunks).contains(chunkCount)
            && byteCount > (chunkCount - 1) * Self.chunkSize
            && byteCount <= chunkCount * Self.chunkSize
            && uploadId.utf8.count == 32 && sha256.utf8.count == 64
            && uploadId.allSatisfy { "0123456789abcdef".contains($0) }
            && sha256.allSatisfy { "0123456789abcdef".contains($0) }
    }
}

public struct FirebaseManifestEnvelope: Equatable, Sendable {
    public let manifest: FirebaseProgressManifest
    public let updateTime: String?

    public init(manifest: FirebaseProgressManifest, updateTime: String?) {
        self.manifest = manifest
        self.updateTime = updateTime
    }
}

public struct FirebaseReadResult: Equatable, Sendable {
    public let revision: Int
    public let snapshot: ProgressSnapshot?
    public let unchanged: Bool
    public let envelope: FirebaseManifestEnvelope?

    public init(revision: Int, snapshot: ProgressSnapshot?, unchanged: Bool, envelope: FirebaseManifestEnvelope?) {
        self.revision = revision
        self.snapshot = snapshot
        self.unchanged = unchanged
        self.envelope = envelope
    }
}

public struct FirebaseWriteResult: Equatable, Sendable {
    public let revision: Int
    public let envelope: FirebaseManifestEnvelope?
    public let usedV2: Bool

    public init(revision: Int, envelope: FirebaseManifestEnvelope?, usedV2: Bool) {
        self.revision = revision
        self.envelope = envelope
        self.usedV2 = usedV2
    }
}

public struct FirebaseProgress: Sendable {
    public typealias Send = @Sendable (URL, String, Data?) async throws -> (Int, Data)
    private struct RulesFallbackError: Error {}

    private static let rootPath = "projects/qiraat-mobile-sync/databases/(default)/documents"
    private static let apiBase = URL(string: "https://firestore.googleapis.com/v1")!

    private struct Value: Codable {
        var stringValue: String? = nil
        var integerValue: String? = nil
        var bytesValue: String? = nil

        init(text: String) { stringValue = text }
        init(number: Int) { integerValue = String(number) }
        init(bytes: Data) { bytesValue = bytes.base64EncodedString() }
    }

    private struct Document: Codable {
        var name: String? = nil
        let fields: [String: Value]
        var updateTime: String? = nil

        func manifest(for dataset: ProgressDataset) throws -> FirebaseProgressManifest {
            guard let schema = fields["schemaVersion"]?.integerValue.flatMap(Int.init),
                  fields["dataset"]?.stringValue == dataset.rawValue,
                  let revision = fields["revision"]?.integerValue.flatMap(Int.init),
                  let uploadId = fields["uploadId"]?.stringValue,
                  let count = fields["chunkCount"]?.integerValue.flatMap(Int.init),
                  let size = fields["byteCount"]?.integerValue.flatMap(Int.init),
                  let hash = fields["sha256"]?.stringValue else {
                throw CloudError.invalidData
            }
            let manifest: FirebaseProgressManifest
            if schema == 1 {
                guard fields.count == 7 else { throw CloudError.invalidData }
                manifest = FirebaseProgressManifest(
                    schemaVersion: 1, dataset: dataset.rawValue, revision: revision,
                    uploadId: uploadId, chunkCount: count, byteCount: size, sha256: hash
                )
            } else if schema == 2 {
                guard fields.count == 9,
                      let baseRevision = fields["baseRevision"]?.integerValue.flatMap(Int.init),
                      let deltaCount = fields["deltaCount"]?.integerValue.flatMap(Int.init) else {
                    throw CloudError.invalidData
                }
                manifest = FirebaseProgressManifest(
                    schemaVersion: 2, dataset: dataset.rawValue, revision: revision,
                    baseRevision: baseRevision, uploadId: uploadId, chunkCount: count,
                    byteCount: size, sha256: hash, deltaCount: deltaCount
                )
            } else {
                throw CloudError.invalidData
            }
            guard manifest.isValid else { throw CloudError.invalidData }
            return manifest
        }

        func deltaRecord(expectedRevision: Int) throws -> (baseHash: String, targetHash: String, payload: Data) {
            guard fields.count == 6,
                  fields["schemaVersion"]?.integerValue.flatMap(Int.init) == 2,
                  fields["revision"]?.integerValue.flatMap(Int.init) == expectedRevision,
                  fields["parentRevision"]?.integerValue.flatMap(Int.init) == expectedRevision - 1,
                  let baseHash = fields["baseHash"]?.stringValue,
                  let targetHash = fields["targetHash"]?.stringValue,
                  baseHash.utf8.count == 64, targetHash.utf8.count == 64,
                  let encoded = fields["payload"]?.bytesValue,
                  let payload = Data(base64Encoded: encoded), !payload.isEmpty else {
                throw CloudError.invalidData
            }
            return (baseHash, targetHash, payload)
        }
    }

    private let uid: String
    private let base: URL
    private let ownerRelativePath: String
    private let send: Send

    public init(uid: String, send: @escaping Send) throws {
        guard !uid.isEmpty, uid.utf8.count <= 128,
              uid.utf8.allSatisfy({ (48...57).contains($0) || (65...90).contains($0) || (97...122).contains($0) || $0 == 45 || $0 == 95 }),
              !uid.hasPrefix("__") || !uid.hasSuffix("__"),
              let url = URL(string: "https://firestore.googleapis.com/v1/\(Self.rootPath)/users") else {
            throw CloudError.invalidData
        }
        self.uid = uid
        self.ownerRelativePath = "users/\(uid)/progress"
        self.base = url.appending(path: uid).appending(path: "progress")
        self.send = send
    }

    /// Reads the shared 1-doc summary (`users/{uid}/progress/meta`) to check revisions for all datasets in 1 read.
    /// Returns nil when `meta` does not exist yet or is disallowed by older Firestore rules.
    public func readMeta() async throws -> [ProgressDataset: Int]? {
        let metaURL = base.appending(path: "meta")
        let (status, data) = try await send(metaURL, "GET", nil)
        if status == 404 || status == 403 { return nil }
        guard status == 200 else { try fail(status, data) }
        guard let doc = try? JSONDecoder().decode(Document.self, from: data),
              doc.fields["schemaVersion"]?.integerValue.flatMap(Int.init) == 2 else {
            return nil
        }
        let khatmaRev = doc.fields["khatmaRev"]?.integerValue.flatMap(Int.init) ?? 0
        let memRev = doc.fields["memorizationRev"]?.integerValue.flatMap(Int.init) ?? 0
        return [.khatma: khatmaRev, .memorization: memRev]
    }

    public func read(_ dataset: ProgressDataset, known: Int, knownSnapshot: ProgressSnapshot? = nil) async throws -> FirebaseReadResult {
        let url = base.appending(path: dataset.rawValue)
        guard let document = try await readDocument(url) else {
            return FirebaseReadResult(revision: 0, snapshot: nil, unchanged: false, envelope: nil)
        }
        let manifest = try document.manifest(for: dataset)
        let envelope = FirebaseManifestEnvelope(manifest: manifest, updateTime: document.updateTime)
        if manifest.revision == known {
            return FirebaseReadResult(revision: known, snapshot: nil, unchanged: true, envelope: envelope)
        }

        // Fast delta path: apply only missing incremental deltas onto our local cached snapshot.
        if manifest.schemaVersion == 2,
           let knownSnapshot,
           known > 0,
           known >= manifest.baseRevision,
           known < manifest.revision,
           let incremental = try await tryReadDeltaChain(
               dataset: dataset, url: url, fromRevision: known, toRevision: manifest.revision, initial: knownSnapshot
           ) {
            return FirebaseReadResult(revision: manifest.revision, snapshot: incremental, unchanged: false, envelope: envelope)
        }

        // Full base checkpoint + trailing deltas path.
        var snapshot: ProgressSnapshot
        if manifest.schemaVersion == 1 || manifest.baseRevision > 0 {
            var data = Data()
            for index in 0..<manifest.chunkCount {
                let location = chunkURL(url, manifest.uploadId, index)
                let length = min(FirebaseProgressManifest.chunkSize, manifest.byteCount - data.count)
                guard let chunk = try await readDocument(location), chunk.fields.count == 1,
                      let encoded = chunk.fields["payload"]?.bytesValue,
                      let bytes = Data(base64Encoded: encoded), bytes.count == length else {
                    throw CloudError.invalidData
                }
                data.append(bytes)
            }
            guard FirebaseProgressManifest.hash(data) == manifest.sha256 else { throw CloudError.invalidData }
            let rawJSON = try WireCompression.decompress(data)
            snapshot = try JSONDecoder().decode(ProgressSnapshot.self, from: rawJSON)
            try dataset.validate(snapshot)
        } else {
            snapshot = dataset.emptySnapshot()
        }

        if manifest.schemaVersion == 2 && manifest.revision > manifest.baseRevision {
            guard let finalSnapshot = try await tryReadDeltaChain(
                dataset: dataset, url: url, fromRevision: manifest.baseRevision, toRevision: manifest.revision, initial: snapshot
            ) else {
                // Re-read once in case a concurrent compaction occurred between manifest read and delta read.
                throw CloudError.changed
            }
            snapshot = finalSnapshot
        }

        return FirebaseReadResult(revision: manifest.revision, snapshot: snapshot, unchanged: false, envelope: envelope)
    }

    private func tryReadDeltaChain(
        dataset: ProgressDataset,
        url: URL,
        fromRevision: Int,
        toRevision: Int,
        initial: ProgressSnapshot
    ) async throws -> ProgressSnapshot? {
        var current = initial
        let decoder = JSONDecoder()
        for rev in (fromRevision + 1)...toRevision {
            let deltaLocation = deltaURL(url, rev)
            guard let doc = try await readDocument(deltaLocation) else {
                return nil
            }
            let record = try doc.deltaRecord(expectedRevision: rev)
            guard dataset.hashMatches(current, expected: record.baseHash) else {
                return nil
            }
            let jsonData = try WireCompression.decompress(record.payload)
            let delta = try decoder.decode(ProgressDelta.self, from: jsonData)
            let next = try dataset.applying(delta, to: current)
            guard dataset.hashMatches(next, expected: record.targetHash) else {
                return nil
            }
            current = next
        }
        return current
    }

    public func write(
        _ dataset: ProgressDataset,
        snapshot: ProgressSnapshot,
        previousSnapshot: ProgressSnapshot? = nil,
        cachedEnvelope: FirebaseManifestEnvelope? = nil,
        revision: Int,
        allowV2: Bool = true
    ) async throws -> FirebaseWriteResult {
        guard (0..<Int(Int32.max)).contains(revision) else { throw CloudError.changed }
        try dataset.validate(snapshot)

        let url = base.appending(path: dataset.rawValue)
        let existingDoc: Document?
        let existingManifest: FirebaseProgressManifest?
        let updateTime: String?
        if let cached = cachedEnvelope, cached.manifest.revision == revision {
            existingDoc = nil
            existingManifest = cached.manifest
            updateTime = cached.updateTime
        } else {
            existingDoc = try await readDocument(url)
            existingManifest = try existingDoc?.manifest(for: dataset)
            updateTime = existingDoc?.updateTime
            guard (existingManifest?.revision ?? 0) == revision else { throw CloudError.changed }
        }

        if allowV2 && (existingManifest == nil || existingManifest?.schemaVersion == 2) {
            do {
                return try await writeV2(
                    dataset: dataset,
                    url: url,
                    snapshot: snapshot,
                    previousSnapshot: previousSnapshot,
                    existingManifest: existingManifest,
                    existingUpdateTime: updateTime,
                    revision: revision
                )
            } catch is RulesFallbackError {
                // Deployed Firestore rules may still only allow v1; fall back cleanly to v1.
            }
        } else if allowV2 && existingManifest?.schemaVersion == 1 {
            do {
                return try await writeV2Checkpoint(
                    dataset: dataset,
                    url: url,
                    snapshot: snapshot,
                    existingManifest: existingManifest,
                    existingUpdateTime: updateTime,
                    revision: revision
                )
            } catch is RulesFallbackError {
                // Fall back to v1 if Firestore rules have not been updated to v2 yet.
            }
        }

        let v1Rev = try await writeV1(
            dataset: dataset,
            url: url,
            snapshot: snapshot,
            existingUpdateTime: updateTime,
            revision: revision
        )
        return FirebaseWriteResult(revision: v1Rev, envelope: nil, usedV2: false)
    }

    private func writeV2(
        dataset: ProgressDataset,
        url: URL,
        snapshot: ProgressSnapshot,
        previousSnapshot: ProgressSnapshot?,
        existingManifest: FirebaseProgressManifest?,
        existingUpdateTime: String?,
        revision: Int
    ) async throws -> FirebaseWriteResult {
        let baseForDelta = previousSnapshot ?? (revision == 0 ? dataset.emptySnapshot() : nil)
        let deltaCount = existingManifest?.deltaCount ?? 0

        if let baseForDelta, deltaCount < FirebaseProgressManifest.compactionThreshold {
            let delta = try dataset.diff(from: baseForDelta, to: snapshot)
            let encoder = JSONEncoder()
            encoder.outputFormatting = [.sortedKeys]
            let deltaJSON = try encoder.encode(delta)
            let compressedDelta = WireCompression.compress(deltaJSON)

            if compressedDelta.count <= FirebaseProgressManifest.chunkSize {
                let next = revision + 1
                let baseHash = try ProgressDataset.fingerprint(baseForDelta)
                let targetHash = try ProgressDataset.fingerprint(snapshot)

                try await stageDeltaDocument(
                    dataset: dataset, url: url, revision: next,
                    baseHash: baseHash, targetHash: targetHash, payload: compressedDelta
                )

                let baseRevision = existingManifest?.baseRevision ?? 0
                let newManifest = FirebaseProgressManifest(
                    schemaVersion: 2,
                    dataset: dataset.rawValue,
                    revision: next,
                    baseRevision: baseRevision,
                    uploadId: existingManifest?.uploadId ?? "",
                    chunkCount: existingManifest?.chunkCount ?? 0,
                    byteCount: existingManifest?.byteCount ?? 0,
                    sha256: existingManifest?.sha256 ?? "",
                    deltaCount: deltaCount + 1
                )
                let committedUpdateTime = try await commitManifestV2(
                    dataset: dataset,
                    newManifest: newManifest,
                    existingUpdateTime: existingUpdateTime,
                    expectedOldRevision: revision
                )
                let env = FirebaseManifestEnvelope(manifest: newManifest, updateTime: committedUpdateTime)
                return FirebaseWriteResult(revision: next, envelope: env, usedV2: true)
            }
        }

        return try await writeV2Checkpoint(
            dataset: dataset,
            url: url,
            snapshot: snapshot,
            existingManifest: existingManifest,
            existingUpdateTime: existingUpdateTime,
            revision: revision
        )
    }

    private func writeV2Checkpoint(
        dataset: ProgressDataset,
        url: URL,
        snapshot: ProgressSnapshot,
        existingManifest: FirebaseProgressManifest?,
        existingUpdateTime: String?,
        revision: Int
    ) async throws -> FirebaseWriteResult {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        let rawBytes = try encoder.encode(snapshot)
        let bytes = WireCompression.compress(rawBytes)
        let size = FirebaseProgressManifest.chunkSize
        guard !bytes.isEmpty, bytes.count <= size * FirebaseProgressManifest.maxChunks else { throw CloudError.invalidData }
        let hash = FirebaseProgressManifest.hash(bytes)
        let next = revision + 1
        let upload = String(FirebaseProgressManifest.hash(Data("qiraat-native-v2:\(dataset.rawValue):\(next):\(hash)".utf8)).prefix(32))
        let count = (bytes.count + size - 1) / size

        try await stageChunks(url: url, uploadId: upload, bytes: bytes, checkRulesFallback: true)

        let newManifest = FirebaseProgressManifest(
            schemaVersion: 2,
            dataset: dataset.rawValue,
            revision: next,
            baseRevision: next,
            uploadId: upload,
            chunkCount: count,
            byteCount: bytes.count,
            sha256: hash,
            deltaCount: 0
        )
        let committedUpdateTime = try await commitManifestV2(
            dataset: dataset,
            newManifest: newManifest,
            existingUpdateTime: existingUpdateTime,
            expectedOldRevision: revision
        )

        // Best-effort cleanup of superseded checkpoint chunks and compacted deltas to keep storage small.
        if let old = existingManifest {
            await cleanupOldArtifacts(dataset: dataset, oldManifest: old, upToRevision: revision)
        }

        let env = FirebaseManifestEnvelope(manifest: newManifest, updateTime: committedUpdateTime)
        return FirebaseWriteResult(revision: next, envelope: env, usedV2: true)
    }

    private func writeV1(
        dataset: ProgressDataset,
        url: URL,
        snapshot: ProgressSnapshot,
        existingUpdateTime: String?,
        revision: Int
    ) async throws -> Int {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        let bytes = try encoder.encode(snapshot)
        let size = FirebaseProgressManifest.chunkSize
        guard !bytes.isEmpty, bytes.count <= size * FirebaseProgressManifest.maxChunks else { throw CloudError.invalidData }
        let hash = FirebaseProgressManifest.hash(bytes)
        let next = revision + 1
        let upload = String(FirebaseProgressManifest.hash(Data("qiraat-native-v1:\(dataset.rawValue):\(next):\(hash)".utf8)).prefix(32))
        let count = (bytes.count + size - 1) / size

        try await stageChunks(url: url, uploadId: upload, bytes: bytes, checkRulesFallback: false)

        let condition: URLQueryItem
        if revision > 0, let existingUpdateTime, !existingUpdateTime.isEmpty {
            condition = .init(name: "currentDocument.updateTime", value: existingUpdateTime)
        } else {
            condition = .init(name: "currentDocument.exists", value: "false")
        }
        let manifest = Document(fields: [
            "schemaVersion": Value(number: 1),
            "dataset": Value(text: dataset.rawValue),
            "revision": Value(number: next),
            "uploadId": Value(text: upload),
            "chunkCount": Value(number: count),
            "byteCount": Value(number: bytes.count),
            "sha256": Value(text: hash),
        ])
        let (status, response) = try await send(url.appending(queryItems: [condition]), "PATCH", encoder.encode(manifest))
        if status == 403, let latest = try await readDocument(url),
           try latest.manifest(for: dataset).revision != revision {
            throw CloudError.changed
        }
        guard (200..<300).contains(status) else { try fail(status, response) }
        return next
    }

    private func stageDeltaDocument(
        dataset: ProgressDataset,
        url: URL,
        revision: Int,
        baseHash: String,
        targetHash: String,
        payload: Data
    ) async throws {
        let location = deltaURL(url, revision)
        let create = location.appending(queryItems: [.init(name: "currentDocument.exists", value: "false")])
        let deltaDoc = Document(fields: [
            "schemaVersion": Value(number: 2),
            "revision": Value(number: revision),
            "parentRevision": Value(number: revision - 1),
            "baseHash": Value(text: baseHash),
            "targetHash": Value(text: targetHash),
            "payload": Value(bytes: payload),
        ])
        let (status, response) = try await send(create, "PATCH", JSONEncoder().encode(deltaDoc))
        if (200..<300).contains(status) { return }
        if status == 403 || isConflict(status, response) {
            if let existing = try? await readDocument(location),
               let rec = try? existing.deltaRecord(expectedRevision: revision) {
                if rec.baseHash == baseHash && rec.targetHash == targetHash && rec.payload == payload {
                    return
                }
                throw CloudError.changed
            }
            if status == 403 {
                throw RulesFallbackError()
            }
        }
        try fail(status, response)
    }

    private func stageChunks(url: URL, uploadId: String, bytes: Data, checkRulesFallback: Bool) async throws {
        let size = FirebaseProgressManifest.chunkSize
        let count = (bytes.count + size - 1) / size
        let encoder = JSONEncoder()
        for index in 0..<count {
            let start = index * size
            let payload = bytes.subdata(in: start..<min(start + size, bytes.count))
            let location = chunkURL(url, uploadId, index)
            let create = location.appending(queryItems: [.init(name: "currentDocument.exists", value: "false")])
            let chunk = Document(fields: ["payload": Value(bytes: payload)])
            let (status, response) = try await send(create, "PATCH", encoder.encode(chunk))
            if (200..<300).contains(status) { continue }
            guard status == 403 || isConflict(status, response),
                  let saved = try await readDocument(location),
                  let encoded = saved.fields["payload"]?.bytesValue,
                  Data(base64Encoded: encoded) == payload else {
                if checkRulesFallback && status == 403 { throw RulesFallbackError() }
                try fail(status, response)
            }
        }
    }

    private func commitManifestV2(
        dataset: ProgressDataset,
        newManifest: FirebaseProgressManifest,
        existingUpdateTime: String?,
        expectedOldRevision: Int
    ) async throws -> String? {
        let url = base.appending(path: dataset.rawValue)
        let manifestName = "\(Self.rootPath)/\(ownerRelativePath)/\(dataset.rawValue)"
        let metaName = "\(Self.rootPath)/\(ownerRelativePath)/meta"
        let metaField = dataset == .khatma ? "khatmaRev" : "memorizationRev"

        var conditionDict: [String: Any] = ["exists": false]
        if expectedOldRevision > 0, let existingUpdateTime, !existingUpdateTime.isEmpty {
            conditionDict = ["updateTime": existingUpdateTime]
        }

        let manifestFields: [String: Any] = [
            "schemaVersion": ["integerValue": "2"],
            "dataset": ["stringValue": dataset.rawValue],
            "revision": ["integerValue": String(newManifest.revision)],
            "baseRevision": ["integerValue": String(newManifest.baseRevision)],
            "uploadId": ["stringValue": newManifest.uploadId],
            "chunkCount": ["integerValue": String(newManifest.chunkCount)],
            "byteCount": ["integerValue": String(newManifest.byteCount)],
            "sha256": ["stringValue": newManifest.sha256],
            "deltaCount": ["integerValue": String(newManifest.deltaCount)],
        ]

        let metaFields: [String: Any] = [
            "schemaVersion": ["integerValue": "2"],
            metaField: ["integerValue": String(newManifest.revision)],
        ]

        let commitBody: [String: Any] = [
            "writes": [
                [
                    "update": ["name": manifestName, "fields": manifestFields],
                    "currentDocument": conditionDict,
                ],
                [
                    "update": ["name": metaName, "fields": metaFields],
                    "updateMask": ["fieldPaths": ["schemaVersion", metaField]],
                ],
            ],
        ]

        let commitURL = Self.apiBase.appending(path: "\(Self.rootPath):commit")
        let (status, response) = try await send(commitURL, "POST", JSONSerialization.data(withJSONObject: commitBody))
        if (200..<300).contains(status) {
            if let json = try? JSONSerialization.jsonObject(with: response) as? [String: Any],
               let results = json["writeResults"] as? [[String: Any]],
               let first = results.first,
               let time = first["updateTime"] as? String {
                return time
            }
            return nil
        }

        if status == 403 {
            if let latest = try? await readDocument(url),
               let latestRev = try? latest.manifest(for: dataset).revision,
               latestRev != expectedOldRevision {
                throw CloudError.changed
            }
            throw RulesFallbackError()
        }
        try fail(status, response)
    }

    private func cleanupOldArtifacts(dataset: ProgressDataset, oldManifest: FirebaseProgressManifest, upToRevision: Int) async {
        var deleteNames: [String] = []
        let datasetPath = "\(Self.rootPath)/\(ownerRelativePath)/\(dataset.rawValue)"
        if oldManifest.chunkCount > 0 && !oldManifest.uploadId.isEmpty {
            for index in 0..<oldManifest.chunkCount {
                deleteNames.append("\(datasetPath)/uploads/\(oldManifest.uploadId)/chunks/\(String(format: "%02d", index))")
            }
        }
        let startRev = max(1, oldManifest.baseRevision + 1)
        if startRev <= upToRevision {
            for rev in startRev...upToRevision {
                deleteNames.append("\(datasetPath)/deltas/\(rev)")
            }
        }
        guard !deleteNames.isEmpty else { return }
        let writes = deleteNames.prefix(50).map { ["delete": $0] }
        guard let body = try? JSONSerialization.data(withJSONObject: ["writes": writes]) else { return }
        let commitURL = Self.apiBase.appending(path: "\(Self.rootPath):commit")
        _ = try? await send(commitURL, "POST", body)
    }

    private func chunkURL(_ url: URL, _ upload: String, _ index: Int) -> URL {
        url.appending(path: "uploads/\(upload)/chunks/\(String(format: "%02d", index))")
    }

    private func deltaURL(_ url: URL, _ revision: Int) -> URL {
        url.appending(path: "deltas/\(revision)")
    }

    private func readDocument(_ url: URL) async throws -> Document? {
        let (status, data) = try await send(url, "GET", nil)
        if status == 404, errorStatus(data) == "NOT_FOUND" { return nil }
        guard status == 200 else { try fail(status, data) }
        return try JSONDecoder().decode(Document.self, from: data)
    }

    private func errorStatus(_ data: Data) -> String? {
        struct Failure: Decodable {
            struct Detail: Decodable { let status: String? }
            let error: Detail
        }
        return (try? JSONDecoder().decode(Failure.self, from: data))?.error.status
    }

    private func isConflict(_ status: Int, _ data: Data) -> Bool {
        status == 409 || ["FAILED_PRECONDITION", "ALREADY_EXISTS", "ABORTED"].contains(errorStatus(data) ?? "")
    }

    private func fail(_ status: Int, _ body: Data) throws -> Never {
        if isConflict(status, body) { throw CloudError.changed }
        if status == 401 { throw CloudError.signIn }
        throw CloudError.connection
    }
}
