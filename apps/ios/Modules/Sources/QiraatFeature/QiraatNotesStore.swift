import AppFoundation
import Dispatch
import Foundation
import MushafCore
import Observation
import os
import SQLite3

public struct QiraatNote: Identifiable, Equatable, Sendable {
    public let id: String
    public let surah: Int
    public let ayah: Int
    public let token: Int
    public let page: Int
    public let favorite: Bool
    public let note: String
    public let createdAt: Date
    public let updatedAt: Date

    public init(
        id: String,
        surah: Int,
        ayah: Int,
        token: Int,
        page: Int,
        favorite: Bool,
        note: String,
        createdAt: Date,
        updatedAt: Date
    ) {
        self.id = id
        self.surah = surah
        self.ayah = ayah
        self.token = token
        self.page = page
        self.favorite = favorite
        self.note = note
        self.createdAt = createdAt
        self.updatedAt = updatedAt
    }
}

/// Personal annotations only. The Quran and Qiraat stores remain read-only.
@MainActor
@Observable
public final class QiraatNotesStore {
    public struct NoteKey: Hashable, Sendable {
        public let surah: Int
        public let ayah: Int
        public let token: Int

        public init(surah: Int, ayah: Int, token: Int) {
            self.surah = surah
            self.ayah = ayah
            self.token = token
        }
    }

    public static let shared = QiraatNotesStore()
    public let fileURL: URL
    public private(set) var notes: [QiraatNote] = []
    public private(set) var loadError: String?
    /// Rows in the file that could not be read (a bad id or anchor) and were left out of `notes`.
    public private(set) var skippedRowCount = 0
    public private(set) var isLoaded = false
    @ObservationIgnored public var onDataChanged: (() -> Void)?

    private var noteIndex: [NoteKey: QiraatNote] = [:]
    @ObservationIgnored private var connection: Connection?
    @ObservationIgnored private let asyncLoadBox: AsyncLoadBox?
    @ObservationIgnored private var loadWaiters: [CheckedContinuation<Void, Never>] = []

    private static let loadQueue = DispatchQueue(label: "com.shazlka.qiraat.notes-load", qos: .userInitiated)

    // SQLite is opened on `loadQueue` (for async shared init) or synchronously in `init(url:)`, then
    // accessed exclusively on `@MainActor`; the wrapper also closes failed opens and deinitialized stores.
    private final class Connection: @unchecked Sendable {
        var handle: OpaquePointer?
        deinit { sqlite3_close(handle) }
    }

    private struct LoadOutcome: Sendable {
        let connection: Connection?
        let notes: [QiraatNote]
        let skipped: Int
        let loadError: String?
    }

    private final class AsyncLoadBox: Sendable {
        let group = DispatchGroup()
        let outcome = OSAllocatedUnfairLock<LoadOutcome?>(initialState: nil)
    }

    /// Creates a store. Explicit test/restore URLs load synchronously; `QiraatNotesStore.shared` / `init()`
    /// loads off `@MainActor` while serializing early writes and imports behind initial load completion.
    public init(url: URL? = nil, loadAsynchronously: Bool? = nil) {
        let target: URL
        if let url {
            target = url
        } else {
            if LaunchHooks.has("-qiraat-notes-fresh") {
                target = FileManager.default.temporaryDirectory
                    .appendingPathComponent("qiraat-notes-\(UUID())", isDirectory: true)
                    .appendingPathComponent("mushaf_qiraat_notes.sqlite")
            } else {
                target = Self.defaultURL
            }
        }
        self.fileURL = target

        let shouldLoadAsync = loadAsynchronously ?? (url == nil)
        if shouldLoadAsync {
            let box = AsyncLoadBox()
            self.asyncLoadBox = box
            box.group.enter()
            Self.loadQueue.async { [weak self] in
                let loaded = Self.openAndLoad(at: target)
                box.outcome.withLock { $0 = loaded }
                box.group.leave()
                Task { @MainActor [weak self] in
                    self?.adoptAsyncLoadIfNeeded()
                }
            }
        } else {
            self.asyncLoadBox = nil
            let loaded = Self.openAndLoad(at: target)
            applyOutcome(loaded)
        }
    }

    private static var defaultURL: URL {
        FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("mushaf_qiraat_notes.sqlite")
    }

    public func awaitInitialLoad() async {
        if isLoaded { return }
        await withCheckedContinuation { continuation in
            if isLoaded {
                continuation.resume()
            } else {
                loadWaiters.append(continuation)
            }
        }
    }

    private func adoptAsyncLoadIfNeeded() {
        guard !isLoaded else { return }
        guard let outcome = asyncLoadBox?.outcome.withLock({ $0 }) else { return }
        applyOutcome(outcome)
    }

