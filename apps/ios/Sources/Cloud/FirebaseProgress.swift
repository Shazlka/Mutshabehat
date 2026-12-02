import CryptoKit
import Foundation

struct FirebaseProgressManifest: Codable {
    static let chunkSize = 512 * 1024
    static let maxChunks = 32
    let schemaVersion: Int
    let dataset: String
    let revision: Int
    let uploadId: String
    let chunkCount: Int
    let byteCount: Int
    let sha256: String

    static func hash(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    var isValid: Bool {
        schemaVersion == 1 && (1...Int(Int32.max)).contains(revision)
            && (1...Self.maxChunks).contains(chunkCount)
            && byteCount > (chunkCount - 1) * Self.chunkSize && byteCount <= chunkCount * Self.chunkSize
            && uploadId.utf8.count == 32 && sha256.utf8.count == 64
            && uploadId.allSatisfy { "0123456789abcdef".contains($0) }
            && sha256.allSatisfy { "0123456789abcdef".contains($0) }
    }
}

@MainActor
struct FirebaseProgress {
    typealias Send = (URL, String, Data?) async throws -> (Int, Data)

    private struct Value: Codable {
        let stringValue: String?
        let integerValue: String?
        let bytesValue: String?

        init(text: String) { stringValue = text; integerValue = nil; bytesValue = nil }
        init(number: Int) { stringValue = nil; integerValue = String(number); bytesValue = nil }
        init(bytes: Data) { stringValue = nil; integerValue = nil; bytesValue = bytes.base64EncodedString() }
    }

    private struct Document: Codable {
        let fields: [String: Value]
        var updateTime: String? = nil

        func manifest(for dataset: ProgressDataset) throws -> FirebaseProgressManifest {
            guard fields.count == 7,
                  let schema = fields["schemaVersion"]?.integerValue.flatMap(Int.init),
                  fields["dataset"]?.stringValue == dataset.rawValue,
                  let revision = fields["revision"]?.integerValue.flatMap(Int.init),
                  let uploadId = fields["uploadId"]?.stringValue,
                  let count = fields["chunkCount"]?.integerValue.flatMap(Int.init),
                  let size = fields["byteCount"]?.integerValue.flatMap(Int.init),
                  let hash = fields["sha256"]?.stringValue else { throw CloudError.invalidData }
            let value = FirebaseProgressManifest(schemaVersion: schema, dataset: dataset.rawValue, revision: revision,
                                                 uploadId: uploadId, chunkCount: count, byteCount: size, sha256: hash)
            guard value.isValid else { throw CloudError.invalidData }
            return value
        }
    }

    private let base: URL
    private let send: Send

    init(uid: String, send: @escaping Send) throws {
        guard !uid.isEmpty, uid.utf8.count <= 128,
              uid.utf8.allSatisfy({ (48...57).contains($0) || (65...90).contains($0) || (97...122).contains($0) || $0 == 45 || $0 == 95 }),
              !uid.hasPrefix("__") || !uid.hasSuffix("__"),
              let url = URL(string: "https://firestore.googleapis.com/v1/projects/qiraat-mobile-sync/databases/(default)/documents/users") else {
            throw CloudError.invalidData
        }
        base = url.appending(path: uid).appending(path: "progress")
        self.send = send
    }

    func read(_ dataset: ProgressDataset, known: Int) async throws -> (Int, ProgressSnapshot?, Bool) {
        let url = base.appending(path: dataset.rawValue)
        guard let document = try await readDocument(url) else { return (0, nil, false) }
        let manifest = try document.manifest(for: dataset)
        if manifest.revision == known { return (known, nil, true) }
        var data = Data()
        for index in 0..<manifest.chunkCount {
            let location = chunkURL(url, manifest.uploadId, index)
            let length = min(FirebaseProgressManifest.chunkSize, manifest.byteCount - data.count)
            guard let chunk = try await readDocument(location), chunk.fields.count == 1,
                  let encoded = chunk.fields["payload"]?.bytesValue,
                  let bytes = Data(base64Encoded: encoded), bytes.count == length else { throw CloudError.invalidData }
            data.append(bytes)
        }
        guard FirebaseProgressManifest.hash(data) == manifest.sha256 else { throw CloudError.invalidData }
        let snapshot = try JSONDecoder().decode(ProgressSnapshot.self, from: data)
        try validate(dataset, snapshot)
        return (manifest.revision, snapshot, false)
    }

