import AppFoundation
import Combine
import Foundation
import MushafCore
import os

/// Keeps the Qiraat layer in step with the web app's database, which is the only source of truth: a page
/// being read is fetched from the cookie-less public endpoint, validated, kept beside the bundled
/// snapshot (`QiraatStore.applyLivePage`) and redrawn only when it actually changed. Offline, or on any
/// failure, the page keeps showing what it had. Nothing here ever writes to the web app.
@MainActor
public final class QiraatLiveSync: ObservableObject {
    public enum Outcome: Equatable, Sendable { case updated, unchanged, skipped, failed }

    public struct FetchResponse: Sendable {
        public let data: Data
        public let statusCode: Int
        public let etag: String?

        public init(data: Data, statusCode: Int = 200, etag: String? = nil) {
            self.data = data
            self.statusCode = statusCode
            self.etag = etag
        }
    }

    public struct PageRefreshResult: Equatable, Sendable {
        public let outcome: Outcome
        public let etag: String?

        public init(outcome: Outcome, etag: String?) {
            self.outcome = outcome
            self.etag = etag
        }
    }

    public enum VersionsError: Error, Sendable { case invalidShape, incomplete }

    public struct PageState: Equatable, Sendable {
        public let latestOutcome: Outcome?
        public let lastConfirmation: Date?

        public init(latestOutcome: Outcome?, lastConfirmation: Date?) {
            self.latestOutcome = latestOutcome
            self.lastConfirmation = lastConfirmation
        }
    }

    public nonisolated static let baseURL = AppEndpoints.webApp
    /// The largest answer accepted before anything is decoded: one page, and the whole متون snapshot.
    public nonisolated static let maxPageBytes = 8 * 1024 * 1024
    public nonisolated static let maxMutoonBytes = 32 * 1024 * 1024

    public nonisolated static func maxBytes(for request: URLRequest) -> Int {
        request.url?.path.contains("/mutoon") == true ? maxMutoonBytes : maxPageBytes
    }

    public nonisolated static func requireWithinLimit(_ response: FetchResponse, limit: Int) throws {
        guard response.data.count <= limit else { throw URLError(.dataLengthExceedsMaximum) }
    }

    public static let shared = QiraatLiveSync()

    /// The overlay lives in Application Support, next to the imported backup directory.
    public nonisolated static let overlayDirectory: URL = {
        let root = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return root.appendingPathComponent("QiraatLive", isDirectory: true)
    }()

    private nonisolated static let log = Logger(subsystem: "com.shazlka.qiraat", category: "live-sync")

