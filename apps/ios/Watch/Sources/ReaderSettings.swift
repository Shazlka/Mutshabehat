import Foundation
import Observation

/// Reading position and reading preferences, kept on the watch only (no account, no sync).
@MainActor
@Observable
final class ReaderSettings {
    static let sizes: [CGFloat] = [22, 28, 34]

    private let defaults: UserDefaults
    var position: WatchPosition { didSet { save() } }
    var sizeIndex: Int { didSet { defaults.set(sizeIndex, forKey: "sizeIndex") } }
    /// Auto-scroll speed in points per second; 0 means off by default.
    var autoSpeed: Double { didSet { defaults.set(autoSpeed, forKey: "autoSpeed") } }

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        if let data = defaults.data(forKey: "position"),
           let p = try? JSONDecoder().decode(WatchPosition.self, from: data) {
            position = p
        } else {
            position = .start
        }
        let size = defaults.object(forKey: "sizeIndex") as? Int ?? 1
        sizeIndex = min(max(size, 0), Self.sizes.count - 1)
        let speed = defaults.object(forKey: "autoSpeed") as? Double ?? 12
        autoSpeed = min(max(speed, 4), 60)
    }

    var fontSize: CGFloat { Self.sizes[sizeIndex] }

    private func save() {
        if let data = try? JSONEncoder().encode(position) { defaults.set(data, forKey: "position") }
    }
}