    private func ensureLoadedSync() {
        guard !isLoaded else { return }
        asyncLoadBox?.group.wait()
        adoptAsyncLoadIfNeeded()
    }

    private func applyOutcome(_ outcome: LoadOutcome) {
        connection = outcome.connection
        loadError = outcome.loadError
        setNotes(outcome.notes, skipped: outcome.skipped)
        isLoaded = true
        let waiters = loadWaiters
        loadWaiters.removeAll()
        for waiter in waiters {
            waiter.resume()
        }
    }

    private func setNotes(_ loaded: [QiraatNote], skipped: Int) {
        notes = loaded
        noteIndex = Dictionary(
            loaded.map { (NoteKey(surah: $0.surah, ayah: $0.ayah, token: $0.token), $0) },
            uniquingKeysWith: { _, latest in latest }
        )
        skippedRowCount = skipped
    }

    public func list() throws -> [QiraatNote] {
        ensureLoadedSync()
        guard let connection else { throw Self.failure(loadError) }
        let loaded = try Self.readNotes(on: connection.handle, skippingInvalid: true)
        skippedRowCount = loaded.skipped
        return loaded.notes
    }

    public func note(surah: Int, ayah: Int, token: Int) -> QiraatNote? {
        noteIndex[NoteKey(surah: surah, ayah: ayah, token: token)]
    }

    public func setFavorite(_ favorite: Bool, page: Int, surah: Int, ayah: Int, token: Int) throws {
        ensureLoadedSync()
        try save(page: page, surah: surah, ayah: ayah, token: token, favorite: favorite,
                 text: note(surah: surah, ayah: ayah, token: token)?.note ?? "")
    }

    public func setNote(_ text: String, page: Int, surah: Int, ayah: Int, token: Int) throws {
        ensureLoadedSync()
        try save(page: page, surah: surah, ayah: ayah, token: token,
                 favorite: note(surah: surah, ayah: ayah, token: token)?.favorite ?? false, text: text)
    }

    public func delete(id: String) throws {
        ensureLoadedSync()
        try statement("DELETE FROM qiraat_notes WHERE id = ?") { statement in
            Self.bind(id, to: statement, at: 1)
            guard sqlite3_step(statement) == SQLITE_DONE else { throw Self.failure() }
        }
        try didChange()
    }

