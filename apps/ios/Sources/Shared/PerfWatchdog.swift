#if DEBUG || PERF
import Foundation

final class PerfWatchdog: @unchecked Sendable {
    private static let shared = PerfWatchdog()
    private static let interval: DispatchTimeInterval = .milliseconds(25)
    private static let stallThresholdNanoseconds: UInt64 = 50_000_000
    private static let maximumFileSize: UInt64 = 5 * 1_024 * 1_024

    private let queue = DispatchQueue(label: "com.shazlka.qiraat.perf-watchdog", qos: .utility)
    private var timer: DispatchSourceTimer?
    private var pingOutstanding = false
    private var lastEvent = "unknown"
    private var lastScreen = "unknown"

    static func start() {
        shared.queue.async {
            shared.startOnQueue()
        }
    }

    static func note(_ name: StaticString) {
        let value = String(describing: name)
        shared.queue.async {
            shared.lastEvent = value
            if value.hasPrefix("screen.") {
                shared.lastScreen = value
            }
        }
    }

    private func startOnQueue() {
        guard timer == nil else { return }

        let timer = DispatchSource.makeTimerSource(queue: queue)
        timer.schedule(deadline: .now(), repeating: Self.interval, leeway: .milliseconds(2))
        timer.setEventHandler { [weak self] in
            self?.pingMainThread()
        }
        self.timer = timer
        timer.resume()
    }

    private func pingMainThread() {
        guard !pingOutstanding else { return }
        pingOutstanding = true
        let sentAt = DispatchTime.now().uptimeNanoseconds

        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            let answeredAt = DispatchTime.now().uptimeNanoseconds
            self.queue.async {
                self.mainThreadAnswered(sentAt: sentAt, answeredAt: answeredAt)
            }
        }
    }

    private func mainThreadAnswered(sentAt: UInt64, answeredAt: UInt64) {
        pingOutstanding = false
        let duration = answeredAt >= sentAt ? answeredAt - sentAt : 0
        guard duration > Self.stallThresholdNanoseconds else { return }

        let durationMilliseconds = duration / 1_000_000
        let timestamp = ISO8601DateFormatter().string(from: Date())
        let line = "\(timestamp)\t\(durationMilliseconds)ms\t\(lastScreen)\t\(lastEvent)\n"
        append(line)
    }

    private func append(_ line: String) {
        guard let data = line.data(using: .utf8),
              let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first else {
            return
        }

        let directory = documents.appendingPathComponent("PerfWatchdog", isDirectory: true)
        let dayFormatter = DateFormatter()
        dayFormatter.calendar = Calendar(identifier: .gregorian)
        dayFormatter.locale = Locale(identifier: "en_US_POSIX")
        dayFormatter.timeZone = .current
        dayFormatter.dateFormat = "yyyy-MM-dd"
        let day = dayFormatter.string(from: Date())
        let file = directory.appendingPathComponent("stalls-\(day).log")

        do {
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            if !FileManager.default.fileExists(atPath: file.path) {
                _ = FileManager.default.createFile(atPath: file.path, contents: nil)
            }

            let handle = try FileHandle(forWritingTo: file)
            defer { try? handle.close() }
            let size = try handle.seekToEnd()
            guard size + UInt64(data.count) <= Self.maximumFileSize else { return }
            try handle.write(contentsOf: data)
        } catch {
            // Performance diagnostics must never interfere with normal app use.
        }
    }
}
#endif
