import Foundation
import XCTest
@testable import AppFoundation

final class AppFoundationTests: XCTestCase {
    private var tempDirectories: [URL] = []

    override func tearDown() {
        for dir in tempDirectories {
            try? FileManager.default.removeItem(at: dir)
        }
        tempDirectories.removeAll()
        super.tearDown()
    }

    private func makeTempDirectory() throws -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("AppFoundationTests-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        tempDirectories.append(dir)
        return dir
    }

    // MARK: - ProgressDataset Canonical JSON, Diff, Delta, Merge, Compression

    func testProgressDatasetCanonicalJsonAndFingerprint() throws {
        var snapshot = ProgressDataset.khatma.emptySnapshot()
        snapshot["khatmas"] = [
            ["k1", "1", "2026-01-01T00:00:00Z", nil, "active", "12.5"]
        ]
        snapshot["reading_days"] = [
            ["2026-01-01", "10", "1", "120", "2026-01-01T00:05:00Z"]
        ]
        snapshot["memorization_meta"] = nil // ensure only khatma tables remain

        let jsonNoSlash = ProgressDataset.canonicalJson(snapshot, sortedKeys: true, escapeSlash: false)
        XCTAssertTrue(jsonNoSlash.contains("\"khatmas\":[[\"k1\",\"1\",\"2026-01-01T00:00:00Z\",null,\"active\",\"12.5\"]]"))
        XCTAssertFalse(jsonNoSlash.contains("\\/"))

        var slashSnapshot = ProgressDataset.memorization.emptySnapshot()
        slashSnapshot["memorization_goals"] = [["g1", "{\"url\":\"a/b\",\"note\":\"line1\nline2\"}"]]
        let escaped = ProgressDataset.canonicalJson(slashSnapshot, sortedKeys: true, escapeSlash: true)
        XCTAssertTrue(escaped.contains("a\\/b"))
        XCTAssertTrue(escaped.contains("\\n"))

        let expectedOrderedHash = ProgressDataset.canonicalFingerprint(snapshot, sortedKeys: true, escapeSlash: false)
        XCTAssertEqual(try ProgressDataset.fingerprint(snapshot), expectedOrderedHash)
        XCTAssertTrue(ProgressDataset.khatma.hashMatches(snapshot, expected: expectedOrderedHash))
    }

    func testProgressDatasetDiffAndApplyingRoundTrip() throws {
        var base = ProgressDataset.memorization.emptySnapshot()
        base["memorization_ayahs"] = [
            ["1", "1", "memorized", "1.0", "0", "100", "100", "100", "200", "1", "1", "1", "0", "100"],
            ["1", "2", "learning", "0.5", "1", nil, "100", nil, nil, "0", "0", "0", "1", "100"],
        ]
        base["memorization_meta"] = [["milestones_seen", "juz1"]]

        var target = base
        target["memorization_ayahs"] = [
            ["1", "1", "memorized", "1.5", "0", "100", "100", "150", "300", "2", "2", "2", "0", "150"],
            ["1", "3", "memorized", "1.0", "0", "160", "160", "160", "260", "1", "1", "1", "0", "160"],
        ]
        target["memorization_meta"] = [["milestones_seen", "juz1,juz2"]]

        let delta = try ProgressDataset.memorization.diff(from: base, to: target)
        XCTAssertFalse(delta.isEmpty)
        XCTAssertEqual(delta.v, 2)
        XCTAssertEqual(delta.tables["memorization_ayahs"]?.deletes, [["1", "2"]])
        XCTAssertEqual(delta.tables["memorization_ayahs"]?.upserts.count, 2)

        let reconstructed = try ProgressDataset.memorization.applying(delta, to: base)
        XCTAssertEqual(reconstructed, target)
    }

