import Foundation
import MushafCore
import XCTest
@testable import Mutshabehat

@MainActor
final class CloudSyncOffMainTests: XCTestCase {
    private let origin = URL(string: "https://cloud-sync-off-main.example.test")!

    func testReadingUploadWritesGoldenBaselineAndSnapshotCache() async throws {
        let harness = try makeHarness()
        defer { cleanUp(harness) }
        seedReadingDatabase(harness.library.readingDatabase)

        await harness.account.sync(library: harness.library, dataset: .khatma)

        try assertGoldenFilesAndUpload(for: .khatma, harness: harness)
    }

    func testMemorizationUploadWritesGoldenBaselineAndSnapshotCache() async throws {
        let harness = try makeHarness()
        defer { cleanUp(harness) }
        let store = try XCTUnwrap(harness.library.memorizationStore)
        store.onDataChanged = nil
        try seedMemorizationStore(store)

        await harness.account.sync(library: harness.library, dataset: .memorization)

        try assertGoldenFilesAndUpload(for: .memorization, harness: harness)
    }

    func testHeavyReadingSyncKeepsMainActorLatencyBelowEightyMilliseconds() async throws {
        let harness = try makeHarness()
        defer { cleanUp(harness) }
        seedHeavyReadingDatabase(harness.library.readingDatabase, library: harness.library)
        let sampler = MainQueueLatencySampler(interval: 0.010)

        sampler.start()
        await harness.account.sync(library: harness.library, dataset: .khatma)
        let maximumLatency = sampler.stop()

        XCTAssertNil(harness.account.error)
        XCTAssertGreaterThan(sampler.sampleCount, 2)
        XCTAssertLessThan(maximumLatency, 0.080, "main actor stalled for \(maximumLatency * 1_000) ms")
    }

    /// Another device pushed a change: the download and apply must not stall the screen.
    func testPullingARemoteChangeKeepsMainActorResponsive() async throws {
        try await assertResponsiveSecondSync(editLocally: false)
    }

    /// Both devices changed: the three-way merge, apply and upload must not stall the screen.
    func testMergingConcurrentChangesKeepsMainActorResponsive() async throws {
        try await assertResponsiveSecondSync(editLocally: true)
    }

    private func assertResponsiveSecondSync(editLocally: Bool) async throws {
        let harness = try makeHarness()
        defer { cleanUp(harness) }
        let database = harness.library.readingDatabase
        seedHeavyReadingDatabase(database, library: harness.library)
        await harness.account.sync(library: harness.library, dataset: .khatma)
        var remote = try XCTUnwrap(CloudSyncOffMainServer.uploads(for: .khatma).last?.snapshot)
        remote["reading_days_legacy", default: []].append(["2001-01-01", "1", "1", "30", "2001-01-01T00:00:00Z"])
        CloudSyncOffMainServer.setRemote(remote, revision: 2, for: .khatma)
        let eventsBefore = try database.cloudSnapshot()["reading_activity_events", default: []].count
        if editLocally {
            let khatma = database.getOrCreateActiveKhatma()
            XCTAssertNotNil(database.recordReading(khatmaId: khatma.id, items: [(surah: 114, ayah: 6, page: 604)],
                                                   at: Date(), pagesCount: 1, seconds: 30, activityAyahs: { _ in 1 }))
        }
        let sampler = MainQueueLatencySampler(interval: 0.010)

        sampler.start()
        await harness.account.sync(library: harness.library, dataset: .khatma)
        let maximumLatency = sampler.stop()

        XCTAssertNil(harness.account.error)
        let after = try database.cloudSnapshot()
        XCTAssertTrue(after["reading_days_legacy", default: []].contains { $0[0] == "2001-01-01" },
                      "the other device's day must arrive")
        XCTAssertEqual(after["reading_activity_events", default: []].count, eventsBefore + (editLocally ? 1 : 0),
                       "this device's reading must not be lost")
        XCTAssertLessThan(maximumLatency, 0.080, "main actor stalled for \(maximumLatency * 1_000) ms")
    }

