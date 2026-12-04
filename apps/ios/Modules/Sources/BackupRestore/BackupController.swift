import AppFoundation
import Foundation
import SwiftUI
import UIKit

/// Callbacks run on the main actor after a restore or JSON import mutates the underlying stores.
public struct RestoreReloadHooks: Sendable {
    public var reloadMemorization: @MainActor () -> Void
    public var reloadReading: @MainActor () -> Void
    public var reloadQiraatNotes: @MainActor () -> Void
    public var reloadMutshabehat: @MainActor () -> Void

    public init(
        reloadMemorization: @escaping @MainActor () -> Void = {},
        reloadReading: @escaping @MainActor () -> Void = {},
        reloadQiraatNotes: @escaping @MainActor () -> Void = {},
        reloadMutshabehat: @escaping @MainActor () -> Void = {}
    ) {
        self.reloadMemorization = reloadMemorization
        self.reloadReading = reloadReading
        self.reloadQiraatNotes = reloadQiraatNotes
        self.reloadMutshabehat = reloadMutshabehat
    }
}

/// Wires the backup and restore services to narrow store ports/callbacks and decides when a backup runs:
/// 30 seconds after the last change, when the app goes to the background, and at launch when the last one is over a day old.
@MainActor
@Observable
public final class BackupController {
    public static let debounce: Duration = .seconds(30)
    public static let staleAfter: TimeInterval = 7 * 86_400

    public let service: BackupService
    public let folder: BackupFolder
    public let folderStore: BookmarkedFolderStore

    private let targets: RestoreService.Targets
    private let safetyDirectory: URL
    private let reloadHooks: RestoreReloadHooks
    private let now: @MainActor () -> Date
    private let calendar: Calendar
    private var pending: Task<Void, Never>?

    public private(set) var folderAvailable: Bool

    public init(
        sources: BackupService.Sources,
        targets: RestoreService.Targets,
        folder: BackupFolder = .iCloud,
        folderStore: BookmarkedFolderStore? = nil,
        appVersion: String? = nil,
        defaults: UserDefaults = .standard,
        safetyDirectory: URL? = nil,
        reloadHooks: RestoreReloadHooks = RestoreReloadHooks(),
        now: @escaping @MainActor () -> Date = { Date() },
        calendar: Calendar = .current
    ) {
        self.folder = folder
        self.folderStore = folderStore ?? folder.bookmarkStore ?? BackupFolder.defaultBookmarkStore
        self.targets = targets
        self.safetyDirectory = safetyDirectory ?? FileManager.default
            .urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("BackupSafetyCopies", isDirectory: true)
        self.reloadHooks = reloadHooks
        self.now = now
        self.calendar = calendar
        self.folderAvailable = folder.isAvailable

        var resolvedSources = sources
        if let appVersion {
            resolvedSources.appVersion = appVersion
        }
        self.service = BackupService(
            folder: folder,
            sources: resolvedSources,
            now: now,
            calendar: calendar,
            defaults: defaults
        )
    }

    public convenience init(
        sources: BackupService.Sources,
        targets: RestoreService.Targets,
        bundleConfig: AppBundleConfig,
        folder: BackupFolder = .iCloud,
        folderStore: BookmarkedFolderStore? = nil,
        defaults: UserDefaults = .standard,
        safetyDirectory: URL? = nil,
        reloadHooks: RestoreReloadHooks = RestoreReloadHooks(),
        now: @escaping @MainActor () -> Date = { Date() },
        calendar: Calendar = .current
    ) {
        self.init(
            sources: sources,
            targets: targets,
            folder: folder,
            folderStore: folderStore,
            appVersion: bundleConfig.appVersion,
            defaults: defaults,
            safetyDirectory: safetyDirectory,
            reloadHooks: reloadHooks,
            now: now,
            calendar: calendar
        )
    }

    public var lastSuccess: Date? { service.lastSuccess }
    public var lastError: String? { service.lastError }
    public var isRunning: Bool { service.isRunning }

    /// A banner on the dashboard when backups are not working: no folder, or none for over seven days.
    public var needsAttention: Bool {
        if !folder.isAvailable { return true }
        guard let last = service.lastSuccess else { return true }
        return now().timeIntervalSince(last) > Self.staleAfter
    }

    public func refreshFolder() {
        let available = folder.isAvailable
        if available != folderAvailable { folderAvailable = available }
    }

    public func selectFolder(url: URL) throws {
        try folderStore.setCustomFolder(url: url)
        refreshFolder()
    }

    public func clearFolder() {
        folderStore.clearCustomFolder()
        refreshFolder()
    }

    // MARK: Triggers

    public func dataChanged() {
        pending?.cancel()
        pending = Task { [weak self] in
            try? await Task.sleep(for: Self.debounce)
            guard !Task.isCancelled else { return }
            await self?.run(.debounced)
        }
    }

    public func scenePhaseChanged(_ phase: ScenePhase) {
        switch phase {
        case .background:
            pending?.cancel()
            // Going to the background twice must not forget the first task: end it before keeping the new id.
            endBackgroundTask()
            let taskID = UIApplication.shared.beginBackgroundTask(withName: "memorization-backup") { [weak self] in
                self?.endBackgroundTask()
            }
            backgroundTaskID = taskID
            Task { [weak self] in
                await self?.run(.background)
                self?.endBackgroundTask(ifCurrent: taskID)
            }
        case .active:
            launchCheck()
        default: break
        }
    }

    private var backgroundTaskID: UIBackgroundTaskIdentifier = .invalid

    /// Ends the open background task. With `ifCurrent`, only when that is still the open one, so a finished run
    /// cannot end the task of a later background transition.
    private func endBackgroundTask(ifCurrent expected: UIBackgroundTaskIdentifier? = nil) {
        guard backgroundTaskID != .invalid else { return }
        if let expected, expected != backgroundTaskID { return }
        let taskID = backgroundTaskID
        backgroundTaskID = .invalid
        UIApplication.shared.endBackgroundTask(taskID)
    }

    private var didLaunchCheck = false
    public func launchCheck() {
        guard !didLaunchCheck else { return }
        didLaunchCheck = true
        if let last = service.lastSuccess, now().timeIntervalSince(last) < 86_400 { return }
        Task { await run(.launch) }
    }

    @discardableResult
    public func run(_ reason: BackupReason) async -> BackupResult? {
        guard folder.isAvailable else { refreshFolder(); return nil }
        refreshFolder()
        return try? await service.runBackup(reason: reason)
    }

    /// The manual button: errors are shown to the person.
    public func backupNow() async throws -> BackupResult {
        refreshFolder()
        return try await service.runBackup(reason: .manual)
    }

    // MARK: Restore

    public func makeRestoreService() throws -> RestoreService {
        guard let root = folder.backupsRoot() else { throw BackupError.folderUnavailable }
        return RestoreService(
            backupsRoot: root,
            targets: targets,
            safetyDirectory: safetyDirectory,
            now: now,
            calendar: calendar
        )
    }

    /// After a restore or import changed what the stores hold.
    public func didRestore() {
        reloadHooks.reloadMemorization()
        reloadHooks.reloadReading()
        reloadHooks.reloadQiraatNotes()
        reloadHooks.reloadMutshabehat()
        NotificationCenter.default.post(name: .readingDatabaseDidUpdate, object: nil)
        NotificationCenter.default.post(name: .mutshabehatDatabaseDidUpdate, object: nil)
    }
}
