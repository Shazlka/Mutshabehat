import AppFoundation
import Foundation
import MushafCore

public enum BackupReason: Sendable {
    case manual, debounced, background, launch
}

public struct BackupResult: Equatable, Sendable {
    public let createdAt: Date
    public let skipped: Bool
    public let files: [BackupFileEntry]

    public init(createdAt: Date, skipped: Bool, files: [BackupFileEntry]) {
        self.createdAt = createdAt
        self.skipped = skipped
        self.files = files
    }
}

public enum BackupError: LocalizedError, Equatable, Sendable {
    case folderUnavailable
    case verificationFailed(String)
    case writeFailed(String)

    public var errorDescription: String? {
        switch self {
        case .folderUnavailable:
            appLocalized("لا يوجد مجلد للنسخ الاحتياطي. اختر مجلدًا من تطبيق الملفات في إعدادات النسخ الاحتياطي.")
        case let .verificationFailed(name):
            "فشل التحقق من النسخة الاحتياطية (\(name)). لم يتغير شيء في النسخة السابقة."
        case let .writeFailed(detail):
            "تعذر كتابة النسخة الاحتياطية: \(detail)"
        }
    }
}

public struct SnapshotInfo: Identifiable, Equatable, Sendable {
    public var id: String { name }
    public let name: String
    public let url: URL
    public let createdAt: Date
    public let manifest: BackupManifest

    public init(name: String, url: URL, createdAt: Date, manifest: BackupManifest) {
        self.name = name
        self.url = url
        self.createdAt = createdAt
        self.manifest = manifest
    }
}

/// Backs up everything the app stores for the person: memorization (as a portable JSON document and a SQLite
/// snapshot), reading and Mutshabehat (SQLite snapshots) and the Qiraat archive, into a chosen Files folder.
/// A set is built in a staging folder, verified, and only then moved into place; the previous `latest` is
/// replaced only after the new set is complete. The work runs off the main actor.
@MainActor
@Observable
public final class BackupService {
    public struct Sources: Sendable {
        public var memorizationExport: @Sendable () throws -> MemorizationExport
        public var memorizationFileURL: URL
        public var readingFileURL: URL
        public var mutshabehatFileURL: URL
        /// The Qiraat archive (about 13 MB), or nil when there is no Qiraat store. It is rebuilt only on a
        /// manual backup or when it is missing from the folder, because the data rarely changes.
        public var qiraatArchive: (@Sendable () throws -> Data)?
        public var deviceID: String
        public var appVersion: String
        public var qiraatNotesFileURL: URL?

        public init(
            memorizationExport: @escaping @Sendable () throws -> MemorizationExport,
            memorizationFileURL: URL,
            readingFileURL: URL,
            mutshabehatFileURL: URL,
            qiraatArchive: (@Sendable () throws -> Data)? = nil,
            deviceID: String,
            appVersion: String = "1.0",
            qiraatNotesFileURL: URL? = nil
        ) {
            self.memorizationExport = memorizationExport
            self.memorizationFileURL = memorizationFileURL
            self.readingFileURL = readingFileURL
            self.mutshabehatFileURL = mutshabehatFileURL
            self.qiraatArchive = qiraatArchive
            self.deviceID = deviceID
            self.appVersion = appVersion
            self.qiraatNotesFileURL = qiraatNotesFileURL
        }

        public init(
            memorizationExport: @escaping @Sendable () throws -> MemorizationExport,
            memorizationDatabase: any BackupDatabasePort,
            readingDatabase: any BackupDatabasePort,
            mutshabehatDatabase: any BackupDatabasePort,
            qiraatArchive: (any QiraatArchivePort)? = nil,
            deviceID: String,
            appVersion: String = "1.0",
            qiraatNotesDatabase: (any BackupDatabasePort)? = nil
        ) {
            let archiveClosure: (@Sendable () throws -> Data)? = qiraatArchive.map { port in
                { @Sendable in try port.exportArchiveData() }
            }
            self.init(
                memorizationExport: memorizationExport,
                memorizationFileURL: memorizationDatabase.databaseURL,
                readingFileURL: readingDatabase.databaseURL,
                mutshabehatFileURL: mutshabehatDatabase.databaseURL,
                qiraatArchive: archiveClosure,
                deviceID: deviceID,
                appVersion: appVersion,
                qiraatNotesFileURL: qiraatNotesDatabase?.databaseURL
            )
        }
    }

