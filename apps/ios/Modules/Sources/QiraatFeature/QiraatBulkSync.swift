import AppFoundation
import Foundation
import MushafCore
import os

/// Brings every page of the Qiraat layer up to date with the web app's database right after the app opens.
///
/// The versions index is fetched once, then only changed pages are fetched nearest-first around the page being read;
/// all version checking and file persistence run off `@MainActor`.
@MainActor
public final class QiraatBulkSync {
    public struct Summary: Equatable, Sendable {
        public var updated = 0
        public var unchanged = 0
        public var failed = 0
        /// Stopped early because the network looks unavailable (several failures in a row).
        public var gaveUp = false
        /// The versions index was unavailable, so this pass used the all-page compatibility path.
        public var usedFallback = false

        public init(
            updated: Int = 0,
            unchanged: Int = 0,
            failed: Int = 0,
            gaveUp: Bool = false,
            usedFallback: Bool = false
        ) {
            self.updated = updated
            self.unchanged = unchanged
            self.failed = failed
            self.gaveUp = gaveUp
            self.usedFallback = usedFallback
        }
    }

    private struct PageVersion: Codable, Equatable, Sendable {
        var version: String?
        var etag: String?
    }

    private struct VersionFile: Codable, Sendable {
        var pages: [String: PageVersion] = [:]

        subscript(page: Int) -> PageVersion? {
            get { pages[String(page)] }
            set { pages[String(page)] = newValue }
        }
    }

    private actor Runner {
        private nonisolated let executor = QueueSerialExecutor(label: "com.shazlka.qiraat.bulk-sync", qos: .utility)
        nonisolated var unownedExecutor: UnownedSerialExecutor {
            executor.asUnownedSerialExecutor()
        }

        private let versionsURL: URL

        init(versionsURL: URL) {
            self.versionsURL = versionsURL
        }

        private struct SweepState: Sendable {
            var summary = Summary()
            var failedPages: [Int] = []
            var consecutiveFailures = 0
            var saved: VersionFile
        }

        func run(
            around page: Int,
            store: QiraatStore,
            sync: QiraatLiveSync,
            concurrency: Int,
            total: Int
        ) async -> Summary {
            var state = SweepState(saved: Self.loadVersions(from: versionsURL))
            let manifest: [Int: String]?
            do {
                manifest = try await sync.fetchVersions(total: total)
            } catch {
                manifest = nil
                state.summary.usedFallback = true
                QiraatBulkSync.log.error("qiraat versions unavailable; using slow fallback: \(String(describing: error), privacy: .public)")
            }
            let pages = QiraatBulkSync.order(around: page, total: total).filter { candidate in
                guard let manifest else { return true }
                return state.saved[candidate]?.version != manifest[candidate]
            }

            await sweep(
                pages: pages,
                retrying: false,
                store: store,
                sync: sync,
                manifest: manifest,
                concurrency: concurrency,
                state: &state
            )
            if !state.summary.gaveUp, !state.failedPages.isEmpty {
                state.consecutiveFailures = 0
                let retryPages = state.failedPages
                await sweep(
                    pages: retryPages,
                    retrying: true,
                    store: store,
                    sync: sync,
                    manifest: manifest,
                    concurrency: concurrency,
                    state: &state
                )
            }
            if state.summary.gaveUp { state.summary.failed += state.failedPages.count }
            do {
                try Self.saveVersions(state.saved, to: versionsURL)
            } catch {
                QiraatBulkSync.log.error("could not save qiraat versions: \(String(describing: error), privacy: .public)")
            }
            return state.summary
        }

        private func sweep(
            pages: [Int],
            retrying: Bool,
            store: QiraatStore,
            sync: QiraatLiveSync,
            manifest: [Int: String]?,
            concurrency: Int,
            state: inout SweepState
        ) async {
            var iterator = pages.makeIterator()
            await withTaskGroup(of: (Int, QiraatLiveSync.PageRefreshResult).self) { group in
                func enqueueNext() -> Bool {
                    guard !state.summary.gaveUp, let next = iterator.next() else { return false }
                    let previous = state.saved[next]
                    group.addTask {
                        let result = await sync.refreshPage(
                            page: next,
                            store: store,
                            force: true,
                            announceProgress: false,
                            ifNoneMatch: previous?.etag ?? previous?.version
                        )
                        return (next, result)
                    }
                    return true
                }

                for _ in 0..<max(1, concurrency) where enqueueNext() {}
                for await (finished, result) in group {
                    switch result.outcome {
                    case .updated:
                        state.summary.updated += 1
                        state.consecutiveFailures = 0
                    case .unchanged:
                        state.summary.unchanged += 1
                        state.consecutiveFailures = 0
                    case .skipped:
                        state.consecutiveFailures = 0
                    case .failed:
                        state.consecutiveFailures += 1
                        if retrying {
                            state.summary.failed += 1
                        } else {
                            state.failedPages.append(finished)
                        }
                    }
                    if result.outcome == .updated || result.outcome == .unchanged {
                        let old = state.saved[finished]
                        state.saved[finished] = PageVersion(
                            version: manifest?[finished] ?? old?.version,
                            etag: result.etag ?? old?.etag ?? manifest?[finished]
                        )
                    }
                    if state.consecutiveFailures >= QiraatBulkSync.giveUpAfterConsecutiveFailures {
                        state.summary.gaveUp = true
                        group.cancelAll()
                    }
                    _ = enqueueNext()
                }
            }
        }

        private static func loadVersions(from url: URL) -> VersionFile {
            guard let data = try? Data(contentsOf: url),
                  let file = try? JSONDecoder().decode(VersionFile.self, from: data) else { return VersionFile() }
            return file
        }

        private static func saveVersions(_ file: VersionFile, to url: URL) throws {
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try JSONEncoder().encode(file).write(to: url, options: .atomic)
        }
    }

