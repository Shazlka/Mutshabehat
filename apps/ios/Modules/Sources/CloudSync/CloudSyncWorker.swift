import AppFoundation
import Foundation
import OSLog

public enum CloudResolution: Sendable, Equatable {
    case device
    case cloud
}

public struct CloudSyncRequest: Sendable {
    public let configuration: CloudConfiguration
    public let accountID: String
    public let directory: URL
    public let storages: [ProgressDataset: any CloudDatasetStoragePort]
    public let databaseURLs: [ProgressDataset: URL]
    public let resolution: CloudResolution?
    public let dataset: ProgressDataset?
    public let importGuest: Bool
    public let openConflicts: [ProgressDataset: Int]
    public let pendingDatasets: Set<ProgressDataset>
    public let coalesceIfActive: Bool
    public let apiSession: URLSession
    public let tokenProvider: @Sendable (_ forceRefresh: Bool) async throws -> String
    public let guestSnapshotProvider: (@Sendable (ProgressDataset) throws -> ProgressSnapshot?)?
    public let onDatasetApplied: (@Sendable (ProgressDataset) async -> Void)?

    public init(
        configuration: CloudConfiguration,
        accountID: String,
        directory: URL,
        storages: [ProgressDataset: any CloudDatasetStoragePort],
        databaseURLs: [ProgressDataset: URL] = [:],
        resolution: CloudResolution? = nil,
        dataset: ProgressDataset? = nil,
        importGuest: Bool = false,
        openConflicts: [ProgressDataset: Int] = [:],
        pendingDatasets: Set<ProgressDataset> = [],
        coalesceIfActive: Bool = true,
        apiSession: URLSession = .shared,
        tokenProvider: @escaping @Sendable (_ forceRefresh: Bool) async throws -> String,
        guestSnapshotProvider: (@Sendable (ProgressDataset) throws -> ProgressSnapshot?)? = nil,
        onDatasetApplied: (@Sendable (ProgressDataset) async -> Void)? = nil
    ) {
        self.configuration = configuration
        self.accountID = accountID
        self.directory = directory
        self.storages = storages
        self.databaseURLs = databaseURLs
        self.resolution = resolution
        self.dataset = dataset
        self.importGuest = importGuest
        self.openConflicts = openConflicts
        self.pendingDatasets = pendingDatasets
        self.coalesceIfActive = coalesceIfActive
        self.apiSession = apiSession
        self.tokenProvider = tokenProvider
        self.guestSnapshotProvider = guestSnapshotProvider
        self.onDatasetApplied = onDatasetApplied
    }
}

public struct CloudSyncOutcome: Sendable, Equatable {
    public let anyChanged: Bool
    public let syncedDatasets: Set<ProgressDataset>
    public let clearedConflicts: Set<ProgressDataset>
    public let newConflicts: [ProgressDataset: Int]
    public let lastSyncDate: Date?
    public let errorMessage: String?
    public let didExpireSession: Bool
    public let coalesced: Bool

    public init(
        anyChanged: Bool,
        syncedDatasets: Set<ProgressDataset>,
        clearedConflicts: Set<ProgressDataset>,
        newConflicts: [ProgressDataset: Int],
        lastSyncDate: Date?,
        errorMessage: String?,
        didExpireSession: Bool,
        coalesced: Bool
    ) {
        self.anyChanged = anyChanged
        self.syncedDatasets = syncedDatasets
        self.clearedConflicts = clearedConflicts
        self.newConflicts = newConflicts
        self.lastSyncDate = lastSyncDate
        self.errorMessage = errorMessage
        self.didExpireSession = didExpireSession
        self.coalesced = coalesced
    }
}

struct CloudTokens: Codable, Sendable {
    let access_token: String
    let refresh_token: String?
    let expires_in: Int
    var id_token: String? = nil
}

struct CloudSignInResult: Sendable {
    let tokens: CloudTokens
    let accountID: String
    let email: String?
    let name: String?
}