    /// Off-`@MainActor` coordinator backed by a serial `DispatchSerialQueue` executor for polling,
    /// conditional ETag tracking, JSON decoding, and atomic overlay writes.
    private actor Coordinator {
        private nonisolated let executor = QueueSerialExecutor(label: "com.shazlka.qiraat.live-sync", qos: .utility)
        nonisolated var unownedExecutor: UnownedSerialExecutor {
            executor.asUnownedSerialExecutor()
        }

        private let fetch: @Sendable (URLRequest) async throws -> FetchResponse
        private let minInterval: TimeInterval
        private let route: LiveSyncRoute
        private var lastChecked: [Int: Date] = [:]
        private var pageETags: [Int: String] = [:]
        private var inFlight: Set<Int> = []

        init(
            fetch: @escaping @Sendable (URLRequest) async throws -> FetchResponse,
            minInterval: TimeInterval,
            route: LiveSyncRoute
        ) {
            self.fetch = fetch
            self.minInterval = minInterval
            self.route = route
        }

        func refreshPage(
            page: Int,
            store: QiraatStore?,
            force: Bool,
            ifNoneMatch etag: String?
        ) async -> (result: PageRefreshResult, didChange: Bool) {
            guard let store, !inFlight.contains(page) else {
                return (PageRefreshResult(outcome: .skipped, etag: nil), false)
            }
            if !force, let last = lastChecked[page], Date().timeIntervalSince(last) < minInterval {
                return (PageRefreshResult(outcome: .skipped, etag: nil), false)
            }
            inFlight.insert(page)
            defer { inFlight.remove(page) }
            lastChecked[page] = Date()
            do {
                let conditionalETag = etag ?? pageETags[page]
                let response = try await fetch(QiraatLiveSync.request(url: QiraatLiveSync.liveURL(page: page, route: route), etag: conditionalETag))
                if response.statusCode == 304 {
                    let confirmedETag = response.etag ?? conditionalETag
                    pageETags[page] = confirmedETag
                    return (PageRefreshResult(outcome: .unchanged, etag: confirmedETag), false)
                }
                guard response.statusCode == 200 else { throw URLError(.badServerResponse) }
                try QiraatLiveSync.requireWithinLimit(response, limit: QiraatLiveSync.maxPageBytes)
                if let etag = response.etag { pageETags[page] = etag }
                // The web review page is edited all the time while development builds read it: a page with fewer records is
                // a deletion there, so those builds never refuse a shrink. The public API the store build reads is cached,
                // so a much smaller page is as likely a stale or truncated answer: the store's shrink guard stays on.
                let allowShrink = route == .reviewRoutes
                let changed = try store.applyLivePage(response.data, number: page, allowShrink: allowShrink)
                guard changed else {
                    return (PageRefreshResult(outcome: .unchanged, etag: response.etag), false)
                }
                return (PageRefreshResult(outcome: .updated, etag: response.etag), true)
            } catch {
                // Offline, a refused answer (`invalidPage`, `suspiciousShrink`) and a full disk all end as «failed»; the
                // reason is only in the log, so keep it there.
                QiraatLiveSync.log.error("live page \(page) failed: \(String(describing: error), privacy: .public)")
                return (PageRefreshResult(outcome: .failed, etag: nil), false)
            }
        }

        func fetchVersions(total: Int) async throws -> [Int: String] {
            let response = try await fetch(QiraatLiveSync.request(url: AppEndpoints.publicQiraatVersions))
            guard response.statusCode == 200 else { throw URLError(.badServerResponse) }
            try QiraatLiveSync.requireWithinLimit(response, limit: QiraatLiveSync.maxPageBytes)
            let versions = try QiraatLiveSync.decodeVersions(response.data)
            guard (1...total).allSatisfy({ versions[$0] != nil }) else { throw VersionsError.incomplete }
            return versions
        }

        func syncMutoon(bundleMutoonURL: URL?) async -> MatnLibrary? {
#if DEBUG
            if ProcessInfo.processInfo.environment["QIRAAT_TEST_ISOLATION"] == "1" ||
                LaunchHooks.has("-mutoon-fixture") {
                return nil
            }
#endif
            let liveDir = QiraatLiveSync.overlayDirectory.appendingPathComponent("QiraatMutoon", isDirectory: true)
            do {
                var changed = false
                if let seq = MatnOverlay.seq(in: liveDir) {
                    let response = try await fetch(QiraatLiveSync.request(url: AppEndpoints.liveMutoon(since: seq, route: route)))
                    guard response.statusCode == 200 else { throw URLError(.badServerResponse) }
                    try QiraatLiveSync.requireWithinLimit(response, limit: QiraatLiveSync.maxMutoonBytes)
                    let result: MatnOverlay.DeltaResult
                    if let json = try JSONSerialization.jsonObject(with: response.data) as? [String: Any] {
                        result = try MatnOverlay.applyDelta(json, to: liveDir)
                    } else {
                        result = .needsSnapshot
                    }
                    switch result {
                    case .unchanged: return nil
                    case .applied: changed = true
                    case .needsSnapshot: changed = try await takeSnapshot(into: liveDir)
                    }
                } else {
                    changed = try await takeSnapshot(into: liveDir)
                }
                guard changed else { return nil }
                guard let loaded = MatnOverlay.loadUsable(directory: liveDir, sharhDirectory: bundleMutoonURL) else {
                    QiraatLiveSync.log.error("live mutoon copy loads as nothing; keeping the current library and taking a fresh snapshot next time")
                    return nil
                }
                return loaded
            } catch {
                QiraatLiveSync.log.error("mutoon sync failed: \(error.localizedDescription, privacy: .public)")
                return nil
            }
        }

        private func takeSnapshot(into directory: URL) async throws -> Bool {
            let response = try await fetch(QiraatLiveSync.request(url: AppEndpoints.liveMutoon(route: route)))
            guard response.statusCode == 200 else { throw URLError(.badServerResponse) }
            try QiraatLiveSync.requireWithinLimit(response, limit: QiraatLiveSync.maxMutoonBytes)
            guard let json = try JSONSerialization.jsonObject(with: response.data) as? [String: Any] else { return false }
            try MatnOverlay.writeSnapshot(json, to: directory)
            return true
        }
    }