    func write(_ dataset: ProgressDataset, snapshot: ProgressSnapshot, revision: Int) async throws -> Int {
        guard (0..<Int(Int32.max)).contains(revision) else { throw CloudError.changed }
        try validate(dataset, snapshot)
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        let bytes = try encoder.encode(snapshot)
        let size = FirebaseProgressManifest.chunkSize
        guard !bytes.isEmpty, bytes.count <= size * FirebaseProgressManifest.maxChunks else { throw CloudError.invalidData }
        let hash = FirebaseProgressManifest.hash(bytes)
        let next = revision + 1
        let upload = String(FirebaseProgressManifest.hash(Data("qiraat-native-v1:\(dataset.rawValue):\(next):\(hash)".utf8)).prefix(32))
        let count = (bytes.count + size - 1) / size
        let url = base.appending(path: dataset.rawValue)
        let existing = try await readDocument(url)
        let existingManifest = try existing?.manifest(for: dataset)
        guard (existingManifest?.revision ?? 0) == revision else { throw CloudError.changed }

        for index in 0..<count {
            let start = index * size
            let payload = bytes.subdata(in: start..<min(start + size, bytes.count))
            let location = chunkURL(url, upload, index)
            let create = location.appending(queryItems: [.init(name: "currentDocument.exists", value: "false")])
            let chunk = Document(fields: ["payload": Value(bytes: payload)])
            let (status, response) = try await send(create, "PATCH", encoder.encode(chunk))
            if (200..<300).contains(status) { continue }
            guard status == 403 || isConflict(status, response),
                  let saved = try await readDocument(location),
                  let encoded = saved.fields["payload"]?.bytesValue,
                  Data(base64Encoded: encoded) == payload else { try fail(status, response) }
        }

        let condition: URLQueryItem
        if let existing {
            guard let updateTime = existing.updateTime, !updateTime.isEmpty else { throw CloudError.invalidData }
            condition = .init(name: "currentDocument.updateTime", value: updateTime)
        } else {
            condition = .init(name: "currentDocument.exists", value: "false")
        }
        let manifest = Document(fields: [
            "schemaVersion": Value(number: 1), "dataset": Value(text: dataset.rawValue),
            "revision": Value(number: next), "uploadId": Value(text: upload),
            "chunkCount": Value(number: count), "byteCount": Value(number: bytes.count), "sha256": Value(text: hash),
        ])
        let (status, response) = try await send(url.appending(queryItems: [condition]), "PATCH", encoder.encode(manifest))
        if status == 403, let latest = try await readDocument(url),
           try latest.manifest(for: dataset).revision != revision {
            throw CloudError.changed
        }
        guard (200..<300).contains(status) else { try fail(status, response) }
        return next
    }

    private func validate(_ dataset: ProgressDataset, _ snapshot: ProgressSnapshot) throws {
        guard Set(snapshot.keys) == Set(dataset.tables) else { throw CloudError.invalidData }
        for (table, rows) in snapshot {
            guard let columns = ProgressDataset.columns[table] else { throw CloudError.invalidData }
            for row in rows {
                guard row.count == columns.count,
                      row.allSatisfy({ $0.map { $0.utf16.count <= 256 * 1024 && !$0.contains("\0") } ?? true }) else {
                    throw CloudError.invalidData
                }
                if table == "memorization_meta", !["milestones_seen", "quran_completed_at"].contains(row[0] ?? "") {
                    throw CloudError.invalidData
                }
            }
        }
    }

    private func chunkURL(_ url: URL, _ upload: String, _ index: Int) -> URL {
        url.appending(path: "uploads/\(upload)/chunks/\(String(format: "%02d", index))")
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