    private func save(page: Int, surah: Int, ayah: Int, token: Int, favorite: Bool, text: String) throws {
        guard Self.validAnchor(page: page, surah: surah, ayah: ayah, token: token), !text.contains("\0") else {
            throw Self.failure("موضع الكلمة أو الملاحظة غير صالح.")
        }
        let old = note(surah: surah, ayah: ayah, token: token)
        if !favorite && text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            if let old { try delete(id: old.id) }
            else if connection == nil { throw Self.failure(loadError) }
            return
        }
        if old == nil {
            // An unreadable row left on this word (skipped when loading) would otherwise keep its bad id.
            try statement("DELETE FROM qiraat_notes WHERE surah = ? AND ayah = ? AND token = ?") { stmt in
                for (offset, value) in [surah, ayah, token].enumerated() {
                    sqlite3_bind_int64(stmt, Int32(offset + 1), Int64(value))
                }
                guard sqlite3_step(stmt) == SQLITE_DONE else { throw Self.failure() }
            }
        }
        let now = Date().normalizedToMilliseconds
        let row = QiraatNote(id: old?.id ?? UUID().uuidString, surah: surah, ayah: ayah, token: token, page: page,
                             favorite: favorite, note: text, createdAt: old?.createdAt ?? now, updatedAt: now)
        try write(row)
        try didChange()
    }

    /// Validate the incoming file, then merge its rows in one transaction, retaining the live WAL handle.
    public func importDatabase(_ data: Data) throws {
        ensureLoadedSync()
        let temporary = FileManager.default.temporaryDirectory.appendingPathComponent("notes-import-\(UUID()).sqlite")
        defer {
            for suffix in ["", "-wal", "-shm"] { try? FileManager.default.removeItem(atPath: temporary.path + suffix) }
        }
        try data.write(to: temporary)
        guard SQLiteSnapshot.integrityCheck(at: temporary) else { throw Self.failure("ملف الملاحظات غير صالح.") }
        let incoming = Connection()
        guard sqlite3_open_v2(temporary.path, &incoming.handle, SQLITE_OPEN_READONLY, nil) == SQLITE_OK,
              try Self.schemaVersion(on: incoming.handle) == 1 else { throw Self.failure("إصدار ملف الملاحظات غير مدعوم.") }
        let rows = try Self.readNotes(on: incoming.handle).notes
        var anchors = Set<String>()
        for row in rows where !anchors.insert("\(row.surah):\(row.ayah):\(row.token)").inserted {
            throw Self.failure("ملف الملاحظات غير صالح.")
        }
        // A restore merges: a note on this device that is as new as the backup's, or newer, is kept, and notes
        // the backup does not have are never deleted, so restoring an older backup cannot lose recent notes.
        try transaction {
            for row in rows {
                if let local = note(surah: row.surah, ayah: row.ayah, token: row.token),
                   local.updatedAt >= row.updatedAt { continue }
                try write(row)
            }
        }
        try didChange()
    }

    private func didChange() throws {
        let loaded = try list()
        setNotes(loaded, skipped: skippedRowCount)
        onDataChanged?()
    }

    private func transaction(_ body: () throws -> Void) throws {
        try execute("BEGIN IMMEDIATE;")
        do {
            try body()
            try execute("COMMIT;")
        } catch {
            try? execute("ROLLBACK;")
            throw error
        }
    }

    private func execute(_ sql: String) throws {
        guard let connection else { throw Self.failure(loadError) }
        try Self.execute(sql, on: connection.handle, loadError: loadError)
    }

    private func statement(_ sql: String, _ body: (OpaquePointer) throws -> Void) throws {
        guard let connection else { throw Self.failure(loadError) }
        var prepared: OpaquePointer?
        guard sqlite3_prepare_v2(connection.handle, sql, -1, &prepared, nil) == SQLITE_OK, let prepared else {
            throw Self.failure()
        }
        defer { sqlite3_finalize(prepared) }
        try body(prepared)
    }

    private func write(_ row: QiraatNote, upsert: Bool = true) throws {
        let conflict = upsert ? """
            ON CONFLICT(surah, ayah, token) DO UPDATE SET page = excluded.page,
            favorite = excluded.favorite, note = excluded.note, updated_at = excluded.updated_at
            """ : ""
        try statement("INSERT INTO qiraat_notes (id, surah, ayah, token, page, favorite, note, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) \(conflict)") { stmt in
            Self.bind(row.id, to: stmt, at: 1)
            for (offset, value) in [row.surah, row.ayah, row.token, row.page, row.favorite ? 1 : 0].enumerated() {
                sqlite3_bind_int64(stmt, Int32(offset + 2), Int64(value))
            }
            Self.bind(row.note, to: stmt, at: 7)
            sqlite3_bind_int64(stmt, 8, row.createdAt.epochMilliseconds)
            sqlite3_bind_int64(stmt, 9, row.updatedAt.epochMilliseconds)
            guard sqlite3_step(stmt) == SQLITE_DONE else { throw Self.failure() }
        }
    }

    private nonisolated static func openAndLoad(at target: URL) -> LoadOutcome {
        do {
            try FileManager.default.createDirectory(at: target.deletingLastPathComponent(), withIntermediateDirectories: true)
            let opened = Connection()
            guard sqlite3_open(target.path, &opened.handle) == SQLITE_OK else { throw failure() }
            sqlite3_busy_timeout(opened.handle, 3_000)
            try execute("PRAGMA journal_mode = WAL; PRAGMA foreign_keys = ON;", on: opened.handle, loadError: nil)
            let version = try schemaVersion(on: opened.handle)
            guard version <= 1 else { throw failure("إصدار قاعدة الملاحظات أحدث من التطبيق.") }
            if version == 0 {
                try execute("BEGIN IMMEDIATE;", on: opened.handle, loadError: nil)
                do {
                    try execute("""
                    CREATE TABLE qiraat_notes (
                        id TEXT PRIMARY KEY NOT NULL,
                        surah INTEGER NOT NULL CHECK(surah BETWEEN 1 AND 114),
                        ayah INTEGER NOT NULL CHECK(ayah BETWEEN 1 AND 286),
                        token INTEGER NOT NULL CHECK(token > 0),
                        page INTEGER NOT NULL CHECK(page BETWEEN 1 AND 604),
                        favorite INTEGER NOT NULL CHECK(favorite IN (0, 1)),
                        note TEXT NOT NULL,
                        created_at INTEGER NOT NULL,
                        updated_at INTEGER NOT NULL,
                        UNIQUE(surah, ayah, token)
                    );
                    PRAGMA user_version = 1;
                    """, on: opened.handle, loadError: nil)
                    try execute("COMMIT;", on: opened.handle, loadError: nil)
                } catch {
                    try? execute("ROLLBACK;", on: opened.handle, loadError: nil)
                    throw error
                }
            }
            let loaded = try readNotes(on: opened.handle, skippingInvalid: true)
            return LoadOutcome(connection: opened, notes: loaded.notes, skipped: loaded.skipped, loadError: nil)
        } catch {
            return LoadOutcome(connection: nil, notes: [], skipped: 0, loadError: error.localizedDescription)
        }
    }

    private nonisolated static func execute(_ sql: String, on db: OpaquePointer?, loadError: String?) throws {
        guard let db, sqlite3_exec(db, sql, nil, nil, nil) == SQLITE_OK else {
            throw failure(loadError)
        }
    }

    private nonisolated static func bind(_ value: String, to statement: OpaquePointer, at index: Int32) {
        sqlite3_bind_text(statement, index, value, -1, unsafeBitCast(-1, to: sqlite3_destructor_type.self))
    }

    private nonisolated static func schemaVersion(on db: OpaquePointer?) throws -> Int {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, "PRAGMA user_version", -1, &stmt, nil) == SQLITE_OK else { throw failure() }
        defer { sqlite3_finalize(stmt) }
        guard sqlite3_step(stmt) == SQLITE_ROW else { throw failure() }
        return Int(sqlite3_column_int(stmt, 0))
    }

    /// Reads every row. A row that fails validation throws, unless `skippingInvalid` is set: then it is left out
    /// and counted, so one bad row cannot make the other notes unreadable.
    private nonisolated static func readNotes(on db: OpaquePointer?, skippingInvalid: Bool = false) throws -> (notes: [QiraatNote], skipped: Int) {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, "SELECT id, surah, ayah, token, page, favorite, note, created_at, updated_at FROM qiraat_notes ORDER BY page, surah, ayah, token", -1, &stmt, nil) == SQLITE_OK else { throw failure() }
        defer { sqlite3_finalize(stmt) }
        var result: [QiraatNote] = []
        var skipped = 0
        var step = sqlite3_step(stmt)
        while step == SQLITE_ROW {
            do {
                result.append(try readRow(stmt))
            } catch {
                guard skippingInvalid else { throw error }
                skipped += 1
            }
            step = sqlite3_step(stmt)
        }
        guard step == SQLITE_DONE else { throw failure() }
        return (result, skipped)
    }

    private nonisolated static func readRow(_ stmt: OpaquePointer?) throws -> QiraatNote {
        guard sqlite3_column_type(stmt, 0) == SQLITE_TEXT, sqlite3_column_type(stmt, 6) == SQLITE_TEXT,
              [1, 2, 3, 4, 5, 7, 8].allSatisfy({ sqlite3_column_type(stmt, Int32($0)) == SQLITE_INTEGER }) else { throw failure() }
        let favorite = sqlite3_column_int64(stmt, 5)
        guard (0...1).contains(favorite) else { throw failure() }
        let row = QiraatNote(
            id: try readText(stmt, column: 0),
            surah: Int(sqlite3_column_int64(stmt, 1)),
            ayah: Int(sqlite3_column_int64(stmt, 2)),
            token: Int(sqlite3_column_int64(stmt, 3)),
            page: Int(sqlite3_column_int64(stmt, 4)),
            favorite: favorite == 1,
            note: try readText(stmt, column: 6),
            createdAt: try readDate(stmt, column: 7),
            updatedAt: try readDate(stmt, column: 8)
        )
        guard UUID(uuidString: row.id) != nil,
              validAnchor(page: row.page, surah: row.surah, ayah: row.ayah, token: row.token) else { throw failure() }
        return row
    }

    private nonisolated static func readText(_ statement: OpaquePointer?, column: Int32) throws -> String {
        guard let bytes = sqlite3_column_text(statement, column) else { throw failure() }
        let buffer = UnsafeBufferPointer(start: bytes, count: Int(sqlite3_column_bytes(statement, column)))
        guard let text = String(bytes: buffer, encoding: .utf8), !text.contains("\0") else { throw failure() }
        return text
    }

    private nonisolated static func readDate(_ statement: OpaquePointer?, column: Int32) throws -> Date {
        let milliseconds = sqlite3_column_int64(statement, column)
        let date = Date(epochMilliseconds: milliseconds)
        // Reject values that would overflow or lose precision when restored through Date.
        guard Int64(exactly: (date.timeIntervalSince1970 * 1_000).rounded()) == milliseconds else {
            throw failure()
        }
        return date
    }

    private nonisolated static func validAnchor(page: Int, surah: Int, ayah: Int, token: Int) -> Bool {
        (1...604).contains(page) && (1...114).contains(surah) && (1...286).contains(ayah) && token > 0
    }

    private nonisolated static func failure(_ message: String? = nil) -> NSError {
        NSError(domain: "QiraatNotes", code: 1,
                userInfo: [NSLocalizedDescriptionKey: message ?? "تعذر قراءة الملاحظات أو حفظها. أعد المحاولة."])
    }
}
