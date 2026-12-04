import AppFoundation
@testable import BackupRestore
import Foundation
import MushafCore
import SQLite3
import XCTest

private final class TestDatabasePort: BackupDatabasePort, @unchecked Sendable {
    let databaseURL: URL
    private let lock = NSLock()
    private(set) var closeCount = 0
    private(set) var reopenCount = 0

    init(url: URL) {
        self.databaseURL = url
    }

    func closeConnection() {
        lock.lock()
        closeCount += 1
        lock.unlock()
    }

    func reopenConnection() throws {
        lock.lock()
        reopenCount += 1
        lock.unlock()
    }
}

private final class TestQiraatArchivePort: QiraatArchivePort, @unchecked Sendable {
    private let lock = NSLock()
    private var archiveData: Data
    private(set) var exportCalls = 0
    @MainActor private(set) var installedPayloads: [Data] = []

    init(data: Data = Data("qiraat-archive-v1".utf8)) {
        self.archiveData = data
    }

    func exportArchiveData() throws -> Data {
        lock.lock()
        defer { lock.unlock() }
        exportCalls += 1
        return archiveData
    }

    @MainActor
    func installArchiveData(_ data: Data) throws {
        installedPayloads.append(data)
    }
}

@MainActor
private final class MainActorRecorder<Value> {
    private(set) var items: [Value] = []

    func append(_ value: Value) {
        items.append(value)
    }
}

private final class NotificationFlag: @unchecked Sendable {
    private let lock = NSLock()
    private var value = false

    var isSet: Bool {
        lock.lock()
        defer { lock.unlock() }
        return value
    }

    func mark() {
        lock.lock()
        value = true
        lock.unlock()
    }
}

@MainActor
final class BackupRestoreTests: XCTestCase {
    private var baseDirectory: URL!
    private var dataDirectory: URL!
    private var folderDirectory: URL!
    private var safetyDirectory: URL!
    private let clock = Date(epochMilliseconds: 1_790_000_000_000)
    private let calendar: Calendar = {
        var value = Calendar(identifier: .gregorian)
        value.timeZone = TimeZone(identifier: "UTC")!
        return value
    }()

    override func setUp() async throws {
        try await super.setUp()
        baseDirectory = FileManager.default.temporaryDirectory
            .appendingPathComponent("BackupRestoreTests-\(UUID().uuidString)", isDirectory: true)
        dataDirectory = baseDirectory.appendingPathComponent("data", isDirectory: true)
        folderDirectory = baseDirectory.appendingPathComponent("files-folder", isDirectory: true)
        safetyDirectory = baseDirectory.appendingPathComponent("safety", isDirectory: true)
        for dir in [baseDirectory!, dataDirectory!, folderDirectory!, safetyDirectory!] {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        }
        for name in ["memorization", "reading", "mutshabehat", "qiraat-notes"] {
            try makeSQLiteFile(named: name, rows: 3)
        }
    }

    override func tearDown() async throws {
        try? FileManager.default.removeItem(at: baseDirectory)
        try await super.tearDown()
    }

    // MARK: - Helpers

    private func dbURL(_ name: String) -> URL {
        dataDirectory.appendingPathComponent("\(name).sqlite")
    }

    private func makeSQLiteFile(named name: String, rows: Int) throws {
        var handle: OpaquePointer?
        XCTAssertEqual(sqlite3_open(dbURL(name).path, &handle), SQLITE_OK)
        sqlite3_exec(handle, "PRAGMA journal_mode = WAL; CREATE TABLE IF NOT EXISTS t (x INTEGER);", nil, nil, nil)
        for i in 0..<rows {
            sqlite3_exec(handle, "INSERT INTO t VALUES (\(i));", nil, nil, nil)
        }
        sqlite3_close(handle)
    }

