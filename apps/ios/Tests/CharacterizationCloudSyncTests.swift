import Foundation
import XCTest
@testable import Mutshabehat

@MainActor
final class CharacterizationCloudSyncTests: XCTestCase {
    private let origin = URL(string: "https://cloud-sync-characterization.example.test")!

    func test_scheduleSync_debouncesTwoRequestsForSameDatasetIntoOneSyncRun() async throws {
        let (account, library, directory) = try makeHarness()
        defer { cleanUp(account: account, directory: directory) }

        account.scheduleSync(.khatma, library: library, delay: 0.3)
        account.scheduleSync(.khatma, library: library, delay: 0.3)

        try await waitForCompletedRequestCount(1, account: account)
        try await Task.sleep(for: .milliseconds(350))

        XCTAssertEqual(CloudSyncCharacterizationServer.syncRequests, [.khatma])
    }

    func test_scheduleSync_laterRequestForSameDatasetReplacesEarlierPendingRequest() async throws {
        let (account, library, directory) = try makeHarness()
        defer { cleanUp(account: account, directory: directory) }

        let startedAt = ContinuousClock.now
        account.scheduleSync(.khatma, library: library, delay: 0.45)
        try await Task.sleep(for: .milliseconds(250))
        account.scheduleSync(.khatma, library: library, delay: 0.45)

        try await Task.sleep(for: .milliseconds(300))
        XCTAssertTrue(
            CloudSyncCharacterizationServer.syncRequests.isEmpty,
            "the first request must not run at its original deadline"
        )

        try await waitForCompletedRequestCount(1, account: account)
        let elapsed = ContinuousClock.now - startedAt
        XCTAssertGreaterThanOrEqual(elapsed, .milliseconds(650))
        XCTAssertEqual(CloudSyncCharacterizationServer.syncRequests, [.khatma])
    }

    func test_scheduleSync_schedulesDifferentDatasetsIndependently() async throws {
        let (account, library, directory) = try makeHarness()
        defer { cleanUp(account: account, directory: directory) }

        account.scheduleSync(.khatma, library: library, delay: 0.25)
        account.scheduleSync(.memorization, library: library, delay: 0.25)

        try await waitForCompletedRequestCount(2, account: account)

        XCTAssertEqual(Set(CloudSyncCharacterizationServer.syncRequests), Set(ProgressDataset.allCases))
    }

    func test_scheduleSync_defaultDelayRunsAfterTwoSeconds() async throws {
        let (account, library, directory) = try makeHarness()
        defer { cleanUp(account: account, directory: directory) }

        let startedAt = ContinuousClock.now
        account.scheduleSync(.khatma, library: library)

        try await waitForCompletedRequestCount(1, account: account, timeout: .seconds(3))
        let elapsed = ContinuousClock.now - startedAt

        XCTAssertGreaterThanOrEqual(elapsed, .seconds(1.7))
        XCTAssertLessThan(elapsed, .seconds(3))
        XCTAssertEqual(CloudSyncCharacterizationServer.syncRequests, [.khatma])
    }

    func test_flushPendingSync_runsEveryPendingDatasetImmediatelyClearsPendingAndSecondFlushDoesNothing() async throws {
        let (account, library, directory) = try makeHarness()
        defer { cleanUp(account: account, directory: directory) }

        account.scheduleSync(.khatma, library: library, delay: 2.5)
        account.scheduleSync(.memorization, library: library, delay: 2.5)

        let flushedAt = ContinuousClock.now
        account.flushPendingSync(library: library)
        try await waitForCompletedRequestCount(2, account: account)

        XCTAssertLessThan(ContinuousClock.now - flushedAt, .seconds(1))
        XCTAssertEqual(Set(CloudSyncCharacterizationServer.syncRequests), Set(ProgressDataset.allCases))

        account.flushPendingSync(library: library)
        try await Task.sleep(for: .milliseconds(350))

        XCTAssertEqual(CloudSyncCharacterizationServer.syncRequests.count, 2)
    }

    func test_sync_callersWaitingForTheSamePassRunOneAfterAnother() async throws {
        let (account, library, directory) = try makeHarness()
        defer { cleanUp(account: account, directory: directory) }
        CloudSyncCharacterizationServer.responseDelay = 0.15

        let callers = (0..<4).map { _ in
            Task { @MainActor in await account.sync(library: library, dataset: .khatma) }
        }
        for caller in callers { await caller.value }

        XCTAssertEqual(CloudSyncCharacterizationServer.syncRequests.count, 4)
        XCTAssertEqual(CloudSyncCharacterizationServer.maxConcurrentRequests, 1)
    }

