import os

enum PerfSignpost {
    nonisolated private static let signposter = OSSignposter(subsystem: "com.shazlka.qiraat", category: "perf")

    nonisolated static func begin(_ name: StaticString) -> OSSignpostIntervalState {
        signposter.beginInterval(name)
    }

    nonisolated static func end(_ name: StaticString, _ state: OSSignpostIntervalState) {
        signposter.endInterval(name, state)
    }

    nonisolated static func event(_ name: StaticString) {
        signposter.emitEvent(name)
#if DEBUG || PERF
        PerfWatchdog.note(name)
#endif
    }
}