    private nonisolated let coordinator: Coordinator
    @Published public private(set) var pageStates: [Int: PageState] = [:]
    @Published public private(set) var liveMutoonLibrary: MatnLibrary?

    public init(
        fetch: @escaping @Sendable (URLRequest) async throws -> FetchResponse = QiraatLiveSync.fetchFromWeb,
        minInterval: TimeInterval = 5,
        route: LiveSyncRoute = .current
    ) {
        self.coordinator = Coordinator(fetch: fetch, minInterval: minInterval, route: route)
    }

    /// How soon a page on screen checks again: soon after it appears, then less often while nothing
    /// changes (doubling up to five minutes), and soon again once a change arrives.
#if DEBUG
    /// Development builds poll the open page every few seconds while the owner is reviewing on the web.
    public nonisolated static let firstPollInterval: TimeInterval = 5
    public nonisolated static let maxPollInterval: TimeInterval = 15
#else
    public nonisolated static let firstPollInterval: TimeInterval = 10
    public nonisolated static let maxPollInterval: TimeInterval = 300
#endif

    public nonisolated static func nextPollInterval(after outcome: Outcome, current: TimeInterval) -> TimeInterval {
        outcome == .updated ? firstPollInterval : min(maxPollInterval, current * 2)
    }

    public nonisolated static func liveURL(page: Int, route: LiveSyncRoute = .current) -> URL {
        AppEndpoints.liveQiraatPage(page, route: route)
    }

    public func pageState(for page: Int) -> PageState {
        pageStates[page] ?? PageState(latestOutcome: nil, lastConfirmation: nil)
    }

    public nonisolated static func request(url: URL, etag: String? = nil) -> URLRequest {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.setValue("application/json", forHTTPHeaderField: "Accept")
        request.setValue("Qiraat-iOS-Live", forHTTPHeaderField: "User-Agent")
        if let etag { request.setValue(etag, forHTTPHeaderField: "If-None-Match") }
        return request
    }

    /// Public live-sync requests use a dedicated ephemeral session that cannot accept or persist cookies.
    public nonisolated static func fetchFromWeb(_ request: URLRequest) async throws -> FetchResponse {
#if DEBUG
        // Simulator regression runs use the existing snapshot and cannot contact production.
        if ProcessInfo.processInfo.environment["QIRAAT_TEST_ISOLATION"] == "1" {
            throw URLError(.notConnectedToInternet)
        }
#endif
#if DEBUG
        // The review routes need the site's own sign-in cookie, as the developer review editor does; the public API
        // must never see one.
        let session = request.url?.path.hasPrefix("/api/public/") == true ? PublicLiveSyncSession.shared : URLSession.shared
#else
        let session = PublicLiveSyncSession.shared
#endif
        guard request.url?.scheme == "https" else { throw URLError(.appTransportSecurityRequiresSecureConnection) }
        // Stream the body and stop at the limit instead of buffering whatever the server sends.
        let limit = maxBytes(for: request)
        let (bytes, response) = try await session.bytes(for: request)
        guard let response = response as? HTTPURLResponse else { throw URLError(.badServerResponse) }
        if response.expectedContentLength > Int64(limit) { throw URLError(.dataLengthExceedsMaximum) }
        var data = Data()
        for try await byte in bytes {
            data.append(byte)
            if data.count > limit { throw URLError(.dataLengthExceedsMaximum) }
        }
        return FetchResponse(data: data, statusCode: response.statusCode,
                             etag: response.value(forHTTPHeaderField: "ETag"))
    }