    /// Reading recorded after the sync captured the database must never be overwritten by the cloud copy.
    func testApplyingACloudSnapshotRefusesWhenTheDeviceChangedMeanwhile() throws {
        let harness = try makeHarness()
        defer { cleanUp(harness) }
        let database = harness.library.readingDatabase
        seedReadingDatabase(database)
        let captured = try database.cloudSnapshot()
        var incoming = captured
        incoming["reading_days_legacy", default: []].append(["2001-01-01", "1", "1", "30", "2001-01-01T00:00:00Z"])
        let khatma = database.getOrCreateActiveKhatma()
        XCTAssertNotNil(database.recordReading(khatmaId: khatma.id, items: [(surah: 112, ayah: 3, page: 604)],
                                               at: Date(), pagesCount: 1, seconds: 30, activityAyahs: { $0 }))
        let afterReading = try database.cloudSnapshot()

        XCTAssertThrowsError(try database.applyCloudSnapshot(incoming, expecting: captured) { nil })
        XCTAssertEqual(try database.cloudSnapshot(), afterReading)
    }

    func testWriteDuringBackgroundCaptureIsIncludedOrUploadedByTheNextSync() async throws {
        let harness = try makeHarness()
        defer { cleanUp(harness) }
        seedHeavyReadingDatabase(harness.library.readingDatabase, library: harness.library)

        let firstSync = Task { @MainActor in
            await harness.account.sync(library: harness.library, dataset: .khatma)
        }
        try await Task.sleep(for: .milliseconds(10))
        XCTAssertTrue(harness.account.busy, "the main actor must be able to write while detached capture is still running")
        let khatma = harness.library.readingDatabase.getOrCreateActiveKhatma()
        XCTAssertEqual(
            harness.library.readingDatabase.recordReading(
                khatmaId: khatma.id,
                items: [(surah: 112, ayah: 1, page: 604)],
                at: Date().addingTimeInterval(60),
                pagesCount: 1,
                seconds: 30,
                activityAyahs: { $0 }
            ),
            1
        )
        await firstSync.value

        let current = try harness.library.readingDatabase.cloudSnapshot()
        let fingerprintAfterWrite = try ProgressDataset.fingerprint(current)
        let firstBaseline = try baseline(for: .khatma, in: harness.directory)
        if firstBaseline.fingerprint == fingerprintAfterWrite {
            XCTAssertEqual(CloudSyncOffMainServer.uploads(for: .khatma).last?.snapshot, current,
                           "a write captured by the first sync must be in its upload")
        } else {
            let uploadsBeforeNextSync = CloudSyncOffMainServer.uploads(for: .khatma).count
            await harness.account.sync(library: harness.library, dataset: .khatma)
            XCTAssertEqual(CloudSyncOffMainServer.uploads(for: .khatma).count, uploadsBeforeNextSync + 1)
            XCTAssertEqual(try baseline(for: .khatma, in: harness.directory).fingerprint, fingerprintAfterWrite)
            XCTAssertEqual(CloudSyncOffMainServer.uploads(for: .khatma).last?.snapshot, current)
        }
    }

    func testWriteDuringUploadIsUploadedByTheNextSyncEvenWhenCloudIsUnchanged() async throws {
        let harness = try makeHarness()
        defer { cleanUp(harness) }
        seedReadingDatabase(harness.library.readingDatabase)
        CloudSyncOffMainServer.setPutResponseDelay(0.3)

        let firstSync = Task { @MainActor in
            await harness.account.sync(library: harness.library, dataset: .khatma)
        }
        try await waitUntil { CloudSyncOffMainServer.uploads(for: .khatma).count == 1 }

        let khatma = harness.library.readingDatabase.getOrCreateActiveKhatma()
        XCTAssertEqual(
            harness.library.readingDatabase.recordReading(
                khatmaId: khatma.id,
                items: [(surah: 112, ayah: 2, page: 604)],
                at: Date().addingTimeInterval(120),
                pagesCount: 1,
                seconds: 45,
                activityAyahs: { $0 }
            ),
            1
        )
        await firstSync.value
        CloudSyncOffMainServer.setPutResponseDelay(0)

        let afterWrite = try harness.library.readingDatabase.cloudSnapshot()
        XCTAssertNotEqual(CloudSyncOffMainServer.uploads(for: .khatma).last?.snapshot, afterWrite)
        let uploadsBeforeNextSync = CloudSyncOffMainServer.uploads(for: .khatma).count

        await harness.account.sync(library: harness.library, dataset: .khatma)

        XCTAssertNil(harness.account.error)
        XCTAssertEqual(CloudSyncOffMainServer.uploads(for: .khatma).count, uploadsBeforeNextSync + 1)
        XCTAssertEqual(CloudSyncOffMainServer.uploads(for: .khatma).last?.snapshot, afterWrite)
    }