    func testProgressDatasetThreeWayMerge() throws {
        var base = ProgressDataset.khatma.emptySnapshot()
        base["khatmas"] = [["k-base", "1", "2026-01-01T00:00:00Z", nil, "active", "10.0"]]
        base["khatma_read_ayahs"] = [
            ["k-base", "1", "1", "1", "2026-01-01T00:00:00Z"],
            ["k-base", "1", "2", "1", "2026-01-01T00:01:00Z"],
        ]

        var local = base
        // Local deletes 1:1 and adds 1:3 on an offline khatma #2
        local["khatma_read_ayahs"] = [
            ["k-base", "1", "2", "1", "2026-01-01T00:01:00Z"],
            ["local-k2", "2", "1", "2", "2026-01-02T00:00:00Z"],
        ]
        local["khatmas"]?.append(["local-k2", "2", "2026-01-02T00:00:00Z", nil, "active", "5.0"])

        var remote = base
        // Remote also creates offline khatma #2 with a different UUID and adds 2:2
        remote["khatmas"]?.append(["remote-k2", "2", "2026-01-02T00:00:00Z", nil, "active", "8.0"])
        remote["khatma_read_ayahs"]?.append(["remote-k2", "2", "2", "2", "2026-01-02T00:02:00Z"])

        let merged = try ProgressDataset.khatma.merge(base: base, local: local, remote: remote)
        // Deletion of 1:1 propagated, both 2:1 and 2:2 aligned to remote-k2
        XCTAssertEqual(merged["khatmas"]?.map { $0[0] }, ["k-base", "remote-k2"])
        XCTAssertEqual(
            merged["khatma_read_ayahs"],
            [
                ["k-base", "1", "2", "1", "2026-01-01T00:01:00Z"],
                ["remote-k2", "2", "1", "2", "2026-01-02T00:00:00Z"],
                ["remote-k2", "2", "2", "2", "2026-01-02T00:02:00Z"],
            ]
        )
    }

    func testProgressDatasetValidationRejectsInvalidMetaAndNullBytes() {
        var invalidMeta = ProgressDataset.memorization.emptySnapshot()
        invalidMeta["memorization_meta"] = [["secret_key", "1"]]
        XCTAssertThrowsError(try ProgressDataset.memorization.validate(invalidMeta)) { error in
            XCTAssertEqual(error as? CloudError, .invalidData)
        }

        var nullByte = ProgressDataset.memorization.emptySnapshot()
        nullByte["memorization_goals"] = [["g1", "bad\0value"]]
        XCTAssertThrowsError(try ProgressDataset.memorization.validate(nullByte)) { error in
            XCTAssertEqual(error as? CloudError, .invalidData)
        }
    }

    func testWireCompressionRoundTrip() throws {
        let small = Data("short".utf8)
        XCTAssertEqual(WireCompression.compress(small), small)
        XCTAssertEqual(try WireCompression.decompress(small), small)

        let payload = Data(String(repeating: "{\"k\":\"value\"},", count: 40).utf8)
        let compressed = WireCompression.compress(payload)
        XCTAssertTrue(compressed.starts(with: WireCompression.magic))
        XCTAssertLessThan(compressed.count, payload.count)
        XCTAssertEqual(try WireCompression.decompress(compressed), payload)

        let corrupt = WireCompression.magic + Data([0xFF, 0x00, 0xAB, 0xCD])
        XCTAssertThrowsError(try WireCompression.decompress(corrupt)) { error in
            XCTAssertEqual(error as? CloudError, .invalidData)
        }
    }

    // MARK: - BookmarkedFolderStore