    private func sampleExport(count: Int = 2) -> MemorizationExport {
        var records: [AyahMemorizationRecord] = []
        for idx in 0..<count {
            var record = AyahMemorizationRecord.blank(AyahKey(surah: 1, ayah: idx + 1), now: clock)
            record.status = .mastered
            records.append(record)
        }
        return MemorizationExport(
            exportedAt: clock,
            deviceID: "test-device",
            records: records,
            batches: [],
            events: [],
            goals: [],
            meta: [:]
        )
    }

    private func makeBookmarkedStore(suite: String) throws -> BookmarkedFolderStore {
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        addTeardownBlock { defaults.removePersistentDomain(forName: suite) }
        return BookmarkedFolderStore(defaults: defaults) { url in
            ScopedFolderLease(url: url, startAccess: { _ in true }, stopAccess: { _ in })
        }
    }

    // MARK: - Tests

    func testBackupFolderResolutionWithBookmarkedFolderStore() throws {
        XCTAssertEqual(BookmarkedFolderStore.defaultBookmarkKey, "icloud:sync:folder_bookmark")
        let suite = "backup-folder-\(UUID().uuidString)"
        let store = try makeBookmarkedStore(suite: suite)
        let folder = BackupFolder(bookmarkStore: store)

        XCTAssertFalse(folder.isAvailable)
        XCTAssertNil(folder.backupsRoot())

        try store.setCustomFolder(url: folderDirectory)
        XCTAssertTrue(folder.isAvailable)
        let root = try XCTUnwrap(folder.backupsRoot())
        XCTAssertEqual(
            root.standardizedFileURL.path,
            folderDirectory.appendingPathComponent("Backups").standardizedFileURL.path
        )
        XCTAssertTrue(FileManager.default.fileExists(atPath: root.path))

        store.clearCustomFolder()
        XCTAssertFalse(folder.isAvailable)
        XCTAssertNil(folder.backupsRoot())
    }

    func testBackgroundJSONExportImportRoundTrip() async throws {
        let mergedExports = MainActorRecorder<MemorizationExport>()
        let replacedExports = MainActorRecorder<MemorizationExport>()
        let export = sampleExport(count: 3)
        let fixedClock = clock

        let memPort = TestDatabasePort(url: dbURL("memorization"))
        let readingPort = TestDatabasePort(url: dbURL("reading"))
        let mutshabehatPort = TestDatabasePort(url: dbURL("mutshabehat"))

        let targets = RestoreService.Targets(
            memorizationCurrentExport: { export },
            memorizationMerge: { mergedExports.append($0) },
            memorizationReplace: { replacedExports.append($0) },
            memorizationDatabase: memPort,
            readingDatabase: readingPort,
            mutshabehatDatabase: mutshabehatPort,
            readingImport: { _ in },
            mutshabehatImport: { _ in }
        )

        let restoreService = RestoreService(
            backupsRoot: folderDirectory.appendingPathComponent("Backups"),
            targets: targets,
            safetyDirectory: safetyDirectory,
            now: { fixedClock },
            calendar: calendar
        )

        let exportedData = try await restoreService.exportJSONAsync()
        let exportedFileURL = try await BackupSettingsView.writeExportJSON(
            exportedData,
            directory: baseDirectory,
            timestamp: 1_790_000_000
        )
        XCTAssertEqual(exportedFileURL.lastPathComponent, "memorization-1790000000.json")

        let loadedData = try await BackupSettingsView.loadAndValidateJSON(from: exportedFileURL)
        XCTAssertEqual(loadedData, exportedData)

        try await restoreService.importJSONAsync(loadedData, mode: .merge)
        XCTAssertEqual(mergedExports.items.count, 1)
        XCTAssertEqual(mergedExports.items.first?.records.count, 3)

        try await restoreService.importJSONAsync(loadedData, mode: .replace)
        XCTAssertEqual(replacedExports.items.count, 1)
        XCTAssertEqual(replacedExports.items.first?.records.count, 3)

        let badURL = baseDirectory.appendingPathComponent("invalid.json")
        try Data("not-valid-json".utf8).write(to: badURL)
        do {
            _ = try await BackupSettingsView.loadAndValidateJSON(from: badURL)
            XCTFail("Expected invalid JSON to throw")
        } catch {
            XCTAssertEqual(mergedExports.items.count, 1)
        }
    }