    private struct Harness {
        let account: CloudAccount
        let library: MushafLibrary
        let directory: URL
    }

    private struct BaselineFile: Decodable {
        let revision: Int
        let fingerprint: String
    }

    private func makeHarness() throws -> Harness {
        CloudSyncOffMainServer.reset()
        let configuration = CloudConfiguration(origin: origin, issuer: origin, clientID: "off-main-tests")
        let account = CloudAccount(configuration: configuration, persistKeychain: false)
        let sessionConfiguration = URLSessionConfiguration.ephemeral
        sessionConfiguration.protocolClasses = [CloudSyncOffMainServer.self]
        account.apiSession = URLSession(configuration: sessionConfiguration)
        account.seedSessionForTesting(
            accountID: UUID().uuidString,
            accessToken: "test-access-token",
            refreshToken: nil,
            expiry: Date().addingTimeInterval(3_600)
        )
        let directory = try XCTUnwrap(account.directory)
        let library = try MushafLibrary(cloudAccount: account)
        return Harness(account: account, library: library, directory: directory)
    }

    private func cleanUp(_ harness: Harness) {
        harness.account.signOut()
        try? FileManager.default.removeItem(at: harness.directory)
        CloudSyncOffMainServer.reset()
    }

    private func assertGoldenFilesAndUpload(for dataset: ProgressDataset, harness: Harness) throws {
        XCTAssertNil(harness.account.error)
        let expected: ProgressSnapshot
        switch dataset {
        case .khatma:
            expected = try harness.library.readingDatabase.cloudSnapshot()
        case .memorization:
            expected = try XCTUnwrap(harness.library.memorizationStore).database.cloudSnapshot()
        }
        let expectedFingerprint = try ProgressDataset.fingerprint(expected)
        XCTAssertEqual(try baseline(for: dataset, in: harness.directory).fingerprint, expectedFingerprint)

        let cacheURL = harness.directory.appending(path: "\(dataset.rawValue)-snapshot.bin")
        let cachedData = try WireCompression.decompress(Data(contentsOf: cacheURL))
        XCTAssertEqual(try JSONDecoder().decode(ProgressSnapshot.self, from: cachedData), expected)
        XCTAssertEqual(CloudSyncOffMainServer.uploads(for: dataset).map(\.snapshot), [expected])
    }

    private func baseline(for dataset: ProgressDataset, in directory: URL) throws -> BaselineFile {
        let url = directory.appending(path: "\(dataset.rawValue)-baseline.json")
        return try JSONDecoder().decode(BaselineFile.self, from: Data(contentsOf: url))
    }

    private func waitUntil(timeout: Duration = .seconds(2), condition: () -> Bool) async throws {
        let clock = ContinuousClock()
        let deadline = clock.now.advanced(by: timeout)
        while !condition() {
            guard clock.now < deadline else {
                XCTFail("timed out waiting for the cloud request")
                return
            }
            try await Task.sleep(for: .milliseconds(5))
        }
    }