    /// `announceProgress: false` is for the background pass over every page (`QiraatBulkSync`): it still installs
    /// and announces changed pages, but leaves `pageStates` alone so the open word card does not re-render
    /// for every one of the ~600 pages.
    @discardableResult
    public nonisolated func refresh(
        page: Int,
        store: QiraatStore?,
        force: Bool = false,
        announceProgress: Bool = true
    ) async -> Outcome {
        await refreshPage(page: page, store: store, force: force, announceProgress: announceProgress).outcome
    }

    /// Response-aware form used by the bulk pass to make conditional requests and persist the returned strong ETag.
    public nonisolated func refreshPage(
        page: Int,
        store: QiraatStore?,
        force: Bool = false,
        announceProgress: Bool = true,
        ifNoneMatch etag: String? = nil
    ) async -> PageRefreshResult {
        let (result, didChange) = await coordinator.refreshPage(page: page, store: store, force: force, ifNoneMatch: etag)
        if announceProgress || didChange {
            await MainActor.run {
                if announceProgress {
                    _ = self.record(result.outcome, for: page)
                }
                if didChange {
                    NotificationCenter.default.post(name: .qiraatPageDidChange, object: nil, userInfo: ["page": page])
                }
            }
        }
        return result
    }

    public nonisolated func fetchVersions(total: Int = mushafPageCount) async throws -> [Int: String] {
        try await coordinator.fetchVersions(total: total)
    }

    public nonisolated static func decodeVersions(_ data: Data) throws -> [Int: String] {
        var json = try JSONSerialization.jsonObject(with: data)
        // The deployed endpoint wraps the array: {"pages": [{"page": 1, "version": "…"}, …]}.
        if let wrapped = (json as? [String: Any])?["pages"] { json = wrapped }
        var result: [Int: String] = [:]
        func token(_ value: Any) -> String? {
            if let value = value as? String { return value }
            if let value = value as? NSNumber { return value.stringValue }
            return nil
        }
        if let object = json as? [String: Any] {
            for (key, value) in object {
                guard let page = Int(key), let version = token(value) else { throw VersionsError.invalidShape }
                result[page] = version
            }
        } else if let array = json as? [[String: Any]] {
            for item in array {
                guard let page = (item["page"] as? NSNumber)?.intValue,
                      let version = item["version"].flatMap(token) else { throw VersionsError.invalidShape }
                result[page] = version
            }
        } else {
            throw VersionsError.invalidShape
        }
        guard !result.isEmpty else { throw VersionsError.invalidShape }
        return result
    }

    @discardableResult
    private func record(_ outcome: Outcome, for page: Int, now: Date = Date()) -> Outcome {
        // A skipped check changes nothing the reader can see; recording it would re-render every observer
        // (the word sheet) each time a page flips faster than the minimum interval.
        if outcome == .skipped, pageStates[page] != nil { return outcome }
        let lastConfirmation: Date?
        switch outcome {
        case .updated, .unchanged:
            lastConfirmation = now
        case .skipped, .failed:
            lastConfirmation = pageStates[page]?.lastConfirmation
        }
        pageStates[page] = PageState(latestOutcome: outcome, lastConfirmation: lastConfirmation)
        return outcome
    }

    /// Brings the live copy of the متون up to date with the web database and returns the reloaded library when something
    /// changed.
    @discardableResult
    public nonisolated func syncMutoon(mutoonBundleURL: URL? = nil) async -> MatnLibrary? {
        let resolvedBundleURL = mutoonBundleURL ?? AppBundleConfig.fromBundle().mutoonBundleURL
        guard let loaded = await coordinator.syncMutoon(bundleMutoonURL: resolvedBundleURL) else { return nil }
        await MainActor.run {
            self.liveMutoonLibrary = loaded
            NotificationCenter.default.post(name: .mutoonDidChange, object: nil)
        }
        return loaded
    }
}