    func test_flushPendingSync_uploadsAChangeScheduledWhileASyncWasRunning() async throws {
        let (account, library, directory) = try makeHarness()
        defer { cleanUp(account: account, directory: directory) }
        CloudSyncCharacterizationServer.responseDelay = 0.3

        let running = Task { @MainActor in await account.sync(library: library, dataset: .khatma) }
        try await waitUntil(timeout: .seconds(1)) { CloudSyncCharacterizationServer.syncRequests.count == 1 }
        account.scheduleSync(.khatma, library: library, delay: 30)
        await running.value

        account.flushPendingSync(library: library)
        try await waitForCompletedRequestCount(2, account: account, timeout: .seconds(2))
    }

    private func makeHarness() throws -> (CloudAccount, MushafLibrary, URL) {
        CloudSyncCharacterizationServer.reset()
        let configuration = CloudConfiguration(origin: origin, issuer: origin, clientID: "characterization-tests")
        let account = CloudAccount(configuration: configuration, persistKeychain: false)
        let sessionConfiguration = URLSessionConfiguration.ephemeral
        sessionConfiguration.protocolClasses = [CloudSyncCharacterizationServer.self]
        account.apiSession = URLSession(configuration: sessionConfiguration)
        account.seedSessionForTesting(
            accountID: UUID().uuidString,
            accessToken: "test-access-token",
            refreshToken: nil,
            expiry: Date().addingTimeInterval(3_600)
        )
        let directory = try XCTUnwrap(account.directory)
        let library = try MushafLibrary(cloudAccount: account)
        return (account, library, directory)
    }

    private func cleanUp(account: CloudAccount, directory: URL) {
        account.signOut()
        try? FileManager.default.removeItem(at: directory)
        CloudSyncCharacterizationServer.reset()
    }

    private func waitForCompletedRequestCount(
        _ expected: Int,
        account: CloudAccount,
        timeout: Duration = .seconds(1)
    ) async throws {
        try await waitUntil(timeout: timeout) {
            CloudSyncCharacterizationServer.syncRequests.count >= expected && !account.busy
        }
    }

    private func waitUntil(timeout: Duration, condition: () -> Bool) async throws {
        let clock = ContinuousClock()
        let deadline = clock.now.advanced(by: timeout)
        while !condition() {
            guard clock.now < deadline else {
                XCTFail("timed out waiting for cloud sync behavior")
                return
            }
            try await Task.sleep(for: .milliseconds(20))
        }
    }
}

private final class CloudSyncCharacterizationServer: URLProtocol {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var requests: [ProgressDataset] = []
    nonisolated(unsafe) private static var inFlight = 0
    nonisolated(unsafe) private static var maxInFlight = 0
    nonisolated(unsafe) private static var delay: TimeInterval = 0

    static var maxConcurrentRequests: Int { lock.withLock { maxInFlight } }

    static var responseDelay: TimeInterval {
        get { lock.withLock { delay } }
        set { lock.withLock { delay = newValue } }
    }

    static var syncRequests: [ProgressDataset] {
        lock.lock()
        defer { lock.unlock() }
        return requests
    }

    static func reset() {
        lock.lock()
        defer { lock.unlock() }
        requests = []
        inFlight = 0
        maxInFlight = 0
        delay = 0
    }

    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard request.httpMethod == "GET",
              let dataset = request.url?.pathComponents.last.flatMap(ProgressDataset.init(rawValue:)) else {
            respond()
            return
        }
        let delay = Self.lock.withLock {
            Self.requests.append(dataset)
            Self.inFlight += 1
            Self.maxInFlight = max(Self.maxInFlight, Self.inFlight)
            return Self.delay
        }
        // Answer from another queue: the loading thread is shared, so sleeping on it would hide overlapping requests.
        nonisolated(unsafe) let loader = self
        DispatchQueue.global().asyncAfter(deadline: .now() + delay) {
            Self.lock.withLock { Self.inFlight -= 1 }
            loader.respond()
        }
    }

    private func respond() {
        let data = Data(#"{"revision":0,"snapshot":null}"#.utf8)
        let response = HTTPURLResponse(
            url: request.url!,
            statusCode: 200,
            httpVersion: "HTTP/1.1",
            headerFields: ["Content-Type": "application/json"]
        )!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: data)
        client?.urlProtocolDidFinishLoading(self)
    }

    override func stopLoading() {}
}