    func testBackupServiceAndRestoreServicePortOrchestration() async throws {
        let suite = "backup-ports-\(UUID().uuidString)"
        let store = try makeBookmarkedStore(suite: suite)
        try store.setCustomFolder(url: folderDirectory)
        let folder = BackupFolder(bookmarkStore: store)
        let fixedClock = clock

        let memPort = TestDatabasePort(url: dbURL("memorization"))
        let readingPort = TestDatabasePort(url: dbURL("reading"))
        let mutshabehatPort = TestDatabasePort(url: dbURL("mutshabehat"))
        let notesPort = TestDatabasePort(url: dbURL("qiraat-notes"))
        let qiraatPort = TestQiraatArchivePort()

        let export = sampleExport(count: 2)
        let sources = BackupService.Sources(
            memorizationExport: { export },
            memorizationDatabase: memPort,
            readingDatabase: readingPort,
            mutshabehatDatabase: mutshabehatPort,
            qiraatArchive: qiraatPort,
            deviceID: "dev-1",
            appVersion: "2.5.0",
            qiraatNotesDatabase: notesPort
        )

        let testDefaultsSuite = "backup-service-\(UUID().uuidString)"
        let testDefaults = try XCTUnwrap(UserDefaults(suiteName: testDefaultsSuite))
        addTeardownBlock { testDefaults.removePersistentDomain(forName: testDefaultsSuite) }

        let backupService = BackupService(
            folder: folder,
            sources: sources,
            now: { fixedClock },
            calendar: calendar,
            defaults: testDefaults
        )

        let verifyFlag = NotificationFlag()
        backupService.beforeVerify = { _ in verifyFlag.mark() }

        let backupResult = try await backupService.runBackup(reason: .manual)
        XCTAssertFalse(backupResult.skipped)
        XCTAssertTrue(verifyFlag.isSet)
        XCTAssertEqual(qiraatPort.exportCalls, 1)

        let snapshots = await backupService.loadSnapshots()
        XCTAssertEqual(snapshots.count, 1)
        let snapshot = try XCTUnwrap(snapshots.first)
        XCTAssertEqual(snapshot.manifest.appVersion, "2.5.0")

        let events = MainActorRecorder<String>()
        let targets = RestoreService.Targets(
            memorizationCurrentExport: { export },
            memorizationMerge: { events.append("memo.merge:\($0.records.count)") },
            memorizationReplace: { events.append("memo.replace:\($0.records.count)") },
            memorizationDatabase: memPort,
            readingDatabase: readingPort,
            mutshabehatDatabase: mutshabehatPort,
            readingImport: { _ in events.append("reading.import") },
            mutshabehatImport: { _ in events.append("mutshabehat.import") },
            qiraatArchive: qiraatPort,
            qiraatNotesDatabase: notesPort,
            qiraatNotesImport: { _ in events.append("notes.import") }
        )

        let restoreService = RestoreService(
            backupsRoot: try XCTUnwrap(folder.backupsRoot()),
            targets: targets,
            safetyDirectory: safetyDirectory,
            now: { fixedClock },
            calendar: calendar
        )

        let preview = try await restoreService.previewAsync(snapshot)
        XCTAssertEqual(preview.ayahRecords, 2)
        XCTAssertEqual(preview.stores, Set(BackupStore.allCases))

        let report = try await restoreService.restoreAsync(
            snapshot,
            stores: Set(BackupStore.allCases),
            memorizationMode: .merge
        )
        XCTAssertEqual(report.restored, Set(BackupStore.allCases))
        XCTAssertTrue(report.failed.isEmpty)
        XCTAssertNotNil(report.safetyCopy)
        XCTAssertEqual(qiraatPort.installedPayloads.count, 1)
        XCTAssertEqual(Set(events.items), ["memo.merge:2", "reading.import", "mutshabehat.import", "notes.import"])
    }