    private let folder: BackupFolder
    private let sources: Sources
    private let now: @MainActor () -> Date
    private let calendar: Calendar
    private let defaults: UserDefaults
    private static let lastSuccessKey = "backup:last-success:v1"

    /// Test seam: runs on the staged set just before verification.
    public var beforeVerify: (@Sendable (URL) -> Void)?

    public private(set) var lastSuccess: Date?
    public private(set) var lastError: String?
    public private(set) var isRunning = false

    public init(
        folder: BackupFolder,
        sources: Sources,
        now: @escaping @MainActor () -> Date = { Date() },
        calendar: Calendar = .current,
        defaults: UserDefaults = .standard
    ) {
        self.folder = folder
        self.sources = sources
        self.now = now
        self.calendar = calendar
        self.defaults = defaults
        if let stored = defaults.object(forKey: Self.lastSuccessKey) as? Double {
            lastSuccess = Date(epochMilliseconds: Int64(stored))
        }
    }

    public func runBackup(reason: BackupReason) async throws -> BackupResult {
        let moment = now().normalizedToMilliseconds
        guard !isRunning else { return BackupResult(createdAt: moment, skipped: true, files: []) }
        guard let root = folder.backupsRoot() else {
            lastError = BackupError.folderUnavailable.localizedDescription
            throw BackupError.folderUnavailable
        }
        isRunning = true
        defer { isRunning = false }

        let worker = BackupWorker(
            root: root,
            sources: sources,
            reason: reason,
            now: moment,
            calendar: calendar,
            beforeVerify: beforeVerify
        )
        do {
            // Never overlaps a restore, which closes databases and deletes their -wal/-shm files.
            let result = try await StoreMaintenanceGate.shared.hold {
                try await Task.detached(priority: .utility) { try worker.run() }.value
            }
            lastSuccess = moment
            defaults.set(Double(moment.epochMilliseconds), forKey: Self.lastSuccessKey)
            lastError = nil
            return result
        } catch {
            lastError = error.localizedDescription
            throw error
        }
    }

    /// The memorization document alone, for the manual export when no backup folder is set up.
    public func memorizationExportData() throws -> Data { try sources.memorizationExport().encode() }

    /// The memorization document encoded off the main actor.
    public func memorizationExportDataAsync() async throws -> Data {
        let export = sources.memorizationExport
        return try await Task.detached(priority: .userInitiated) {
            try export().encode()
        }.value
    }

    /// Backup sets in the folder, newest first. Reads every history manifest on the calling thread; screens use
    /// `loadSnapshots()`. Nothing is cached, so a set written by a backup run is always in the next listing.
    public func listSnapshots() -> [SnapshotInfo] {
        Self.readSnapshots(folder: folder)
    }

    /// The same listing with the folder lookup and the manifest decoding done off the main actor.
    public func loadSnapshots() async -> [SnapshotInfo] {
        let folder = folder
        return await Task.detached(priority: .userInitiated) { Self.readSnapshots(folder: folder) }.value
    }

    private nonisolated static func readSnapshots(folder: BackupFolder) -> [SnapshotInfo] {
        guard let root = folder.backupsRoot() else { return [] }
        let history = root.appendingPathComponent("history")
        let names = (try? FileManager.default.contentsOfDirectory(atPath: history.path)) ?? []
        return names.compactMap { name -> SnapshotInfo? in
            let url = history.appendingPathComponent(name)
            guard let manifest = BackupWorker.loadManifest(in: url) else { return nil }
            return SnapshotInfo(name: name, url: url, createdAt: manifest.createdAt, manifest: manifest)
        }.sorted { $0.createdAt > $1.createdAt }
    }
}