    func testBookmarkedFolderStorePersistsReusesLeaseAndClears() throws {
        XCTAssertEqual(BookmarkedFolderStore.defaultBookmarkKey, "icloud:sync:folder_bookmark")
        let suite = "appfoundation-bookmark-\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }

        let folder = try makeTempDirectory()
        final class Counter: @unchecked Sendable {
            private let lock = NSLock()
            var starts = 0
            var stops = 0
            func incStart() { lock.lock(); starts += 1; lock.unlock() }
            func incStop() { lock.lock(); stops += 1; lock.unlock() }
        }
        let counter = Counter()

        let store = BookmarkedFolderStore(defaults: defaults) { url in
            ScopedFolderLease(
                url: url,
                startAccess: { _ in counter.incStart(); return true },
                stopAccess: { _ in counter.incStop() }
            )
        }

        XCTAssertNil(store.bookmarkedFolder())
        try store.setCustomFolder(url: folder)
        XCTAssertNotNil(defaults.data(forKey: BookmarkedFolderStore.defaultBookmarkKey))
        XCTAssertEqual(counter.starts, 1)
        XCTAssertEqual(counter.stops, 1) // temporary lease during setCustomFolder ended

        let resolvedFirst = store.bookmarkedFolder()
        let resolvedSecond = store.bookmarkedFolder()
        XCTAssertEqual(resolvedFirst?.standardizedFileURL, folder.standardizedFileURL)
        XCTAssertEqual(resolvedSecond?.standardizedFileURL, folder.standardizedFileURL)
        // Reuses one held lease across repeated reads.
        XCTAssertEqual(counter.starts, 2)
        XCTAssertEqual(counter.stops, 1)

        store.clearCustomFolder()
        XCTAssertNil(defaults.data(forKey: BookmarkedFolderStore.defaultBookmarkKey))
        XCTAssertEqual(counter.stops, 2)
        XCTAssertNil(store.bookmarkedFolder())
    }

    func testBookmarkedFolderStoreThrowsWhenLeaseRefused() throws {
        let suite = "appfoundation-bookmark-fail-\(UUID().uuidString)"
        let defaults = try XCTUnwrap(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }

        let folder = try makeTempDirectory()
        let store = BookmarkedFolderStore(defaults: defaults) { url in
            ScopedFolderLease(url: url, startAccess: { _ in false }, stopAccess: { _ in })
        }

        XCTAssertThrowsError(try store.setCustomFolder(url: folder))
        XCTAssertNil(defaults.data(forKey: BookmarkedFolderStore.defaultBookmarkKey))
    }

    // MARK: - ManifestNameGuard

    func testManifestNameGuard() {
        XCTAssertTrue(ManifestNameGuard.isSafe("manifest.json"))
        XCTAssertTrue(ManifestNameGuard.isSafe("page-001.json"))
        XCTAssertTrue(ManifestNameGuard.isSafe("subfolder/file.sqlite"))

        XCTAssertFalse(ManifestNameGuard.isSafe(""))
        XCTAssertFalse(ManifestNameGuard.isSafe("../secret.sqlite"))
        XCTAssertFalse(ManifestNameGuard.isSafe("sub/../file.sqlite"))
        XCTAssertFalse(ManifestNameGuard.isSafe("/etc/passwd"))
        XCTAssertFalse(ManifestNameGuard.isSafe("folder\\file.sqlite"))
    }

    // MARK: - DurationFormatter & LocalizedNumberFormatter

    func testDurationFormatter() {
        XCTAssertEqual(DurationFormatter.string(seconds: 0, language: .arabic), "—")
        XCTAssertEqual(DurationFormatter.string(seconds: 0, language: .english), "—")
        XCTAssertEqual(DurationFormatter.string(seconds: 0, language: .arabic, zeroPlaceholder: nil), "١ د")
        XCTAssertEqual(DurationFormatter.string(seconds: 0, language: .english, zeroPlaceholder: nil), "1m")

        XCTAssertEqual(DurationFormatter.string(seconds: 25, language: .arabic), "١ د")
        XCTAssertEqual(DurationFormatter.string(seconds: 25, language: .english), "1m")

        XCTAssertEqual(DurationFormatter.string(seconds: 3600, language: .arabic), "١ س")
        XCTAssertEqual(DurationFormatter.string(seconds: 3600, language: .english), "1h")

        XCTAssertEqual(DurationFormatter.string(seconds: 5400, language: .arabic), "١ س ٣٠ د")
        XCTAssertEqual(DurationFormatter.string(seconds: 5400, language: .english), "1h 30m")
    }