    public static let shared = QiraatBulkSync()
    public nonisolated static let lastCompletedKey = "qiraat:bulk-sync-completed:v1"
    public nonisolated static let lastUsedFallbackKey = "qiraat:bulk-sync-used-fallback:v1"
    /// A pass that finished less than this long ago is not repeated on the next open or foreground.
    public nonisolated static let repeatAfter: TimeInterval = 10 * 60
    /// When `/versions` is unavailable, avoid returning to the old ~600-request crawl every ten minutes.
    public nonisolated static let fallbackRepeatAfter: TimeInterval = 6 * 60 * 60
    public nonisolated static let concurrency = 4
    public nonisolated static let giveUpAfterConsecutiveFailures = 6

    private nonisolated static let log = Logger(subsystem: "com.shazlka.qiraat", category: "live-sync")

    private var task: Task<Void, Never>?
    private let defaults: UserDefaults
    private nonisolated let runner: Runner

    public init(
        defaults: UserDefaults = .standard,
        versionsURL: URL = QiraatLiveSync.overlayDirectory.appendingPathComponent("qiraat-versions.json")
    ) {
        self.defaults = defaults
        self.runner = Runner(versionsURL: versionsURL)
    }

    public var isRunning: Bool { task != nil }

    /// Every page number once, the page being read first, then alternating outwards (p, p+1, p−1, p+2, …).
    public nonisolated static func order(around page: Int, total: Int = mushafPageCount) -> [Int] {
        let start = min(max(page, 1), total)
        var result = [start]
        var offset = 1
        while result.count < total {
            if start + offset <= total { result.append(start + offset) }
            if start - offset >= 1 { result.append(start - offset) }
            offset += 1
        }
        return result
    }

    /// Starts a pass unless one is running or one finished recently. Never blocks the caller.
    public func start(around page: Int, store: QiraatStore?, sync: QiraatLiveSync = .shared) {
        guard task == nil, let store else { return }
        if let last = defaults.object(forKey: Self.lastCompletedKey) as? Date,
           Date().timeIntervalSince(last) < (defaults.bool(forKey: Self.lastUsedFallbackKey)
                                             ? Self.fallbackRepeatAfter : Self.repeatAfter) { return }
        let runner = self.runner
        task = Task { [weak self] in
            let summary = await runner.run(
                around: page,
                store: store,
                sync: sync,
                concurrency: Self.concurrency,
                total: mushafPageCount
            )
            guard let self else { return }
            if summary.usedFallback || !summary.gaveUp {
                defaults.set(Date(), forKey: Self.lastCompletedKey)
                defaults.set(summary.usedFallback, forKey: Self.lastUsedFallbackKey)
                if summary.failed > 0 {
                    Self.log.error("bulk sync finished with \(summary.failed) failed page(s)")
                }
            }
            task = nil
        }
    }

    /// One pass. Runs version checking and file I/O off `@MainActor`.
    public nonisolated func run(
        around page: Int,
        store: QiraatStore,
        sync: QiraatLiveSync,
        concurrency: Int = QiraatBulkSync.concurrency,
        total: Int = mushafPageCount
    ) async -> Summary {
        await runner.run(around: page, store: store, sync: sync, concurrency: concurrency, total: total)
    }
}
