import AppFoundation
import Foundation

/// Where backups live: a `Backups` folder inside the folder the person picked in Files.
/// The provider is a closure so tests and UI tests can swap the folder.
public final class BackupFolder: @unchecked Sendable {
    /// Shared bookmark store preserving `"icloud:sync:folder_bookmark"` across app sessions.
    public static let defaultBookmarkStore = BookmarkedFolderStore(
        bookmarkKey: BookmarkedFolderStore.defaultBookmarkKey
    )

    private let provider: @Sendable () -> URL?
    public let bookmarkStore: BookmarkedFolderStore?

    public init(provider: @escaping @Sendable () -> URL?) {
        self.provider = provider
        self.bookmarkStore = nil
    }

    public init(
        bookmarkStore: BookmarkedFolderStore,
        provider: @escaping @Sendable () -> URL?
    ) {
        self.bookmarkStore = bookmarkStore
        self.provider = provider
    }

    public convenience init(bookmarkStore: BookmarkedFolderStore) {
        self.init(bookmarkStore: bookmarkStore) {
            bookmarkStore.bookmarkedFolder()
        }
    }

    /// The default: the folder saved from the Files picker (or the sync folder in Debug builds).
    public static var iCloud: BackupFolder {
        let store = defaultBookmarkStore
        return BackupFolder(bookmarkStore: store) {
#if DEBUG
            if LaunchHooks.has("-reading-fresh") ||
                ProcessInfo.processInfo.environment["QIRAAT_TEST_ISOLATION"] == "1" {
                return nil
            }
#endif
            if let folder = store.bookmarkedFolder() {
                return folder
            }
            guard AppFeatures.iCloudSyncEnabled else { return nil }
            guard let ubiquityURL = FileManager.default.url(
                forUbiquityContainerIdentifier: "iCloud.com.shazlka.qiraat"
            )?.appendingPathComponent("Documents") else {
                return nil
            }
            return FileManager.default.fileExists(atPath: ubiquityURL.path) ? ubiquityURL : nil
        }
    }

    /// `<folder>/Backups`, created on demand; nil when no folder is available.
    public func backupsRoot() -> URL? {
        guard let folder = provider() else { return nil }
        let root = folder.appendingPathComponent("Backups", isDirectory: true)
        do {
            try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
            return root
        } catch {
            return nil
        }
    }

    public var isAvailable: Bool { provider() != nil }
}
