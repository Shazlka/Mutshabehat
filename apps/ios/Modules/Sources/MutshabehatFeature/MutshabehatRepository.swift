import AppFoundation
import Foundation

public enum MutshabehatImportError: LocalizedError, Equatable, Sendable {
    case accessDenied

    public var errorDescription: String? {
        switch self {
        case .accessDenied: "تعذر الوصول للملف المحدد"
        }
    }
}

/// Swift 6 database actor backed by a `DispatchSerialQueue` (`QueueSerialExecutor`) so all UI-facing
/// Mutshabehat reads, writes, and file imports run off `@MainActor` without starving Swift's cooperative pool.
public actor MutshabehatRepository {
    public static let shared = MutshabehatRepository(database: .shared)

    private let executor: QueueSerialExecutor
    private let database: MutshabehatDatabase

    public nonisolated var unownedExecutor: UnownedSerialExecutor {
        executor.asUnownedSerialExecutor()
    }

    public nonisolated var fileURL: URL {
        database.fileURL
    }

    public init(
        database: MutshabehatDatabase = .shared,
        executor: QueueSerialExecutor = QueueSerialExecutor(label: "com.qiraat.mutshabehat.repository")
    ) {
        self.database = database
        self.executor = executor
    }

    public init(
        url: URL?,
        seedDatabaseURL: URL? = nil,
        executor: QueueSerialExecutor = QueueSerialExecutor(label: "com.qiraat.mutshabehat.repository")
    ) {
        self.database = MutshabehatDatabase(url: url, seedDatabaseURL: seedDatabaseURL)
        self.executor = executor
    }

    public func close() {
        database.close()
    }

    public func allSurahNames() throws -> [String] {
        try Task.checkCancellation()
        return database.allSurahNames()
    }

    public func fetchPersonalGroups(
        surah: String? = nil,
        query: String? = nil,
        favoritesOnly: Bool = false
    ) throws -> [PersonalGroup] {
        try Task.checkCancellation()
        return database.fetchPersonalGroups(surah: surah, query: query, favoritesOnly: favoritesOnly)
    }

    public func fetchPersonalGroup(id: String) throws -> PersonalGroup? {
        try Task.checkCancellation()
        return database.fetchPersonalGroup(id: id)
    }

    public func fetchAutomatedGroups(surah: String? = nil, query: String? = nil) throws -> [AutomatedGroup] {
        try Task.checkCancellation()
        return database.fetchAutomatedGroups(surah: surah, query: query)
    }

    public func saveGroup(_ group: PersonalGroup) throws {
        try Task.checkCancellation()
        try database.saveGroup(group)
    }

    public func deleteGroup(groupId: String) throws {
        try Task.checkCancellation()
        try database.deleteGroup(groupId: groupId)
    }

    @discardableResult
    public func toggleFavorite(groupId: String) throws -> Bool {
        try Task.checkCancellation()
        return database.toggleFavorite(groupId: groupId)
    }

    @discardableResult
    public func copyToPersonal(automatedId: Int) throws -> Bool {
        try Task.checkCancellation()
        return database.copyAutomatedToPersonal(automatedId: automatedId)
    }

    public func importAutomatedJSON(data: Data) throws -> Int {
        try Task.checkCancellation()
        return try database.importAutomatedJSON(data: data)
    }

    public func importAutomatedJSON(fromSecurityScopedURL url: URL) throws -> Int {
        try Task.checkCancellation()
        guard url.startAccessingSecurityScopedResource() else {
            throw MutshabehatImportError.accessDenied
        }
        defer { url.stopAccessingSecurityScopedResource() }
        try Task.checkCancellation()
        let data = try Data(contentsOf: url)
        try Task.checkCancellation()
        return try database.importAutomatedJSON(data: data)
    }
}