struct BackupWorker: Sendable {
    let root: URL
    let sources: BackupService.Sources
    let reason: BackupReason
    let now: Date
    let calendar: Calendar
    let beforeVerify: (@Sendable (URL) -> Void)?

    private static func qiraatName(hash: String) -> String { "shared/qiraat-\(hash).qiraatdata" }
    private var sqliteSources: [(name: String, url: URL)] {
        var files: [(name: String, url: URL)] = [
            ("memorization.sqlite", sources.memorizationFileURL),
            ("reading.sqlite", sources.readingFileURL),
            ("mutshabehat.sqlite", sources.mutshabehatFileURL),
        ]
        if let url = sources.qiraatNotesFileURL { files.append(("qiraat-notes.sqlite", url)) }
        return files
    }

    static func loadManifest(in folder: URL) -> BackupManifest? {
        guard let data = try? Data(contentsOf: folder.appendingPathComponent("manifest.json")) else { return nil }
        return try? BackupCoding.decoder().decode(BackupManifest.self, from: data)
    }

    func run() throws -> BackupResult {
        let fileManager = FileManager.default
        let latestURL = root.appendingPathComponent("latest")
        let historyURL = root.appendingPathComponent("history")
        let sharedURL = root.appendingPathComponent("shared")
        removeStaleStaging()

        let previous = Self.loadManifest(in: latestURL)
        let staging = root.appendingPathComponent(".staging-\(UUID().uuidString)")
        try fileManager.createDirectory(at: staging, withIntermediateDirectories: true)
        defer { try? fileManager.removeItem(at: staging) }

        var entries: [BackupFileEntry] = []

        let export = try sources.memorizationExport()
        // A reinstall or a second device on the same folder starts empty and runs a launch backup at once. Retention
        // keeps only the newest set of each day, so an empty set written now would delete the real one. Only a person
        // asking for a backup (`.manual`) may replace a non-empty one with an empty store.
        let previousRows = previous?.files.first { $0.name == "memorization.json" }?.rowCount ?? 0
        if reason != .manual, export.records.isEmpty, export.batches.isEmpty, previousRows > 0 {
            return BackupResult(createdAt: now, skipped: true, files: previous?.files ?? [])
        }
        let exportData = try export.encode()
        try exportData.write(to: staging.appendingPathComponent("memorization.json"))
        entries.append(BackupFileEntry(
            name: "memorization.json",
            sha256: BackupHash.sha256Hex(exportData),
            size: exportData.count,
            rowCount: export.records.count
        ))

        var sqliteChanged = previous == nil
        for source in sqliteSources {
            let origin = source.url
            guard fileManager.fileExists(atPath: origin.path) else { continue }
            let target = staging.appendingPathComponent(source.name)
            do { try SQLiteSnapshot.copy(from: origin, to: target) } catch {
                throw BackupError.writeFailed("\(source.name): \(error.localizedDescription)")
            }
            let hash = try BackupHash.sha256Hex(ofFileAt: target)
            let size = (try? fileManager.attributesOfItem(atPath: target.path)[.size] as? Int) ?? 0
            let rows = SQLiteFile.totalRowCount(ofStagedCopyAt: target)
            entries.append(BackupFileEntry(name: source.name, sha256: hash, size: size, rowCount: rows))
            if previous?.files.first(where: { $0.name == source.name })?.sha256 != hash { sqliteChanged = true }
        }

        // The same guard for the other stores: a fresh install must not replace a set that holds the person's reading,
        // bookmarks, groups or notes with empty databases.
        if reason != .manual {
            var before: [String: Int] = [:]
            var after: [String: Int] = [:]
            for entry in entries where entry.name.hasSuffix(".sqlite") {
                if let rows = entry.rowCount { after[entry.name] = rows }
                if let old = previous?.files.first(where: { $0.name == entry.name })?.rowCount { before[entry.name] = old }
            }
            if BackupRegressionGuard.regressed(previous: before, current: after) {
                return BackupResult(createdAt: now, skipped: true, files: previous?.files ?? [])
            }
        }

        var qiraatEntry = previous?.files.first { $0.name.hasPrefix("shared/qiraat") }
        var newQiraatData: Data?
        let previousSharedFile = qiraatEntry.map { root.appendingPathComponent($0.name) }
        let archiveIsValid = qiraatEntry != nil &&
            previousSharedFile.flatMap { try? BackupHash.sha256Hex(ofFileAt: $0) } == qiraatEntry?.sha256
        if let makeArchive = sources.qiraatArchive, reason == .manual || !archiveIsValid {
            let data = try makeArchive()
            let hash = BackupHash.sha256Hex(data)
            let name = Self.qiraatName(hash: hash)
            let existingHash = try? BackupHash.sha256Hex(ofFileAt: root.appendingPathComponent(name))
            if hash != qiraatEntry?.sha256 || existingHash != hash {
                newQiraatData = data
                qiraatEntry = BackupFileEntry(name: name, sha256: hash, size: data.count, rowCount: nil)
            }
        }
        if let qiraatEntry { entries.append(qiraatEntry) }

        if !sqliteChanged, newQiraatData == nil, previous != nil {
            return BackupResult(createdAt: now, skipped: true, files: previous?.files ?? [])
        }

        beforeVerify?(staging)
        try verify(entries: entries, in: staging)

        let manifest = BackupManifest(createdAt: now, deviceID: sources.deviceID, appVersion: sources.appVersion, files: entries)
        try BackupCoding.encoder().encode(manifest).write(to: staging.appendingPathComponent("manifest.json"))

        if let data = newQiraatData, let qiraatEntry {
            try coordinated(writingTo: sharedURL) {
                try fileManager.createDirectory(at: sharedURL, withIntermediateDirectories: true)
                let temporary = sharedURL.appendingPathComponent(".qiraat-\(UUID().uuidString)")
                try data.write(to: temporary)
                let sharedFile = root.appendingPathComponent(qiraatEntry.name)
                if fileManager.fileExists(atPath: sharedFile.path) {
                    if try BackupHash.sha256Hex(ofFileAt: sharedFile) == qiraatEntry.sha256 {
                        try fileManager.removeItem(at: temporary)
                    } else {
                        _ = try fileManager.replaceItemAt(sharedFile, withItemAt: temporary)
                    }
                } else {
                    try fileManager.moveItem(at: temporary, to: sharedFile)
                }
                guard try BackupHash.sha256Hex(ofFileAt: sharedFile) == qiraatEntry.sha256 else {
                    throw BackupError.verificationFailed(qiraatEntry.name)
                }
            }
        }

        let name = uniqueFolderName(in: historyURL)
        let placed = historyURL.appendingPathComponent(name)
        try coordinated(writingTo: historyURL) {
            try fileManager.createDirectory(at: historyURL, withIntermediateDirectories: true)
            try fileManager.moveItem(at: staging, to: placed)
        }

        try coordinated(writingTo: latestURL) {
            let temporary = root.appendingPathComponent(".latest-\(UUID().uuidString)")
            try fileManager.copyItem(at: placed, to: temporary)
            if fileManager.fileExists(atPath: latestURL.path) {
                _ = try fileManager.replaceItemAt(latestURL, withItemAt: temporary)
            } else {
                try fileManager.moveItem(at: temporary, to: latestURL)
            }
        }

        applyRetention(in: historyURL)
        pruneUnusedQiraatArchives(in: sharedURL, history: historyURL, latest: latestURL)
        return BackupResult(createdAt: now, skipped: false, files: entries)
    }

