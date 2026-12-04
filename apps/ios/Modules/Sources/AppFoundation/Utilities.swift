import Foundation
import MushafCore
import Observation
import UIKit

/// Names that come out of a backup manifest are joined onto a folder path. Anything that could climb out of that
/// folder is refused before a file is touched.
public enum ManifestNameGuard: Sendable {
    public nonisolated static func isSafe(_ name: String) -> Bool {
        !name.isEmpty && !name.contains("..") && !name.hasPrefix("/") && !name.contains("\\")
    }
}

/// How long typing must pause before a search runs.
public enum SearchDebounce: Sendable {
    public static let interval: Duration = .milliseconds(250)
}

/// Runs the latest scheduled piece of work after a pause and drops the ones scheduled before it, so a search field
/// that fires on every keystroke starts one search per pause, not one per letter.
@MainActor
public final class Debouncer {
    private var task: Task<Void, Never>?

    public init() {}

    /// Replaces any work still waiting (or running) with `work`, which starts after `delay` unless replaced again.
    public func schedule(after delay: Duration = SearchDebounce.interval, _ work: @escaping @MainActor () async -> Void) {
        task?.cancel()
        task = Task { @MainActor in
            do { try await Task.sleep(for: delay) } catch { return }
            guard !Task.isCancelled else { return }
            await work()
        }
    }

    public func cancel() {
        task?.cancel()
        task = nil
    }
}

/// Says "run" the first time it sees a key and each time the key changes, "skip" for a repeat; `reset` makes the next
/// key run again. For work that several setters ask for in one pass but that needs doing once per state.
public struct ChangeGate<Key: Equatable> {
    private var last: Key?

    public init() {}

    public mutating func shouldRun(_ key: Key) -> Bool {
        if last == key { return false }
        last = key
        return true
    }

    public mutating func reset() { last = nil }
}

extension ChangeGate: Sendable where Key: Sendable {}

/// Remembers one computed value together with the key it was computed for, and hands it back only for that key.
/// A view that cannot write state while it draws reads it with `value(for:)` and refreshes it with `store` from a
/// handler, so a stale value is never shown: a different key is a miss.
public struct KeyedCache<Key: Equatable, Value> {
    private var entry: (key: Key, value: Value)?

    public init() {}

    public func value(for key: Key) -> Value? {
        guard let entry, entry.key == key else { return nil }
        return entry.value
    }

    public mutating func store(_ value: Value, for key: Key) { entry = (key, value) }

    public mutating func clear() { entry = nil }
}

extension KeyedCache: Sendable where Key: Sendable, Value: Sendable {}

/// The one place an App Intent hands the reader a destination. A running reader watches `pendingPage`; a cold launch
/// starts at the saved reading position, which `open(page:)` also moves.
@MainActor
@Observable
public final class AppIntentRouter {
    public static let shared = AppIntentRouter()

    /// The page the reader should show next; the reader takes it with `takePendingPage()`.
    public private(set) var pendingPage: Int?

    @ObservationIgnored private let defaults: UserDefaults

    public init(defaults: UserDefaults = .standard) { self.defaults = defaults }

    public func open(page: Int) {
        let target = clampPage(page)
        ReadingPosition(defaults: defaults).page = target
        pendingPage = target
    }

    /// «Continue reading»: the app opens where the reader left off, which is what a launch already does.
    public func continueReading() {}

    public func takePendingPage() -> Int? {
        defer { pendingPage = nil }
        return pendingPage
    }
}

/// The reader's haptic feedback. Generators are kept and prepared so a tick lands with the touch instead of
/// after the Taptic Engine spins up. UIKit generators must be driven from the main actor.
@MainActor
public enum Haptics {
    private static let impact = UIImpactFeedbackGenerator(style: .medium)
    private static let selection = UISelectionFeedbackGenerator()
    private static let notification = UINotificationFeedbackGenerator()

    /// Spins the Taptic Engine up before a touch that will tick (the footer menus).
    public static func prepare() {
        selection.prepare()
        impact.prepare()
        notification.prepare()
    }

    /// A firm tap: a Qiraat-marked word was pressed and its details are opening.
    public static func wordPress() {
        impact.impactOccurred()
        impact.prepare()
    }

    /// A light tick: the finger moved onto another row of a menu.
    public static func selectionChanged() {
        selection.selectionChanged()
        selection.prepare()
    }

    /// A menu coming up under the finger.
    public static func menuOpened() {
        impact.impactOccurred(intensity: 0.7)
        impact.prepare()
    }

    /// A row of a menu was chosen.
    public static func rowChosen() {
        impact.impactOccurred()
        impact.prepare()
    }

    public static func notify(_ type: UINotificationFeedbackGenerator.FeedbackType) {
        notification.notificationOccurred(type)
        notification.prepare()
    }

    public static func success() { notify(.success) }
    public static func warning() { notify(.warning) }
    public static func error() { notify(.error) }
}
