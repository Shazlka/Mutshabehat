import Foundation

public enum AppFeatures: Sendable {
#if DEBUG
    public static let iCloudSyncEnabled = true
#else
    public static let iCloudSyncEnabled = false
#endif
}

/// The launch-argument hooks the UI tests use (`-page`, `-show-chrome`, `-open-…`). They exist in DEBUG builds only: a
/// Release build ignores every one of them, so a launch argument cannot move or open anything in a shipped app.
public enum LaunchHooks: Sendable {
#if DEBUG
    public static func has(_ flag: String) -> Bool { CommandLine.arguments.contains(flag) }

    public static func intValue(after flag: String) -> Int? {
        guard let idx = CommandLine.arguments.firstIndex(of: flag),
              CommandLine.arguments.indices.contains(idx + 1) else { return nil }
        return Int(CommandLine.arguments[idx + 1])
    }
#else
    public static func has(_ flag: String) -> Bool { false }
    public static func intValue(after flag: String) -> Int? { nil }
#endif
}

// MARK: - Notifications

public extension Notification.Name {
    static let mutshabehatDatabaseDidUpdate = Notification.Name("mutshabehatDatabaseDidUpdate")
    static let qiraatDatabaseDidUpdate = Notification.Name("qiraatDatabaseDidUpdate")
    static let readingDatabaseDidUpdate = Notification.Name("readingDatabaseDidUpdate")
    static let iCloudSyncStatusDidChange = Notification.Name("iCloudSyncStatusDidChange")
    /// A page's Qiraat data changed after a live fetch; `userInfo["page"]` is the page number.
    static let qiraatPageDidChange = Notification.Name("qiraatPageDidChange")
    /// Mutoon verses or symbols changed after a live fetch.
    static let mutoonDidChange = Notification.Name("mutoonDidChange")
}