    // MARK: Verification

    private func verify(entries: [BackupFileEntry], in staging: URL) throws {
        for entry in entries where !entry.name.hasPrefix("shared/") {
            let file = staging.appendingPathComponent(entry.name)
            guard let hash = try? BackupHash.sha256Hex(ofFileAt: file), hash == entry.sha256 else {
                throw BackupError.verificationFailed(entry.name)
            }
            if entry.name.hasSuffix(".sqlite"), !SQLiteSnapshot.integrityCheck(at: file) {
                throw BackupError.verificationFailed(entry.name)
            }
            if entry.name == "memorization.json" {
                guard let data = try? Data(contentsOf: file), (try? MemorizationExport.decode(data)) != nil else {
                    throw BackupError.verificationFailed(entry.name)
                }
            }
        }
    }

    // MARK: Folder names and retention

    private func formatter() -> DateFormatter {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.calendar = calendar
        formatter.timeZone = calendar.timeZone
        formatter.dateFormat = "yyyyMMdd-HHmmss"
        return formatter
    }

    private func uniqueFolderName(in history: URL) -> String {
        let base = formatter().string(from: now)
        var name = base
        var counter = 0
        while FileManager.default.fileExists(atPath: history.appendingPathComponent(name).path) {
            counter += 1
            name = "\(base)-\(counter)"
        }
        return name
    }