    private func seedReadingDatabase(_ database: QuranReadingDatabase) {
        let first = database.getOrCreateActiveKhatma()
        let start = Date(epochMilliseconds: 1_799_539_200_000)
        let firstItems = [
            (surah: 1, ayah: 1, page: 1),
            (surah: 2, ayah: 255, page: 42),
            (surah: 18, ayah: 10, page: 294),
            (surah: 36, ayah: 12, page: 440),
            (surah: 55, ayah: 13, page: 531),
            (surah: 112, ayah: 1, page: 604),
        ]
        XCTAssertEqual(database.recordReading(khatmaId: first.id, items: firstItems, at: start,
                                              pagesCount: 6, seconds: 754, activityAyahs: { $0 }), firstItems.count)
        XCTAssertNotNil(database.completeActiveKhatma(khatmaId: first.id))
        let second = database.getOrCreateActiveKhatma()
        XCTAssertEqual(database.recordReading(
            khatmaId: second.id,
            items: [(surah: 3, ayah: 7, page: 50), (surah: 12, ayah: 4, page: 235)],
            at: start.addingTimeInterval(86_400), pagesCount: 2, seconds: 1_205, activityAyahs: { $0 }
        ), 2)
        XCTAssertNotNil(database.addBookmark(type: .ayah, surah: 2, ayah: 255, page: 42, note: "Ayat al-Kursi"))
        let deleted = database.addBookmark(type: .page, surah: 36, ayah: 12, page: 440, note: "delete me")
        if let deleted { database.removeBookmark(id: deleted.id) }
        _ = database.recalculateStreaks(asOf: start.addingTimeInterval(86_400))
    }

    private func seedMemorizationStore(_ store: MemorizationStore) throws {
        _ = try store.update(.ayahRange(surah: 1, from: 1, to: 2), label: "mastered", status: .mastered)
        _ = try store.update(.ayahRange(surah: 2, from: 1, to: 3), label: "learning",
                             status: .memorizedWithErrors, learning: true)
        _ = try store.review(.ayahRange(surah: 1, from: 1, to: 2), label: "review", result: .good)
        try store.addGoal(.ayatPerDay(5))
        try store.addGoal(.completeSurah(1))
        store.database.setMeta("milestones_seen", "first_ayah,ten_ayahs")
    }

    private func seedHeavyReadingDatabase(_ database: QuranReadingDatabase, library: MushafLibrary) {
        let allItems: [(surah: Int, ayah: Int, page: Int)] = library.surahs.flatMap { surah in
            (1...surah.ayahCount).map { ayah in
                (surah: surah.number, ayah: ayah,
                 page: library.page(of: AyahKey(surah: surah.number, ayah: ayah)) ?? 1)
            }
        }
        var khatma = database.getOrCreateActiveKhatma()
        var cursor = 0
        let start = Date().addingTimeInterval(-730 * 86_400)
        for day in 0..<730 {
            for session in 0..<3 {
                let end = min(cursor + 9, allItems.count)
                let chunk = Array(allItems[cursor..<end])
                _ = database.recordReading(
                    khatmaId: khatma.id,
                    items: chunk,
                    at: start.addingTimeInterval(Double(day * 86_400 + session * 3_600)),
                    pagesCount: 1,
                    seconds: 120,
                    activityAyahs: { $0 }
                )
                cursor = end
                if cursor >= allItems.count {
                    _ = database.completeActiveKhatma(khatmaId: khatma.id)
                    khatma = database.getOrCreateActiveKhatma()
                    cursor = 0
                }
            }
        }
    }
}

private final class CloudSyncOffMainServer: URLProtocol {
    struct Upload: Equatable {
        let revision: Int
        let snapshot: ProgressSnapshot
    }

    private struct Remote: Codable {
        let revision: Int
        let snapshot: ProgressSnapshot?
        var unchanged: Bool? = nil
    }

    private static let lock = NSLock()
    nonisolated(unsafe) private static var recordedUploads: [ProgressDataset: [Upload]] = [:]
    nonisolated(unsafe) private static var revisions: [ProgressDataset: Int] = [:]
    nonisolated(unsafe) private static var snapshots: [ProgressDataset: ProgressSnapshot] = [:]
    nonisolated(unsafe) private static var putResponseDelay: TimeInterval = 0

