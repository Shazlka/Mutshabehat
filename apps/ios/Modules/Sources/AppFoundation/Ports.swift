import Foundation
import MushafCore

@MainActor
public protocol QuranMetadataPort: AnyObject {
    var surahs: [Surah] { get }
    var juzStartPages: [Int: Int] { get }
    var surahAyahCounts: [Int: Int] { get }
    var surahNames: [Int: String] { get }
    func page(_ number: Int) -> MushafPage?
    func page(of ayah: AyahKey) -> Int?
    func wordText(surah: Int, ayah: Int, token: Int, near page: Int) -> String?
}

@MainActor
public protocol QuranSearchPort: AnyObject {
    func searchAyaat(matching query: String, mode: QuranSearchMode) -> [AyahSearchResult]
}

/// Where the tracker tells the cloud that reading progress changed. The tracker never names the sync service itself.
public protocol ReadingSyncPort: AnyObject, Sendable {
    @MainActor func scheduleDebouncedReadingPush()
    @MainActor func pushReadingToICloud()
}

/// A tracker built without a sync (tests, previews) tells no one.
public final class NoReadingSync: ReadingSyncPort {
    public init() {}
    public func scheduleDebouncedReadingPush() {}
    public func pushReadingToICloud() {}
}

@MainActor
public protocol CloudSyncPort: AnyObject {
    var isSignedIn: Bool { get }
    func scheduleSync(_ dataset: ProgressDataset, delay: TimeInterval, coalesceWithoutReset: Bool)
    func syncNow(dataset: ProgressDataset?) async
    func flushPendingSync()
}

public protocol CloudDatasetStoragePort: AnyObject, Sendable {
    var dataset: ProgressDataset { get }
    func cloudSnapshot(replacing snapshot: ProgressSnapshot?, current: ProgressSnapshot?) throws -> ProgressSnapshot
}

public protocol QiraatArchivePort: Sendable {
    func exportArchiveData() throws -> Data
    @MainActor func installArchiveData(_ data: Data) throws
}

public protocol BackupDatabasePort: AnyObject, Sendable {
    var databaseURL: URL { get }
    func closeConnection()
    func reopenConnection() throws
}