/// Executes all disk cache I/O, SQLite snapshot capture/apply, and HTTP sync/auth requests off `@MainActor`
/// on a dedicated `DispatchSerialQueue`-backed executor, coalescing concurrent in-flight syncs into one flight.
public actor CloudSyncWorker {
    private struct Remote: Codable {
        let revision: Int
        let snapshot: ProgressSnapshot?
        var unchanged: Bool? = nil
    }

    private struct Baseline: Codable {
        let revision: Int
        let fingerprint: String
    }

    private struct ActiveSync {
        let id: UUID
        let dataset: ProgressDataset?
        let task: Task<CloudSyncOutcome, Never>
    }

    private static let logger = Logger(subsystem: "com.shazlka.qiraat", category: "CloudSync")

    private let executor: QueueSerialExecutor
    private var activeSync: ActiveSync?
    private var activeAccountID: String?
    private var stamps: [ProgressDataset: UInt64] = [:]
    private var cachedEnvelopes: [ProgressDataset: FirebaseManifestEnvelope] = [:]
    private var allowV2Writes = true

    public nonisolated var unownedExecutor: UnownedSerialExecutor {
        executor.asUnownedSerialExecutor()
    }

    public init(label: String = "com.shazlka.qiraat.cloud-sync-worker") {
        self.executor = QueueSerialExecutor(label: label, qos: .userInitiated)
    }

    public func reset() {
        activeSync?.task.cancel()
        activeSync = nil
        activeAccountID = nil
        resetAccountState()
    }

    private func resetAccountState() {
        stamps = [:]
        cachedEnvelopes = [:]
        allowV2Writes = true
    }

    private func clearActiveSync(id: UUID) {
        if activeSync?.id == id {
            activeSync = nil
        }
    }

    public func sync(_ request: CloudSyncRequest) async -> CloudSyncOutcome {
        if activeAccountID != request.accountID {
            resetAccountState()
            activeAccountID = request.accountID
        }

        while let active = activeSync {
            let canCoalesce = request.coalesceIfActive
                && request.resolution == nil
                && !request.importGuest
                && (active.dataset == nil || active.dataset == request.dataset)
            if canCoalesce {
                let existing = await active.task.value
                return CloudSyncOutcome(
                    anyChanged: existing.anyChanged,
                    syncedDatasets: existing.syncedDatasets,
                    clearedConflicts: existing.clearedConflicts,
                    newConflicts: existing.newConflicts,
                    lastSyncDate: existing.lastSyncDate,
                    errorMessage: existing.errorMessage,
                    didExpireSession: existing.didExpireSession,
                    coalesced: true
                )
            }
            _ = await active.task.value
        }

        let flightID = UUID()
        let task = Task { () -> CloudSyncOutcome in
            let result = await self.executeSync(request)
            self.clearActiveSync(id: flightID)
            return result
        }
        activeSync = ActiveSync(id: flightID, dataset: request.dataset, task: task)
        return await task.value
    }

    // MARK: - Auth & Token Transport

    func signIn(
        configuration: CloudConfiguration,
        email: String,
        password: String,
        create: Bool,
        authSession: URLSession,
        apiSession: URLSession
    ) async throws -> CloudSignInResult {
        if let auth = firebaseAuth(configuration, apiSession: apiSession) {
            guard !email.isEmpty, email.utf8.count <= 254, !password.isEmpty, password.utf8.count <= 4096
            else { throw CloudError.signIn }
            let credential = try await auth.signIn(email: email, password: password, create: create)
            let tokens = CloudTokens(
                access_token: credential.token,
                refresh_token: credential.refresh,
                expires_in: credential.expires
            )
            return CloudSignInResult(tokens: tokens, accountID: credential.uid, email: email, name: nil)
        }

        let (verifier, challenge, state) = try CloudAccount.pkce()
        let client = CloudAuthClient(configuration: configuration, session: authSession)
        let code = try await client.authorize(
            email: email,
            password: password,
            create: create,
            challenge: challenge,
            state: state
        )
        return try await completeOAuthSignIn(
            configuration: configuration,
            code: code,
            verifier: verifier,
            apiSession: apiSession,
            email: email,
            name: create ? email.split(separator: "@").first.map(String.init) : nil
        )
    }

    func completeOAuthSignIn(
        configuration: CloudConfiguration,
        code: String,
        verifier: String,
        apiSession: URLSession,
        email: String? = nil,
        name: String? = nil
    ) async throws -> CloudSignInResult {
        let tokens = try await token(
            configuration: configuration,
            parameters: [
                "grant_type": "authorization_code",
                "code": code,
                "code_verifier": verifier,
                "redirect_uri": configuration.redirect,
            ],
            apiSession: apiSession
        )
        struct Identity: Decodable { let id: String }
        let data = try await Self.request(
            configuration.origin.appending(path: "v1/account"),
            session: apiSession,
            accessToken: tokens.access_token
        )
        let identity = try JSONDecoder().decode(Identity.self, from: data)
        let claims = Self.profileClaims(fromIDToken: tokens.id_token)
        return CloudSignInResult(
            tokens: tokens,
            accountID: identity.id,
            email: email ?? claims.email,
            name: name ?? claims.name
        )
    }

    func refreshFirebaseToken(
        configuration: CloudConfiguration,
        refreshToken: String,
        expectedAccountID: String,
        apiSession: URLSession
    ) async throws -> CloudTokens {
        guard let auth = firebaseAuth(configuration, apiSession: apiSession) else {
            throw CloudError.unavailable
        }
        let replacement = try await auth.refresh(refreshToken)
        guard replacement.uid == expectedAccountID else {
            throw FirebaseEmailAuth.Failure.expired
        }
        return CloudTokens(
            access_token: replacement.token,
            refresh_token: replacement.refresh,
            expires_in: replacement.expires
        )
    }

    func refreshOAuthTokens(
        configuration: CloudConfiguration,
        refreshToken: String,
        apiSession: URLSession
    ) async throws -> CloudTokens {
        let form = tokenFormBody(
            configuration: configuration,
            parameters: ["grant_type": "refresh_token", "refresh_token": refreshToken]
        )
        let (status, data) = try await Self.performHTTP(
            configuration.issuer.appending(path: "oauth2/token"),
            session: apiSession,
            method: "POST",
            body: form,
            contentType: "application/x-www-form-urlencoded",
            timeout: 45
        )
        if (200..<300).contains(status) {
            do {
                return try JSONDecoder().decode(CloudTokens.self, from: data)
            } catch {
                Self.logger.warning("token refresh invalid json")
                throw CloudError.connection
            }
        }
        let errorCode = ((try? JSONSerialization.jsonObject(with: data)) as? [String: Any])?["error"] as? String ?? ""
        let normalized = errorCode.lowercased()
        Self.logger.warning("token refresh failed status=\(status) error=\(normalized, privacy: .public)")
        if (status == 400 || status == 401),
           ["invalid_grant", "invalid_client", "unauthorized_client"].contains(normalized) {
            throw CloudError.sessionExpired
        }
        throw CloudError.connection
    }

    func sendFirebaseVerification(
        configuration: CloudConfiguration,
        idToken: String,
        apiSession: URLSession
    ) async throws {
        guard let auth = firebaseAuth(configuration, apiSession: apiSession) else {
            throw CloudError.unavailable
        }
        try await auth.sendVerification(idToken: idToken)
    }

    func sendFirebaseReset(
        configuration: CloudConfiguration,
        email: String,
        apiSession: URLSession
    ) async throws {
        guard let auth = firebaseAuth(configuration, apiSession: apiSession) else {
            throw CloudError.unavailable
        }
        try await auth.sendReset(email: email)
    }

    // MARK: - Sync Execution (off @MainActor)

    private func executeSync(_ request: CloudSyncRequest) async -> CloudSyncOutcome {
        let firebase = try? makeFirebaseProgress(request)

        // 1-read fast path: check shared `meta` doc before inspecting individual datasets.
        if let firebase,
           request.dataset == nil,
           !request.importGuest,
           request.resolution == nil,
           request.openConflicts.isEmpty,
           request.pendingDatasets.isEmpty {
            if let metaRevs = try? await firebase.readMeta(),
               let khatmaStamp = databaseStamp(.khatma, fileURL: request.databaseURLs[.khatma]),
               let memStamp = databaseStamp(.memorization, fileURL: request.databaseURLs[.memorization]),
               stamps[.khatma] == khatmaStamp,
               stamps[.memorization] == memStamp,
               let kBase = readBaseline(in: request.directory, dataset: .khatma),
               let mBase = readBaseline(in: request.directory, dataset: .memorization),
               kBase.revision == (metaRevs[.khatma] ?? 0),
               mBase.revision == (metaRevs[.memorization] ?? 0),
               readCachedSnapshot(in: request.directory, dataset: .khatma) != nil,
               readCachedSnapshot(in: request.directory, dataset: .memorization) != nil {
                return CloudSyncOutcome(
                    anyChanged: false,
                    syncedDatasets: [],
                    clearedConflicts: [],
                    newConflicts: [:],
                    lastSyncDate: Date(),
                    errorMessage: nil,
                    didExpireSession: false,
                    coalesced: false
                )
            }
        }

        var anyChanged = false
        var syncedDatasets: Set<ProgressDataset> = []
        var clearedConflicts: Set<ProgressDataset> = []
        var newConflicts: [ProgressDataset: Int] = [:]
        var lastSyncDate: Date?
        var errorMessage: String?
        var didExpireSession = false

        for item in request.dataset.map({ [$0] }) ?? ProgressDataset.allCases {
            do {
                var result = DatasetSyncResult(changed: false, conflictRevision: .none)
                for attempt in 0..<2 {
                    do {
                        result = try await syncDataset(item, request: request, firebase: firebase)
                        break
                    } catch CloudError.changed where attempt == 0 && !request.importGuest && request.resolution == nil {
                        // Another device committed right before us; immediately re-read its delta, merge, and retry.
                        cachedEnvelopes[item] = nil
                        continue
                    }
                }
                if result.changed { anyChanged = true }
                switch result.conflictRevision {
                case .clear:
                    clearedConflicts.insert(item)
                case .set(let revision):
                    newConflicts[item] = revision
                case .none:
                    break
                }
                syncedDatasets.insert(item)
                lastSyncDate = Date()
            } catch is CancellationError {
                break
            } catch let failure as CloudError {
                Self.logger.warning("\(item.rawValue, privacy: .public) sync failed: \(failure.errorDescription ?? "", privacy: .public)")
                errorMessage = failure.errorDescription
                if failure == .sessionExpired {
                    didExpireSession = true
                    break
                }
            } catch is URLError {
                Self.logger.warning("\(item.rawValue, privacy: .public) sync network failure")
                errorMessage = CloudError.connection.errorDescription
            } catch {
                Self.logger.warning("\(item.rawValue, privacy: .public) sync failed: \(error.localizedDescription, privacy: .public)")
                errorMessage = error.localizedDescription
            }
        }

        return CloudSyncOutcome(
            anyChanged: anyChanged,
            syncedDatasets: syncedDatasets,
            clearedConflicts: clearedConflicts,
            newConflicts: newConflicts,
            lastSyncDate: lastSyncDate,
            errorMessage: errorMessage,
            didExpireSession: didExpireSession,
            coalesced: false
        )
    }

    private enum ConflictUpdate {
        case none
        case clear
        case set(Int)
    }

    private struct DatasetSyncResult {
        let changed: Bool
        let conflictRevision: ConflictUpdate
    }

    private func syncDataset(
        _ item: ProgressDataset,
        request: CloudSyncRequest,
        firebase: FirebaseProgress?
    ) async throws -> DatasetSyncResult {
        guard let storage = request.storages[item] else {
            throw CloudError.invalidData
        }

        var token = try await request.tokenProvider(false)
        let endpoint = request.configuration.origin.appending(path: "v1/progress/\(item.rawValue)")
        let file = request.directory.appending(path: "\(item.rawValue)-baseline.json")
        let base = readBaseline(in: request.directory, dataset: item)
        var cachedBaseSnapshot = readCachedSnapshot(in: request.directory, dataset: item)
        let currentStamp = databaseStamp(item, fileURL: request.databaseURLs[item])
        let openConflict = request.openConflicts[item]
        let knownRevision = request.importGuest ? 0 : (openConflict ?? base?.revision ?? 0)

        let remote: Remote
        if let firebase {
            let result = try await firebase.read(item, known: knownRevision, knownSnapshot: cachedBaseSnapshot)
            if let envelope = result.envelope { cachedEnvelopes[item] = envelope }
            remote = Remote(revision: result.revision, snapshot: result.snapshot, unchanged: result.unchanged)
        } else {
            let lookup = request.importGuest ? endpoint : endpoint.appending(queryItems: [
                URLQueryItem(name: "known", value: String(knownRevision)),
            ])
            let (bytes, latestToken) = try await requestWithRefresh(
                apiSession: request.apiSession,
                tokenProvider: request.tokenProvider,
                initialToken: token,
                url: lookup
            )
            token = latestToken
            remote = try JSONDecoder().decode(Remote.self, from: bytes)
        }

        // Fast no-op path: unchanged on cloud and untouched on disk since last sync.
        if remote.unchanged == true, !request.importGuest, request.resolution == nil, openConflict == nil,
           let currentStamp, stamps[item] == currentStamp, base != nil, cachedBaseSnapshot != nil {
            return DatasetSyncResult(changed: false, conflictRevision: .clear)
        }

        let local = try storage.cloudSnapshot(replacing: nil, current: nil)
        let hash = try ProgressDataset.fingerprint(local)
        if cachedBaseSnapshot == nil, let base, base.fingerprint == hash {
            cachedBaseSnapshot = local
            writeCachedSnapshot(local, in: request.directory, dataset: item)
        }

        let hasLocalChanges = base.map { $0.fingerprint != hash } ?? item.hasProgress(local)
        if remote.unchanged == true, !hasLocalChanges {
            if let currentStamp { stamps[item] = currentStamp }
            return DatasetSyncResult(changed: false, conflictRevision: .clear)
        }

        var revision = remote.revision
        var finalSnapshot = local
        let choice = openConflict == remote.revision ? request.resolution : nil

        if request.importGuest {
            guard remote.snapshot == nil, !hasLocalChanges else { throw CloudError.changed }
            guard let guest = try request.guestSnapshotProvider?(item) else {
                throw CloudError.unavailable
            }
            guard item.hasProgress(guest) else {
                return DatasetSyncResult(changed: false, conflictRevision: .none)
            }
            guard try storage.cloudSnapshot(replacing: nil, current: nil) == local else {
                throw CloudError.changed
            }
            finalSnapshot = try storage.cloudSnapshot(replacing: guest, current: local)
            await request.onDatasetApplied?(item)
            revision = try await upload(
                finalSnapshot,
                previousSnapshot: item.emptySnapshot(),
                item: item,
                revision: revision,
                endpoint: endpoint,
                request: request,
                token: token,
                firebase: firebase
            )
        } else if let incoming = remote.snapshot, incoming == local {
            // Another pass or prior request already saved identical state.
        } else if let incoming = remote.snapshot, choice == .cloud || !hasLocalChanges {
            guard try storage.cloudSnapshot(replacing: nil, current: nil) == local else {
                throw CloudError.changed
            }
            finalSnapshot = try storage.cloudSnapshot(replacing: incoming, current: local)
            await request.onDatasetApplied?(item)
        } else if remote.revision == 0 || choice == .device || base?.revision == remote.revision {
            if !hasLocalChanges && remote.revision == 0 {
                return DatasetSyncResult(changed: false, conflictRevision: .none)
            }
            var previousForDelta = cachedBaseSnapshot
            if let firebase, previousForDelta == nil, remote.revision > 0 {
                // First migration after update with unsynced local edits: fetch remote base once so we send only the delta.
                let fetched = try await firebase.read(item, known: 0)
                if let envelope = fetched.envelope { cachedEnvelopes[item] = envelope }
                if fetched.revision == remote.revision, let baseRemote = fetched.snapshot {
                    previousForDelta = baseRemote
                }
            }
            finalSnapshot = local
            revision = try await upload(
                local,
                previousSnapshot: previousForDelta,
                item: item,
                revision: revision,
                endpoint: endpoint,
                request: request,
                token: token,
                firebase: firebase
            )
        } else if let incoming = remote.snapshot, choice == nil {
            // Concurrent edits on both devices: run 3-way semantic merge instead of dropping edits into a manual conflict.
            let commonBase = cachedBaseSnapshot ?? item.emptySnapshot()
            let merged = try item.merge(base: commonBase, local: local, remote: incoming)
            guard try storage.cloudSnapshot(replacing: nil, current: nil) == local else {
                throw CloudError.changed
            }
            if merged == local {
                finalSnapshot = local
            } else {
                finalSnapshot = try storage.cloudSnapshot(replacing: merged, current: local)
                await request.onDatasetApplied?(item)
            }
            if merged != incoming {
                revision = try await upload(
                    finalSnapshot,
                    previousSnapshot: incoming,
                    item: item,
                    revision: revision,
                    endpoint: endpoint,
                    request: request,
                    token: token,
                    firebase: firebase
                )
            }
        } else {
            return DatasetSyncResult(changed: true, conflictRevision: .set(remote.revision))
        }

        try FileManager.default.createDirectory(at: request.directory, withIntermediateDirectories: true)
        let appliedHash = try ProgressDataset.fingerprint(finalSnapshot)
        let baseline = Baseline(revision: revision, fingerprint: appliedHash)
        try JSONEncoder().encode(baseline).write(to: file, options: .atomic)
        writeCachedSnapshot(finalSnapshot, in: request.directory, dataset: item)
        stamps[item] = databaseStamp(item, fileURL: request.databaseURLs[item])
        return DatasetSyncResult(changed: true, conflictRevision: .clear)
    }

    // MARK: - Disk Cache Helpers

    private func readBaseline(in directory: URL, dataset: ProgressDataset) -> Baseline? {
        let file = directory.appending(path: "\(dataset.rawValue)-baseline.json")
        return (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(Baseline.self, from: $0) }
    }

    private func snapshotCacheFile(in directory: URL, dataset: ProgressDataset) -> URL {
        directory.appending(path: "\(dataset.rawValue)-snapshot.bin")
    }

    private func readCachedSnapshot(in directory: URL, dataset: ProgressDataset) -> ProgressSnapshot? {
        guard let raw = try? Data(contentsOf: snapshotCacheFile(in: directory, dataset: dataset)),
              let decompressed = try? WireCompression.decompress(raw),
              let snapshot = try? JSONDecoder().decode(ProgressSnapshot.self, from: decompressed) else {
            return nil
        }
        return snapshot
    }

    private func writeCachedSnapshot(_ snapshot: ProgressSnapshot, in directory: URL, dataset: ProgressDataset) {
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        guard let encoded = try? encoder.encode(snapshot) else { return }
        let compressed = WireCompression.compress(encoded)
        try? compressed.write(to: snapshotCacheFile(in: directory, dataset: dataset), options: .atomic)
    }

    private func databaseStamp(_ dataset: ProgressDataset, fileURL: URL?) -> UInt64? {
        guard let fileURL else { return nil }
        let paths = [fileURL.path, fileURL.path + "-wal"]
        var hash: UInt64 = 14695981039346656037
        let fm = FileManager.default
        for path in paths {
            guard let attrs = try? fm.attributesOfItem(atPath: path) else { continue }
            let size = (attrs[.size] as? NSNumber)?.uint64Value ?? 0
            let mod = UInt64(((attrs[.modificationDate] as? Date)?.timeIntervalSince1970 ?? 0) * 1000.0)
            hash ^= mod
            hash = hash &* 1099511628211
            hash ^= size
            hash = hash &* 1099511628211
        }
        return hash
    }

    // MARK: - Upload & HTTP Helpers

    private func makeFirebaseProgress(_ request: CloudSyncRequest) throws -> FirebaseProgress? {
        guard request.configuration.firebaseAPIKey != nil else { return nil }
        let tokenProvider = request.tokenProvider
        let apiSession = request.apiSession
        return try FirebaseProgress(uid: request.accountID) { url, method, body in
            let token = try await tokenProvider(false)
            let reply = try await Self.performHTTP(url, session: apiSession, accessToken: token, method: method, body: body)
            if reply.0 != 401 { return reply }
            let refreshed = try await tokenProvider(true)
            return try await Self.performHTTP(url, session: apiSession, accessToken: refreshed, method: method, body: body)
        }
    }

    private func upload(
        _ snapshot: ProgressSnapshot,
        previousSnapshot: ProgressSnapshot? = nil,
        item: ProgressDataset,
        revision: Int,
        endpoint: URL,
        request: CloudSyncRequest,
        token: String,
        firebase: FirebaseProgress?
    ) async throws -> Int {
        if let firebase {
            let result = try await firebase.write(
                item,
                snapshot: snapshot,
                previousSnapshot: previousSnapshot,
                cachedEnvelope: cachedEnvelopes[item],
                revision: revision,
                allowV2: allowV2Writes
            )
            if !result.usedV2 {
                allowV2Writes = false
                cachedEnvelopes[item] = nil
            } else if let envelope = result.envelope {
                cachedEnvelopes[item] = envelope
            }
            return result.revision
        }
        let update = try JSONEncoder().encode(Remote(revision: revision, snapshot: snapshot))
        let (data, _) = try await requestWithRefresh(
            apiSession: request.apiSession,
            tokenProvider: request.tokenProvider,
            initialToken: token,
            url: endpoint,
            method: "PUT",
            body: update
        )
        return try JSONDecoder().decode(Remote.self, from: data).revision
    }

    private func requestWithRefresh(
        apiSession: URLSession,
        tokenProvider: @Sendable (_ forceRefresh: Bool) async throws -> String,
        initialToken: String,
        url: URL,
        method: String = "GET",
        body: Data? = nil,
        contentType: String = "application/json"
    ) async throws -> (Data, String) {
        do {
            let data = try await Self.request(
                url,
                session: apiSession,
                accessToken: initialToken,
                method: method,
                body: body,
                contentType: contentType
            )
            return (data, initialToken)
        } catch CloudError.signIn {
            Self.logger.warning("\(method, privacy: .public) \(url.path, privacy: .public) returned 401; forcing token refresh")
            let refreshed = try await tokenProvider(true)
            let data = try await Self.request(
                url,
                session: apiSession,
                accessToken: refreshed,
                method: method,
                body: body,
                contentType: contentType
            )
            return (data, refreshed)
        }
    }

    private func firebaseAuth(_ configuration: CloudConfiguration, apiSession: URLSession) -> FirebaseEmailAuth? {
        guard let key = configuration.firebaseAPIKey else { return nil }
        return FirebaseEmailAuth(key: key) { url, body, contentType in
            try await Self.performHTTP(url, session: apiSession, method: "POST", body: body, contentType: contentType, timeout: 45)
        }
    }

    private func tokenFormBody(configuration: CloudConfiguration, parameters: [String: String]) -> Data? {
        var form = URLComponents()
        form.queryItems = (parameters.merging([
            "client_id": configuration.clientID,
            "resource": configuration.origin.absoluteString,
        ]) { existing, _ in existing })
            .map { URLQueryItem(name: $0.key, value: $0.value) }
        return form.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B").data(using: .utf8)
    }

    private func token(
        configuration: CloudConfiguration,
        parameters: [String: String],
        apiSession: URLSession
    ) async throws -> CloudTokens {
        let data = try await Self.request(
            configuration.issuer.appending(path: "oauth2/token"),
            session: apiSession,
            method: "POST",
            body: tokenFormBody(configuration: configuration, parameters: parameters),
            contentType: "application/x-www-form-urlencoded",
            timeout: 45
        )
        return try JSONDecoder().decode(CloudTokens.self, from: data)
    }

    private static func profileClaims(fromIDToken token: String?) -> (email: String?, name: String?) {
        guard let token else { return (nil, nil) }
        let parts = token.split(separator: ".")
        guard parts.count == 3 else { return (nil, nil) }
        var payload = String(parts[1]).replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        let rem = payload.count % 4
        if rem > 0 { payload += String(repeating: "=", count: 4 - rem) }
        guard let data = Data(base64Encoded: payload),
              let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return (nil, nil) }
        let email = (json["email"] as? String).flatMap { $0.isEmpty ? nil : $0 }
        let name = (json["name"] as? String).flatMap { $0.isEmpty ? nil : $0 }
        return (email, name)
    }

    nonisolated static func performHTTP(
        _ url: URL,
        session: URLSession,
        accessToken: String? = nil,
        method: String = "GET",
        body: Data? = nil,
        contentType: String = "application/json",
        timeout: TimeInterval = 120
    ) async throws -> (Int, Data) {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        request.httpMethod = method
        request.httpBody = body
        if body != nil { request.setValue(contentType, forHTTPHeaderField: "Content-Type") }
        if let accessToken { request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization") }
        do {
            let (data, response) = try await session.data(for: request)
            guard let http = response as? HTTPURLResponse else { throw CloudError.connection }
            return (http.statusCode, data)
        } catch is CancellationError {
            throw CancellationError()
        } catch let failure as CloudError {
            throw failure
        } catch {
            throw CloudError.connection
        }
    }

    nonisolated static func request(
        _ url: URL,
        session: URLSession,
        accessToken: String? = nil,
        method: String = "GET",
        body: Data? = nil,
        contentType: String = "application/json",
        timeout: TimeInterval = 120
    ) async throws -> Data {
        let (status, data) = try await performHTTP(
            url,
            session: session,
            accessToken: accessToken,
            method: method,
            body: body,
            contentType: contentType,
            timeout: timeout
        )
        switch status {
        case 200: return data
        case 401: throw CloudError.signIn
        case 409: throw CloudError.changed
        case 400:
            logger.warning("\(method, privacy: .public) \(url.path, privacy: .public) returned 400")
            throw CloudError.invalidData
        default:
            logger.warning("\(method, privacy: .public) \(url.path, privacy: .public) returned \(status)")
            throw CloudError.connection
        }
    }
}
