import Dispatch
import Foundation

/// One balanced security-scoped access to a folder picked in Files. `startAccessingSecurityScopedResource()` must be
/// paired with exactly one `stop…`; the lease starts the access when it is made, remembers whether the system granted
/// it, and stops it once: on `end()` or when it goes away.
public final class ScopedFolderLease: @unchecked Sendable {
    public let url: URL
    private let lock = NSLock()
    private var held: Bool
    private let stopAccess: @Sendable (URL) -> Void

    public convenience init(url: URL) {
        self.init(
            url: url,
            startAccess: { $0.startAccessingSecurityScopedResource() },
            stopAccess: { $0.stopAccessingSecurityScopedResource() }
        )
    }

    public init(
        url: URL,
        startAccess: @Sendable (URL) -> Bool,
        stopAccess: @escaping @Sendable (URL) -> Void
    ) {
        self.url = url
        self.stopAccess = stopAccess
        self.held = startAccess(url)
    }

    /// False when the system refused the access: the folder cannot be used and nothing needs to be stopped.
    public var isActive: Bool {
        lock.lock()
        defer { lock.unlock() }
        return held
    }

    public func end() {
        lock.lock()
        let wasHeld = held
        held = false
        lock.unlock()
        if wasHeld { stopAccess(url) }
    }

    deinit { end() }
}

/// A `.name.icloud` stand-in for a cloud file that is not on the device yet.
public enum ICloudPlaceholder: Sendable {
    /// The file the placeholder stands for (`ReadingDevices/.a.sqlite.icloud` → `ReadingDevices/a.sqlite`), or nil
    /// when `url` is not a placeholder. The download has to be requested for that file, not for the placeholder.
    public nonisolated static func destination(of url: URL) -> URL? {
        let name = url.lastPathComponent
        guard name.hasPrefix("."), name.hasSuffix(".icloud"), name.count > ".icloud".count + 1 else { return nil }
        let original = String(name.dropFirst().dropLast(".icloud".count))
        return url.deletingLastPathComponent().appendingPathComponent(original)
    }
}

/// Manages the security-scoped bookmark for a user-selected Files folder, holding one active `ScopedFolderLease`
/// for as long as the saved bookmark stays unchanged and renewing stale bookmarks automatically.
public final class BookmarkedFolderStore: @unchecked Sendable {
    public static let defaultBookmarkKey = "icloud:sync:folder_bookmark"

    private let defaults: UserDefaults
    private let bookmarkKey: String
    private let makeLease: @Sendable (URL) -> ScopedFolderLease
    private let lock = NSLock()
    /// The folder chosen in Files, held open by ONE security-scoped lease for as long as that bookmark is the saved
    /// one. Resolving the folder on every view update used to start a new, never-stopped access each time.
    private var heldFolder: (bookmark: Data, lease: ScopedFolderLease)?

    public init(
        defaults: UserDefaults = .standard,
        bookmarkKey: String = BookmarkedFolderStore.defaultBookmarkKey,
        makeLease: @escaping @Sendable (URL) -> ScopedFolderLease = { ScopedFolderLease(url: $0) }
    ) {
        self.defaults = defaults
        self.bookmarkKey = bookmarkKey
        self.makeLease = makeLease
    }

    deinit {
        releaseHeldFolder()
    }