    static func uploads(for dataset: ProgressDataset) -> [Upload] {
        lock.withLock { recordedUploads[dataset] ?? [] }
    }

    static func reset() {
        lock.withLock {
            recordedUploads = [:]
            revisions = [:]
            snapshots = [:]
            putResponseDelay = 0
        }
    }

    static func setRemote(_ snapshot: ProgressSnapshot, revision: Int, for dataset: ProgressDataset) {
        lock.withLock {
            snapshots[dataset] = snapshot
            revisions[dataset] = revision
        }
    }

    static func setPutResponseDelay(_ delay: TimeInterval) {
        lock.withLock { putResponseDelay = delay }
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let url = request.url,
              let dataset = url.pathComponents.last.flatMap(ProgressDataset.init(rawValue:)) else {
            finish(status: 404, data: Data())
            return
        }
        if request.httpMethod == "PUT", let body = Self.body(of: request),
           let upload = try? JSONDecoder().decode(Remote.self, from: body), let snapshot = upload.snapshot {
            let (revision, delay) = Self.lock.withLock {
                Self.recordedUploads[dataset, default: []].append(Upload(revision: upload.revision, snapshot: snapshot))
                let revision = (Self.revisions[dataset] ?? 0) + 1
                Self.revisions[dataset] = revision
                Self.snapshots[dataset] = snapshot
                return (revision, Self.putResponseDelay)
            }
            let data = try! JSONEncoder().encode(Remote(revision: revision, snapshot: nil))
            if delay > 0 { Thread.sleep(forTimeInterval: delay) }
            finish(status: 200, data: data)
        } else {
            let known = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems?
                .first(where: { $0.name == "known" })?.value.flatMap(Int.init)
            let remote = Self.lock.withLock {
                let revision = Self.revisions[dataset] ?? 0
                if known == revision {
                    return Remote(revision: revision, snapshot: nil, unchanged: true)
                }
                return Remote(revision: revision, snapshot: Self.snapshots[dataset])
            }
            let data = if remote.unchanged == true {
                Data("{\"revision\":\(remote.revision),\"snapshot\":null,\"unchanged\":true}".utf8)
            } else {
                try! JSONEncoder().encode(remote)
            }
            finish(status: 200, data: data)
        }
    }

    override func stopLoading() {}

    /// URLSession hands a protocol the body as a stream, not `httpBody`.
    private static func body(of request: URLRequest) -> Data? {
        if let body = request.httpBody { return body }
        guard let stream = request.httpBodyStream else { return nil }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 64 * 1024)
        while stream.hasBytesAvailable {
            let count = stream.read(&buffer, maxLength: buffer.count)
            guard count > 0 else { break }
            data.append(buffer, count: count)
        }
        return data
    }

    private func finish(status: Int, data: Data) {
        let response = HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: "HTTP/1.1",
                                       headerFields: ["Content-Type": "application/json"])!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }
}

private final class MainQueueLatencySampler: @unchecked Sendable {
    private let lock = NSLock()
    private let interval: TimeInterval
    private var running = false
    private var latencies: [TimeInterval] = []
    private let finished = DispatchSemaphore(value: 0)

    init(interval: TimeInterval) {
        self.interval = interval
    }

    var sampleCount: Int { lock.withLock { latencies.count } }

    func start() {
        lock.withLock { running = true }
        DispatchQueue.global(qos: .userInitiated).async { [self] in
            while lock.withLock({ running }) {
                let sentAt = ProcessInfo.processInfo.systemUptime
                DispatchQueue.main.async { [self] in
                    let latency = ProcessInfo.processInfo.systemUptime - sentAt
                    lock.withLock { latencies.append(latency) }
                }
                Thread.sleep(forTimeInterval: interval)
            }
            finished.signal()
        }
    }

    func stop() -> TimeInterval {
        lock.withLock { running = false }
        _ = finished.wait(timeout: .now() + 1)
        return lock.withLock { latencies.max() ?? 0 }
    }
}