    func testBackupControllerAppBundleConfigAndReloadHooks() async throws {
        let suite = "backup-controller-\(UUID().uuidString)"
        let store = try makeBookmarkedStore(suite: suite)
        let folder = BackupFolder(bookmarkStore: store)

        let memPort = TestDatabasePort(url: dbURL("memorization"))
        let readingPort = TestDatabasePort(url: dbURL("reading"))
        let mutshabehatPort = TestDatabasePort(url: dbURL("mutshabehat"))
        let export = sampleExport(count: 1)

        let sources = BackupService.Sources(
            memorizationExport: { export },
            memorizationDatabase: memPort,
            readingDatabase: readingPort,
            mutshabehatDatabase: mutshabehatPort,
            deviceID: "dev-ctrl",
            appVersion: "0"
        )
        let targets = RestoreService.Targets(
            memorizationCurrentExport: { export },
            memorizationMerge: { _ in },
            memorizationReplace: { _ in },
            memorizationDatabase: memPort,
            readingDatabase: readingPort,
            mutshabehatDatabase: mutshabehatPort,
            readingImport: { _ in },
            mutshabehatImport: { _ in }
        )

        let reloaded = MainActorRecorder<String>()
        let hooks = RestoreReloadHooks(
            reloadMemorization: { reloaded.append("memorization") },
            reloadReading: { reloaded.append("reading") },
            reloadQiraatNotes: { reloaded.append("qiraatNotes") },
            reloadMutshabehat: { reloaded.append("mutshabehat") }
        )

        let ctrlDefaultsSuite = "backup-ctrl-\(UUID().uuidString)"
        let ctrlDefaults = try XCTUnwrap(UserDefaults(suiteName: ctrlDefaultsSuite))
        addTeardownBlock { ctrlDefaults.removePersistentDomain(forName: ctrlDefaultsSuite) }

        let bundleConfig = AppBundleConfig(appVersion: "4.2.0")
        let controller = BackupRuntime.makeController(
            sources: sources,
            targets: targets,
            bundleConfig: bundleConfig,
            folder: folder,
            folderStore: store,
            defaults: ctrlDefaults,
            safetyDirectory: safetyDirectory,
            reloadHooks: hooks
        )

        XCTAssertFalse(controller.folderAvailable)
        try controller.selectFolder(url: folderDirectory)
        XCTAssertTrue(controller.folderAvailable)

        let result = try await controller.backupNow()
        XCTAssertFalse(result.skipped)
        let snapshots = await controller.service.loadSnapshots()
        XCTAssertEqual(snapshots.first?.manifest.appVersion, "4.2.0")

        let readingPosted = NotificationFlag()
        let mutshabehatPosted = NotificationFlag()
        let token1 = NotificationCenter.default.addObserver(
            forName: .readingDatabaseDidUpdate,
            object: nil,
            queue: nil
        ) { _ in
            readingPosted.mark()
        }
        let token2 = NotificationCenter.default.addObserver(
            forName: .mutshabehatDatabaseDidUpdate,
            object: nil,
            queue: nil
        ) { _ in
            mutshabehatPosted.mark()
        }
        defer {
            NotificationCenter.default.removeObserver(token1)
            NotificationCenter.default.removeObserver(token2)
        }

        controller.didRestore()

        XCTAssertEqual(reloaded.items, ["memorization", "reading", "qiraatNotes", "mutshabehat"])
        XCTAssertTrue(readingPosted.isSet)
        XCTAssertTrue(mutshabehatPosted.isSet)

        controller.clearFolder()
        XCTAssertFalse(controller.folderAvailable)
    }
}