    func testLocalizedNumberFormatterAndArabicDigits() {
        XCTAssertEqual(ArabicDigits.string(604), "٦٠٤")
        XCTAssertEqual(LocalizedNumberFormatter.number(6236, language: .arabic), "٦٬٢٣٦")
        XCTAssertEqual(LocalizedNumberFormatter.number(6236, language: .english), "6,236")

        XCTAssertEqual(LocalizedNumberFormatter.percent(38.7, language: .arabic), "٣٨٫٧٪")
        XCTAssertEqual(LocalizedNumberFormatter.percent(38.7, language: .english), "38.7%")
        XCTAssertEqual(LocalizedNumberFormatter.percent(150.0, language: .english), "100.0%")
        XCTAssertEqual(LocalizedNumberFormatter.percent(-5.0, language: .english), "0.0%")

        XCTAssertEqual(LocalizedNumberFormatter.decimal(245.3, language: .arabic), "٢٤٥٫٣")
        XCTAssertEqual(LocalizedNumberFormatter.decimal(245.3, language: .english), "245.3")
    }

    // MARK: - AppLocalized

    func testAppLocalizedUsesStoredLanguageCodeAndBundle() {
        let previous = UserDefaults.standard.object(forKey: AppLanguage.storageKey)
        defer {
            if let previous {
                UserDefaults.standard.set(previous, forKey: AppLanguage.storageKey)
            } else {
                UserDefaults.standard.removeObject(forKey: AppLanguage.storageKey)
            }
        }

        UserDefaults.standard.set(AppLanguage.english.rawValue, forKey: AppLanguage.storageKey)
        XCTAssertEqual(appLanguageCode, "en")

        UserDefaults.standard.set(AppLanguage.arabic.rawValue, forKey: AppLanguage.storageKey)
        XCTAssertEqual(appLanguageCode, "ar")

        let key: String.LocalizationValue = "test.key.fallback"
        XCTAssertEqual(appLocalized(key, bundle: Bundle(for: AppFoundationTests.self)), "test.key.fallback")
        XCTAssertEqual(appLocalized(key, languageCode: "en"), "test.key.fallback")
    }

    // MARK: - StoreMaintenanceGate & QueueSerialExecutor

    func testStoreMaintenanceGateSerializesAndReleasesOnError() async throws {
        let gate = StoreMaintenanceGate()
        final class Tracker: @unchecked Sendable {
            private let lock = NSLock()
            var events: [String] = []
            func append(_ event: String) {
                lock.lock()
                events.append(event)
                lock.unlock()
            }
        }
        let tracker = Tracker()

        struct Boom: Error {}

        await gate.acquire()
        let second = Task {
            try await gate.hold {
                tracker.append("second")
                throw Boom()
            }
        }
        let third = Task {
            try await gate.hold {
                tracker.append("third")
                return 42
            }
        }

        // Allow queued tasks to suspend on the gate before releasing.
        try await Task.sleep(for: .milliseconds(30))
        tracker.append("first-done")
        await gate.release()

        do {
            _ = try await second.value
            XCTFail("Expected Boom")
        } catch is Boom {}

        let result = try await third.value
        XCTAssertEqual(result, 42)
        XCTAssertEqual(tracker.events, ["first-done", "second", "third"])
    }

    func testSafetyCopyRetention() {
        XCTAssertEqual(SafetyCopyRetention.keptCount, 3)
        XCTAssertEqual(SafetyCopyRetention.namesToDelete(sortedNames: ["a", "b", "c"]), [])
        XCTAssertEqual(
            SafetyCopyRetention.namesToDelete(sortedNames: ["a", "b", "c", "d", "e"]),
            ["b", "c"]
        )
    }

    func testQueueSerialExecutorRunsActorOnDedicatedQueue() async {
        actor QueueBoundActor {
            private let executor: QueueSerialExecutor
            init(executor: QueueSerialExecutor) { self.executor = executor }
            nonisolated var unownedExecutor: UnownedSerialExecutor {
                executor.asUnownedSerialExecutor()
            }
            func verify() -> Bool {
                dispatchPrecondition(condition: .onQueue(executor.queue))
                return true
            }
        }

        let executor = QueueSerialExecutor(label: "com.qiraat.tests.serial")
        let worker = QueueBoundActor(executor: executor)
        let ok = await worker.verify()
        XCTAssertTrue(ok)
    }
}
