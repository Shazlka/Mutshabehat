import AppFoundation
import CloudSync
import Foundation
import XCTest

final class CloudSyncTests: XCTestCase {
    func testCloudConfigurationParsesFirebaseAndNeonAndRejectsInvalid() {
        let fb = CloudConfiguration.fromInfoDictionary([
            "QiraatFirebaseAPIKey": "AIzaSyTestKey123",
        ])
        XCTAssertNotNil(fb)
        XCTAssertEqual(fb?.firebaseAPIKey, "AIzaSyTestKey123")
        XCTAssertEqual(fb?.origin.absoluteString, "https://qiraat-mobile-sync.firebaseapp.com")
        XCTAssertEqual(fb?.issuer, fb?.origin)
        XCTAssertEqual(fb?.redirect, "https://qiraat-mobile-sync.firebaseapp.com/auth/mobile-callback")

        let neon = CloudConfiguration.fromInfoDictionary([
            "QiraatCloudOrigin": "https://sync.example.test",
            "QiraatCloudIssuer": "https://auth.example.test/db/auth",
            "QiraatCloudClientID": "qiraat-ios",
        ])
        XCTAssertNotNil(neon)
        XCTAssertNil(neon?.firebaseAPIKey)
        XCTAssertEqual(neon?.clientID, "qiraat-ios")
        XCTAssertEqual(neon?.redirect, "https://sync.example.test/auth/mobile-callback")

        // Rejects non-https or empty clientID or non-AIza Firebase keys.
        XCTAssertNil(CloudConfiguration.fromInfoDictionary(["QiraatFirebaseAPIKey": "not-firebase"]))
        XCTAssertNil(CloudConfiguration.fromInfoDictionary([
            "QiraatCloudOrigin": "http://sync.example.test",
            "QiraatCloudIssuer": "https://auth.example.test",
            "QiraatCloudClientID": "id",
        ]))
        XCTAssertNil(CloudConfiguration.fromInfoDictionary([
            "QiraatCloudOrigin": "https://sync.example.test",
            "QiraatCloudIssuer": "https://auth.example.test",
            "QiraatCloudClientID": "",
        ]))
    }

    @MainActor
    func testEphemeralCloudAccountSessionAndPortProperties() {
        let fbConfig = CloudConfiguration(
            origin: URL(string: "https://qiraat-mobile-sync.firebaseapp.com")!,
            issuer: URL(string: "https://qiraat-mobile-sync.firebaseapp.com")!,
            clientID: "",
            firebaseAPIKey: "AIzaTestKey123"
        )
        let account = CloudAccount(configuration: fbConfig, persistKeychain: false)
        XCTAssertFalse(account.isSignedIn)
        XCTAssertNil(account.accountID)
        XCTAssertFalse(account.preparing)
        XCTAssertTrue(account.usesFirebase)

        account.seedSessionForTesting(
            accountID: "uid-42",
            accessToken: "tok",
            refreshToken: "ref",
            expiry: Date().addingTimeInterval(3600),
            email: "reader@example.com",
            name: nil
        )
        XCTAssertTrue(account.isSignedIn)
        XCTAssertEqual(account.accountID, "uid-42")
        XCTAssertEqual(account.displayName, "reader")
        XCTAssertTrue(account.directory?.path.contains("CloudAccounts/") == true)

        let port: any CloudSyncPort = account
        XCTAssertTrue(port.isSignedIn)

        account.signOut()
        XCTAssertFalse(account.isSignedIn)
        XCTAssertNil(account.accountID)
    }

