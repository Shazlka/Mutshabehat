import AppFoundation
import Foundation

/// Builds the app's `BackupController`. DEBUG builds can point it at no folder or a temporary one
/// (`-backup-folder none|temp`) so UI tests never touch the real iCloud Drive backups.
@MainActor
public enum BackupRuntime {
    public static func resolvedLaunchConfiguration(
        defaultFolder: BackupFolder = .iCloud,
        defaultDefaults: UserDefaults = .standard
    ) -> (folder: BackupFolder, defaults: UserDefaults) {
#if DEBUG
        let arguments = ProcessInfo.processInfo.arguments
        if let position = arguments.firstIndex(of: "-backup-folder"), arguments.indices.contains(position + 1) {
            let defaults = UserDefaults(suiteName: "backup-ui-\(UUID().uuidString)") ?? .standard
            switch arguments[position + 1] {
            case "none":
                return (BackupFolder(provider: { nil }), defaults)
            default:
                let url = FileManager.default.temporaryDirectory.appendingPathComponent("backup-ui-\(UUID().uuidString)", isDirectory: true)
                try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
                return (BackupFolder(provider: { url }), defaults)
            }
        }
#endif
        return (defaultFolder, defaultDefaults)
    }

    public static func makeController(
        sources: BackupService.Sources,
        targets: RestoreService.Targets,
        appVersion: String = "1.0",
        bundleConfig: AppBundleConfig? = nil,
        folder: BackupFolder = .iCloud,
        folderStore: BookmarkedFolderStore? = nil,
        defaults: UserDefaults = .standard,
        safetyDirectory: URL? = nil,
        reloadHooks: RestoreReloadHooks = RestoreReloadHooks()
    ) -> BackupController {
        let resolved = resolvedLaunchConfiguration(defaultFolder: folder, defaultDefaults: defaults)
        return BackupController(
            sources: sources,
            targets: targets,
            folder: resolved.folder,
            folderStore: folderStore,
            appVersion: bundleConfig?.appVersion ?? appVersion,
            defaults: resolved.defaults,
            safetyDirectory: safetyDirectory,
            reloadHooks: reloadHooks
        )
    }
}