    private func applyRetention(in history: URL) {
        let fileManager = FileManager.default
        let formatter = formatter()
        let names = ((try? fileManager.contentsOfDirectory(atPath: history.path)) ?? []).sorted()
        let dated = names.compactMap { name -> (date: Date, name: String)? in
            guard let date = formatter.date(from: String(name.prefix(15))) else { return nil }
            return (date, name)
        }
        var doomed = RetentionPlanner.datesToDelete(existing: dated.map(\.date), now: now, keepDays: 14, calendar: calendar)
        for entry in dated {
            guard let position = doomed.firstIndex(of: entry.date) else { continue }
            doomed.remove(at: position)
            try? coordinated(writingTo: history) { try fileManager.removeItem(at: history.appendingPathComponent(entry.name)) }
        }
    }

    private func pruneUnusedQiraatArchives(in shared: URL, history: URL, latest: URL) {
        let fileManager = FileManager.default
        guard let names = try? fileManager.contentsOfDirectory(atPath: history.path),
              let latestManifest = Self.loadManifest(in: latest) else { return }
        var referenced = Set(latestManifest.files.map(\.name))
        for name in names {
            guard let manifest = Self.loadManifest(in: history.appendingPathComponent(name)) else { return }
            referenced.formUnion(manifest.files.map(\.name))
        }
        for name in (try? fileManager.contentsOfDirectory(atPath: shared.path)) ?? []
            where name.hasPrefix("qiraat-") && name.hasSuffix(".qiraatdata") {
            guard !referenced.contains("shared/\(name)") else { continue }
            try? coordinated(writingTo: shared) { try fileManager.removeItem(at: shared.appendingPathComponent(name)) }
        }
    }

    private func removeStaleStaging() {
        let fileManager = FileManager.default
        for name in (try? fileManager.contentsOfDirectory(atPath: root.path)) ?? []
            where name.hasPrefix(".staging-") || name.hasPrefix(".latest-") {
            let url = root.appendingPathComponent(name)
            let modified = (try? fileManager.attributesOfItem(atPath: url.path)[.modificationDate] as? Date) ?? .distantPast
            if now.timeIntervalSince(modified) > 3_600 { try? fileManager.removeItem(at: url) }
        }
    }

    private func coordinated(writingTo url: URL, _ body: () throws -> Void) throws {
        var coordinationError: NSError?
        var thrown: Error?
        NSFileCoordinator().coordinate(writingItemAt: url, options: .forMerging, error: &coordinationError) { _ in
            do { try body() } catch { thrown = error }
        }
        if let failure = coordinationError ?? thrown {
            throw BackupError.writeFailed(failure.localizedDescription)
        }
    }
}