    /// The saved Files folder, or nil when none is saved, it cannot be opened, or it no longer exists. The first call
    /// after the bookmark changes starts the access and keeps the lease; later calls reuse it. A stale bookmark is
    /// renewed from the folder it resolved to.
    public func bookmarkedFolder() -> URL? {
        lock.lock()
        defer { lock.unlock() }
        guard var bookmark = defaults.data(forKey: bookmarkKey) else {
            heldFolder?.lease.end()
            heldFolder = nil
            return nil
        }
        if let held = heldFolder, held.bookmark == bookmark, held.lease.isActive {
            return FileManager.default.fileExists(atPath: held.lease.url.path) ? held.lease.url : nil
        }
        heldFolder?.lease.end()
        heldFolder = nil

        var isStale = false
        guard let resolved = try? URL(
            resolvingBookmarkData: bookmark,
            options: .withoutUI,
            relativeTo: nil,
            bookmarkDataIsStale: &isStale
        ) else {
            return nil
        }
        let lease = makeLease(resolved)
        guard lease.isActive else { return nil }
        if isStale,
           let fresh = try? resolved.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil) {
            defaults.set(fresh, forKey: bookmarkKey)
            bookmark = fresh
        }
        heldFolder = (bookmark, lease)
        return FileManager.default.fileExists(atPath: resolved.path) ? resolved : nil
    }

    public func releaseHeldFolder() {
        lock.lock()
        let current = heldFolder
        heldFolder = nil
        lock.unlock()
        current?.lease.end()
    }

    public func setCustomFolder(url: URL) throws {
        let lease = makeLease(url)
        defer { lease.end() }
        guard lease.isActive else {
            throw NSError(
                domain: "ICloudSync",
                code: 1,
                userInfo: [NSLocalizedDescriptionKey: appLocalized("تعذر الوصول للمجلد المحدد")]
            )
        }

        let bookmark = try url.bookmarkData(options: .minimalBookmark, includingResourceValuesForKeys: nil, relativeTo: nil)
        defaults.set(bookmark, forKey: bookmarkKey)
        releaseHeldFolder()
    }

    public func clearCustomFolder() {
        defaults.removeObject(forKey: bookmarkKey)
        releaseHeldFolder()
    }
}

/// One gate for the work that reads or replaces the on-disk stores as a whole: a backup run (which snapshots the
/// database files from a background thread) and a restore (which closes a database, deletes its `-wal`/`-shm`
/// files and swaps it). They must never overlap, so both hold the gate for their whole duration. Waiters are
/// served in the order they arrived.
public actor StoreMaintenanceGate {
    public static let shared = StoreMaintenanceGate()

    private var busy = false
    private var waiters: [CheckedContinuation<Void, Never>] = []

    public init() {}

    public func acquire() async {
        if !busy {
            busy = true
            return
        }
        await withCheckedContinuation { waiters.append($0) }
    }

    public func release() {
        if waiters.isEmpty {
            busy = false
        } else {
            // The gate stays busy and passes straight to the next waiter.
            waiters.removeFirst().resume()
        }
    }

    /// Runs `body` while holding the gate; `body` keeps the caller's isolation.
    public nonisolated(nonsending) func hold<T>(_ body: () async throws -> T) async throws -> T {
        await acquire()
        do {
            let value = try await body()
            await release()
            return value
        } catch {
            await release()
            throw error
        }
    }
}

/// Which safety copies to delete: the newest two and the very first one are kept, so the first copy ever made
/// (usually the person's data before any restore) is never lost to pruning.
public enum SafetyCopyRetention: Sendable {
    public nonisolated static let keptCount = 3

    /// `sortedNames` is oldest first.
    public nonisolated static func namesToDelete(sortedNames: [String]) -> [String] {
        guard sortedNames.count > keptCount else { return [] }
        return Array(sortedNames[1..<(sortedNames.count - 2)])
    }
}

/// Reusable `SerialExecutor` backed by a `DispatchSerialQueue` for Swift 6 database actors
/// so blocking SQLite work never starves Swift's cooperative thread pool.
public final class QueueSerialExecutor: SerialExecutor, @unchecked Sendable {
    public let queue: DispatchSerialQueue

    public init(label: String, qos: DispatchQoS = .userInitiated) {
        self.queue = DispatchSerialQueue(label: label, qos: qos)
    }

    public init(queue: DispatchSerialQueue) {
        self.queue = queue
    }

    public func enqueue(_ job: consuming ExecutorJob) {
        queue.enqueue(job)
    }

    public func asUnownedSerialExecutor() -> UnownedSerialExecutor {
        UnownedSerialExecutor(ordinary: self)
    }

    public func checkIsolated() {
        queue.checkIsolated()
    }
}