    func testCloudSyncWorkerCoalescesConcurrentFlightsAndRunsOffMainActor() async throws {
        let tempDir = FileManager.default.temporaryDirectory.appending(path: "cloudsync-coalesce-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        let khatmaStorage = MockDatasetStorage(dataset: .khatma, initial: ProgressDataset.khatma.emptySnapshot())
        let memStorage = MockDatasetStorage(dataset: .memorization, initial: ProgressDataset.memorization.emptySnapshot())

        let serverState = MockServerState()
        serverState.setHandler { request in
            XCTAssertFalse(Thread.isMainThread, "HTTP transport must not run on MainThread")
            if request.httpMethod == "GET" {
                Thread.sleep(forTimeInterval: 0.06)
                let body = try! JSONSerialization.data(withJSONObject: ["revision": 0, "unchanged": false])
                return (200, [:], body)
            }
            return (404, [:], Data())
        }

        let sessionConfig = URLSessionConfiguration.ephemeral
        sessionConfig.protocolClasses = [MockCloudURLProtocol.self]
        MockCloudURLProtocol.bind(serverState)
        defer { MockCloudURLProtocol.unbind() }

        let worker = CloudSyncWorker(label: "test.cloudsync.coalesce")
        let config = CloudConfiguration(
            origin: URL(string: "https://sync.example.test")!,
            issuer: URL(string: "https://auth.example.test")!,
            clientID: "client-1"
        )
        let request = CloudSyncRequest(
            configuration: config,
            accountID: "user-1",
            directory: tempDir,
            storages: [.khatma: khatmaStorage, .memorization: memStorage],
            apiSession: URLSession(configuration: sessionConfig),
            tokenProvider: { _ in "token-1" }
        )

        async let first = worker.sync(request)
        async let second = worker.sync(request)
        let (outcome1, outcome2) = await (first, second)

        XCTAssertEqual(serverState.recordedRequests().count, 2, "Expected 1 flight (khatma + memorization), not 2 flights")
        XCTAssertNotEqual(outcome1.coalesced, outcome2.coalesced)
        XCTAssertTrue(outcome1.coalesced || outcome2.coalesced)
        XCTAssertFalse(khatmaStorage.touchedMainThread)
        XCTAssertFalse(memStorage.touchedMainThread)
    }

    func testCloudSyncWorkerStoragePortRoundTripPushAndPullOffMainActor() async throws {
        let tempDir = FileManager.default.temporaryDirectory.appending(path: "cloudsync-roundtrip-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: tempDir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: tempDir) }

        var initial = ProgressDataset.khatma.emptySnapshot()
        initial["khatmas"] = [["k-1", "1", "2026-12-01T10:00:00Z", nil, "active", "1.0"]]
        initial["khatma_read_ayahs"] = [["k-1", "1", "1", "1", "2026-12-01T10:01:00Z"]]

        let storage = MockDatasetStorage(dataset: .khatma, initial: initial)

        let serverState = MockServerState()
        serverState.setHandler { request in
            XCTAssertFalse(Thread.isMainThread, "HTTP transport must not run on MainThread")
            guard request.url?.path == "/v1/progress/khatma" else { return (404, [:], Data()) }
            if request.httpMethod == "GET" {
                let known = URLComponents(url: request.url!, resolvingAgainstBaseURL: false)?
                    .queryItems?.first(where: { $0.name == "known" })?.value.flatMap(Int.init) ?? 0
                if serverState.storedSnapshot != nil, serverState.revision == known {
                    let body = try! JSONSerialization.data(withJSONObject: ["revision": serverState.revision, "unchanged": true])
                    return (200, [:], body)
                }
                if let stored = serverState.storedSnapshot {
                    let payload: [String: Any] = ["revision": serverState.revision, "snapshot": stored]
                    return (200, [:], try! JSONSerialization.data(withJSONObject: payload))
                }
                return (200, [:], try! JSONSerialization.data(withJSONObject: ["revision": 0]))
            }
            if request.httpMethod == "PUT" {
                let raw = MockCloudURLProtocol.body(of: request)
                let decoded = try! JSONDecoder().decode(ServerPutBody.self, from: raw)
                XCTAssertEqual(decoded.revision, serverState.revision)
                serverState.revision += 1
                serverState.storedSnapshot = decoded.snapshot
                return (200, [:], try! JSONSerialization.data(withJSONObject: ["revision": serverState.revision]))
            }
            return (405, [:], Data())
        }

        let sessionConfig = URLSessionConfiguration.ephemeral
        sessionConfig.protocolClasses = [MockCloudURLProtocol.self]
        MockCloudURLProtocol.bind(serverState)
        defer { MockCloudURLProtocol.unbind() }

        let appliedCount = LockedCounter()
        let worker = CloudSyncWorker(label: "test.cloudsync.roundtrip")
        let config = CloudConfiguration(
            origin: URL(string: "https://sync.example.test")!,
            issuer: URL(string: "https://auth.example.test")!,
            clientID: "client-1"
        )

        // 1. Push local snapshot to remote.
        let pushOutcome = await worker.sync(CloudSyncRequest(
            configuration: config,
            accountID: "user-1",
            directory: tempDir,
            storages: [.khatma: storage],
            dataset: .khatma,
            apiSession: URLSession(configuration: sessionConfig),
            tokenProvider: { _ in "token-1" },
            onDatasetApplied: { _ in appliedCount.increment() }
        ))
        XCTAssertTrue(pushOutcome.anyChanged)
        XCTAssertNil(pushOutcome.errorMessage)
        XCTAssertEqual(serverState.revision, 1)
        XCTAssertEqual(serverState.storedSnapshot, initial)
        XCTAssertTrue(FileManager.default.fileExists(atPath: tempDir.appending(path: "khatma-baseline.json").path))
        XCTAssertTrue(FileManager.default.fileExists(atPath: tempDir.appending(path: "khatma-snapshot.bin").path))
        XCTAssertEqual(appliedCount.value, 0, "Push should not call onDatasetApplied")

        // 2. Simulate another device advancing the cloud snapshot to revision 2.
        var remoteUpdated = initial
        remoteUpdated["khatma_read_ayahs"]?.append(["k-1", "1", "2", "1", "2026-12-01T10:05:00Z"])
        serverState.revision = 2
        serverState.storedSnapshot = remoteUpdated

        // 3. Pull remote update onto local storage via CloudSyncWorker (off @MainActor).
        let pullOutcome = await worker.sync(CloudSyncRequest(
            configuration: config,
            accountID: "user-1",
            directory: tempDir,
            storages: [.khatma: storage],
            dataset: .khatma,
            apiSession: URLSession(configuration: sessionConfig),
            tokenProvider: { _ in "token-1" },
            onDatasetApplied: { _ in appliedCount.increment() }
        ))
        XCTAssertTrue(pullOutcome.anyChanged)
        XCTAssertNil(pullOutcome.errorMessage)
        XCTAssertEqual(storage.currentSnapshot(), remoteUpdated)
        XCTAssertEqual(appliedCount.value, 1, "Pull should trigger onDatasetApplied once")
        XCTAssertFalse(storage.touchedMainThread)
    }

    @MainActor
    func testCloudAccountEndToEndSyncWithInjectedStoragesAndCallback() async throws {
        var initial = ProgressDataset.memorization.emptySnapshot()
        initial["memorization_goals"] = [["g-1", "{}"]]
        let memStorage = MockDatasetStorage(dataset: .memorization, initial: initial)

        let serverState = MockServerState()
        serverState.setHandler { request in
            if request.url?.path == "/v1/progress/memorization", request.httpMethod == "PUT" {
                let raw = MockCloudURLProtocol.body(of: request)
                let decoded = try! JSONDecoder().decode(ServerPutBody.self, from: raw)
                serverState.revision = decoded.revision + 1
                serverState.storedSnapshot = decoded.snapshot
                return (200, [:], try! JSONSerialization.data(withJSONObject: ["revision": serverState.revision]))
            }
            return (200, [:], try! JSONSerialization.data(withJSONObject: ["revision": 0]))
        }

        let sessionConfig = URLSessionConfiguration.ephemeral
        sessionConfig.protocolClasses = [MockCloudURLProtocol.self]
        MockCloudURLProtocol.bind(serverState)
        defer { MockCloudURLProtocol.unbind() }

        let config = CloudConfiguration(
            origin: URL(string: "https://sync.example.test")!,
            issuer: URL(string: "https://auth.example.test")!,
            clientID: "client-1"
        )
        let account = CloudAccount(
            configuration: config,
            persistKeychain: false,
            storages: [.memorization: memStorage]
        )
        account.apiSession = URLSession(configuration: sessionConfig)
        account.seedSessionForTesting(
            accountID: "e2e-user-\(UUID().uuidString)",
            accessToken: "valid-token",
            refreshToken: "refresh-token",
            expiry: Date().addingTimeInterval(3600)
        )
        if let dir = account.directory {
            addTeardownBlock { try? FileManager.default.removeItem(at: dir) }
        }

        await account.syncNow(dataset: .memorization)

        XCTAssertNil(account.error)
        XCTAssertNotNil(account.lastSync)
        XCTAssertEqual(serverState.revision, 1)
        XCTAssertEqual(serverState.storedSnapshot, initial)
        XCTAssertFalse(memStorage.touchedMainThread)
    }
}

// MARK: - Test Doubles

private struct ServerPutBody: Decodable {
    let revision: Int
    let snapshot: ProgressSnapshot
}

private final class LockedCounter: @unchecked Sendable {
    private let lock = NSLock()
    private var storage = 0

    var value: Int {
        lock.lock()
        defer { lock.unlock() }
        return storage
    }

    func increment() {
        lock.lock()
        storage += 1
        lock.unlock()
    }
}

private final class MockDatasetStorage: CloudDatasetStoragePort, @unchecked Sendable {
    let dataset: ProgressDataset
    private let lock = NSLock()
    private var snapshot: ProgressSnapshot
    private var mainThreadObserved = false

    init(dataset: ProgressDataset, initial: ProgressSnapshot) {
        self.dataset = dataset
        self.snapshot = initial
    }

    var touchedMainThread: Bool {
        lock.lock()
        defer { lock.unlock() }
        return mainThreadObserved
    }

    func currentSnapshot() -> ProgressSnapshot {
        lock.lock()
        defer { lock.unlock() }
        return snapshot
    }

    func cloudSnapshot(replacing newSnapshot: ProgressSnapshot?, current: ProgressSnapshot?) throws -> ProgressSnapshot {
        lock.lock()
        defer { lock.unlock() }
        if Thread.isMainThread {
            mainThreadObserved = true
        }
        if let newSnapshot {
            try dataset.validate(newSnapshot)
            snapshot = newSnapshot
        }
        return snapshot
    }
}

private final class MockServerState: @unchecked Sendable {
    private let lock = NSLock()
    private var handlerStorage: (URLRequest) -> (Int, [String: String], Data) = { _ in (500, [:], Data()) }
    private var requestsStorage: [URLRequest] = []
    private var revisionStorage = 0
    private var snapshotStorage: ProgressSnapshot?

    var revision: Int {
        get { lock.lock(); defer { lock.unlock() }; return revisionStorage }
        set { lock.lock(); defer { lock.unlock() }; revisionStorage = newValue }
    }

    var storedSnapshot: ProgressSnapshot? {
        get { lock.lock(); defer { lock.unlock() }; return snapshotStorage }
        set { lock.lock(); defer { lock.unlock() }; snapshotStorage = newValue }
    }

    func setHandler(_ handler: @escaping (URLRequest) -> (Int, [String: String], Data)) {
        lock.lock()
        handlerStorage = handler
        lock.unlock()
    }

    func handle(_ request: URLRequest) -> (Int, [String: String], Data) {
        lock.lock()
        requestsStorage.append(request)
        let handler = handlerStorage
        lock.unlock()
        return handler(request)
    }

    func recordedRequests() -> [URLRequest] {
        lock.lock()
        defer { lock.unlock() }
        return requestsStorage
    }
}

private final class MockCloudURLProtocol: URLProtocol {
    private final class StateBox: @unchecked Sendable {
        private let lock = NSLock()
        private var current: MockServerState?

        func set(_ value: MockServerState?) {
            lock.lock()
            current = value
            lock.unlock()
        }

        func get() -> MockServerState? {
            lock.lock()
            defer { lock.unlock() }
            return current
        }
    }

    private static let stateBox = StateBox()

    static func bind(_ serverState: MockServerState) {
        stateBox.set(serverState)
    }

    static func unbind() {
        stateBox.set(nil)
    }

    static func body(of request: URLRequest) -> Data {
        if let body = request.httpBody { return body }
        guard let stream = request.httpBodyStream else { return Data() }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 4096)
        while stream.hasBytesAvailable {
            let count = stream.read(&buffer, maxLength: buffer.count)
            if count <= 0 { break }
            data.append(buffer, count: count)
        }
        return data
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let activeState = Self.stateBox.get() else {
            client?.urlProtocol(self, didFailWithError: URLError(.cannotConnectToHost))
            return
        }
        let (status, headers, data) = activeState.handle(request)
        let response = HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: "HTTP/1.1", headerFields: headers)!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
