import AppFoundation
import AuthenticationServices
import CryptoKit
import Foundation
import OSLog
import Security
import UIKit

public struct CloudConfiguration: Equatable, Sendable {
    public let origin: URL
    public let issuer: URL
    public let clientID: String
    public var firebaseAPIKey: String?

    public init(origin: URL, issuer: URL, clientID: String, firebaseAPIKey: String? = nil) {
        self.origin = origin
        self.issuer = issuer
        self.clientID = clientID
        self.firebaseAPIKey = firebaseAPIKey
    }

    public static func fromInfoDictionary(_ info: [String: Any]) -> Self? {
        if let key = info["QiraatFirebaseAPIKey"] as? String, key.hasPrefix("AIza"),
           let origin = URL(string: "https://qiraat-mobile-sync.firebaseapp.com") {
            return Self(origin: origin, issuer: origin, clientID: "", firebaseAPIKey: key)
        }
        guard let originRaw = info["QiraatCloudOrigin"] as? String,
              let origin = URL(string: originRaw), origin.scheme == "https",
              let issuerRaw = info["QiraatCloudIssuer"] as? String,
              let issuer = URL(string: issuerRaw), issuer.scheme == "https",
              let id = info["QiraatCloudClientID"] as? String, !id.isEmpty else {
            return nil
        }
        return Self(origin: origin, issuer: issuer, clientID: id)
    }

    public var redirect: String {
        origin.appending(path: "auth/mobile-callback").absoluteString
    }
}

@MainActor
@Observable
public final class CloudAccount: CloudSyncPort {
    private struct Session: Codable {
        let accountID: String
        let accessToken: String
        let refreshToken: String?
        let expiry: Date
        let issuer: URL
        var email: String? = nil
        var name: String? = nil
    }

    public typealias Resolution = CloudResolution

    /// Seconds between foreground syncs. Firebase mode backs off cleanly while idle (30s -> 60s -> 120s)
    /// and checks a single shared `meta` doc (1 read total); local edits push within seconds via `scheduleSync`.
    public var liveSyncInterval: Int {
        guard usesFirebase else { return 5 }
        switch consecutiveNoChangePolls {
        case 0..<2: return 30
        case 2..<5: return 60
        default: return 120
        }
    }

    public var usesFirebase: Bool { configuration?.firebaseAPIKey != nil }

    private static let logger = Logger(subsystem: "com.shazlka.qiraat", category: "CloudSync")

    public let configuration: CloudConfiguration?
    /// In-memory only: no cookies or credentials from sign-in ever reach disk.
    public var authSession = URLSession(configuration: .ephemeral)
    public var apiSession = URLSession.shared

    @ObservationIgnored public let worker: CloudSyncWorker
    @ObservationIgnored private var session: Session?
    @ObservationIgnored private var refreshTask: Task<String, Error>?
    @ObservationIgnored private var activeSyncTask: Task<Void, Never>?
    @ObservationIgnored private var browser: ASWebAuthenticationSession?
    @ObservationIgnored private let anchor = CloudBrowserAnchor()
    @ObservationIgnored private let persistKeychain: Bool
    @ObservationIgnored private var consecutiveNoChangePolls = 0
    @ObservationIgnored private var scheduledSyncTasks: [ProgressDataset: Task<Void, Never>] = [:]
    @ObservationIgnored private var pendingDatasets: Set<ProgressDataset> = []
    @ObservationIgnored private var lastScreenSyncAt: [ProgressDataset: Date] = [:]
    @ObservationIgnored private var storages: [ProgressDataset: any CloudDatasetStoragePort]
    @ObservationIgnored private var databaseURLs: [ProgressDataset: URL]
    @ObservationIgnored private var guestSnapshotProvider: (@Sendable (ProgressDataset) throws -> ProgressSnapshot?)?
    @ObservationIgnored private var onDatasetApplied: (@MainActor (ProgressDataset) -> Void)?

    public var isSignedIn: Bool { session != nil }
    public var accountID: String? { session?.accountID }
    public var email: String? { session?.email }

    /// The name to show for the account: its name, else the part of the email before the @, else a short id.
    public var displayName: String? {
        guard let session else { return nil }
        if let name = session.name, !name.isEmpty { return name }
        if let email = session.email, let local = email.split(separator: "@").first { return String(local) }
        return "مستخدم Qiraat #\(session.accountID.prefix(6))"
    }

    public private(set) var preparing = false
    public private(set) var busy = false
    public private(set) var lastSync: Date?
    public private(set) var conflicts: [ProgressDataset: Int] = [:]
    public var error: String?

    public init(
        configuration: CloudConfiguration?,
        persistKeychain: Bool = true,
        storages: [ProgressDataset: any CloudDatasetStoragePort] = [:],
        databaseURLs: [ProgressDataset: URL] = [:],
        guestSnapshotProvider: (@Sendable (ProgressDataset) throws -> ProgressSnapshot?)? = nil,
        onDatasetApplied: (@MainActor (ProgressDataset) -> Void)? = nil,
        worker: CloudSyncWorker = CloudSyncWorker()
    ) {
        self.configuration = configuration
        self.persistKeychain = persistKeychain
        self.storages = storages
        self.databaseURLs = databaseURLs
        self.guestSnapshotProvider = guestSnapshotProvider
        self.onDatasetApplied = onDatasetApplied
        self.worker = worker

#if DEBUG
        if ProcessInfo.processInfo.environment["QIRAAT_TEST_ISOLATION"] == "1" { return }
#endif
        guard persistKeychain else { return }
        if let bytes = Self.keychainData(),
           let saved = try? JSONDecoder().decode(Session.self, from: bytes),
           saved.issuer == configuration?.issuer {
            session = saved
            preparing = needsSetup
        }
    }

    public var directory: URL? {
        guard let session else { return nil }
        let key = SHA256.hash(data: Data("\(session.issuer.absoluteString)|\(session.accountID)".utf8))
            .map { String(format: "%02x", $0) }.joined()
        return URL.applicationSupportDirectory.appending(path: "CloudAccounts/\(key)", directoryHint: .isDirectory)
    }

    private var setupMarker: URL? { directory?.appending(path: "setup-completed") }

    private var needsSetup: Bool {
        setupMarker.map { !FileManager.default.fileExists(atPath: $0.path) } ?? false
    }

    /// Attaches dataset storage ports and callbacks after stores are loaded.
    public func attach(
        storages: [ProgressDataset: any CloudDatasetStoragePort],
        databaseURLs: [ProgressDataset: URL] = [:],
        guestSnapshotProvider: (@Sendable (ProgressDataset) throws -> ProgressSnapshot?)? = nil,
        onDatasetApplied: (@MainActor (ProgressDataset) -> Void)? = nil
    ) {
        self.storages = storages
        self.databaseURLs = databaseURLs
        if let guestSnapshotProvider {
            self.guestSnapshotProvider = guestSnapshotProvider
        }
        if let onDatasetApplied {
            self.onDatasetApplied = onDatasetApplied
        }
    }

    public func finishSetup() {
        guard !busy, let directory, let setupMarker else { return }
        do {
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            try Data().write(to: setupMarker, options: .atomic)
            preparing = false
        } catch {
            self.error = CloudError.invalidData.errorDescription
        }
    }

    /// Signs in or registers with email and password entirely inside the app. No browser is opened.
    public func signIn(email: String, password: String, create: Bool) async {
        guard !busy, session == nil, let config = configuration else { return }
        busy = true
        error = nil
        defer { busy = false }
        do {
            let address = Self.normalizedEmail(email)
            let result = try await worker.signIn(
                configuration: config,
                email: address,
                password: password,
                create: create,
                authSession: authSession,
                apiSession: apiSession
            )
            try saveSession(
                result.tokens,
                config: config,
                accountID: result.accountID,
                email: result.email,
                name: result.name
            )
            preparing = needsSetup
        } catch is CancellationError {
        } catch let failure as FirebaseEmailAuth.Failure {
            switch failure {
            case .invalidCredentials:
                self.error = "البريد الإلكتروني أو كلمة المرور غير صحيحة."
            case .invalidEmail:
                self.error = CloudAuthError.invalidEmail.errorDescription
            case .weakPassword:
                self.error = "كلمة المرور ضعيفة. يجب أن تكون ٦ أحرف على الأقل."
            case .emailExists:
                self.error = CloudAuthError.emailTaken.errorDescription
            case .rateLimited:
                self.error = CloudAuthError.rateLimited.errorDescription
            case .userDisabled:
                self.error = "تم تعطيل هذا الحساب."
            case .expired:
                self.error = CloudError.sessionExpired.errorDescription
            case .unavailable:
                self.error = CloudError.connection.errorDescription
            }
        } catch let failure as CloudAuthError {
            self.error = failure.errorDescription
        } catch let failure as CloudError {
            self.error = failure.errorDescription
        } catch is URLError {
            self.error = CloudError.connection.errorDescription
        } catch {
            self.error = CloudError.signIn.errorDescription
        }
    }

    /// Google sign-in still needs the provider's own page, so it is the only path that opens a browser.
    public func signInWithBrowser() async {
        guard !busy, session == nil, let config = configuration, !usesFirebase else { return }
        busy = true
        error = nil
        defer { busy = false }
        do {
            let (verifier, challenge, state) = try Self.pkce()
            let callback = try await openBrowser(config.authorizeURL(challenge: challenge, state: state))
            let parts = URLComponents(url: callback, resolvingAgainstBaseURL: false)
            guard parts?.host == "cloud", parts?.path == "/callback",
                  parts?.queryItems?.first(where: { $0.name == "state" })?.value == state,
                  let code = parts?.queryItems?.first(where: { $0.name == "code" })?.value else {
                throw CloudError.signIn
            }
            let result = try await worker.completeOAuthSignIn(
                configuration: config,
                code: code,
                verifier: verifier,
                apiSession: apiSession
            )
            try saveSession(
                result.tokens,
                config: config,
                accountID: result.accountID,
                email: result.email,
                name: result.name
            )
            preparing = needsSetup
        } catch let authError as ASWebAuthenticationSessionError where authError.code == .canceledLogin {
        } catch let failure as CloudError {
            self.error = failure.errorDescription
        } catch is URLError {
            self.error = CloudError.connection.errorDescription
        } catch {
            self.error = CloudError.signIn.errorDescription
        }
    }

    public func sendFirebaseVerification() async throws {
        guard !busy, let config = configuration, usesFirebase else { throw CloudError.unavailable }
        busy = true
        defer { busy = false }
        let token = try await accessToken(config)
        try await worker.sendFirebaseVerification(configuration: config, idToken: token, apiSession: apiSession)
    }

    public func sendFirebaseReset(email: String) async throws {
        guard let config = configuration, usesFirebase else { throw CloudError.unavailable }
        try await worker.sendFirebaseReset(
            configuration: config,
            email: Self.normalizedEmail(email),
            apiSession: apiSession
        )
    }

    public func signOut() {
        guard !busy else { return }
        if persistKeychain {
            let status = SecItemDelete(Self.keychainQuery as CFDictionary)
            guard status == errSecSuccess || status == errSecItemNotFound else {
                error = CloudError.signIn.errorDescription
                return
            }
        }
        revoke(session)
        for task in scheduledSyncTasks.values { task.cancel() }
        scheduledSyncTasks = [:]
        pendingDatasets = []
        consecutiveNoChangePolls = 0
        session = nil
        preparing = false
        error = nil
        lastSync = nil
        conflicts = [:]
        let worker = self.worker
        Task { await worker.reset() }
    }

    /// Schedules a debounced incremental upload for a single dataset after local progress changes.
    public func scheduleSync(
        _ dataset: ProgressDataset,
        delay: TimeInterval = 2.0,
        coalesceWithoutReset: Bool = false
    ) {
        guard session != nil, !preparing, storages[dataset] != nil else { return }
        pendingDatasets.insert(dataset)
        consecutiveNoChangePolls = 0
        if coalesceWithoutReset, scheduledSyncTasks[dataset] != nil { return }
        scheduledSyncTasks[dataset]?.cancel()
        scheduledSyncTasks[dataset] = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(max(0.2, delay)))
            guard !Task.isCancelled, let self else { return }
            self.scheduledSyncTasks[dataset] = nil
            await self.sync(dataset: dataset, coalesceIfActive: false)
        }
    }

    /// Flushes any locally mutated datasets immediately when leaving the screen or moving to background.
    public func flushPendingSync() {
        guard session != nil, !preparing, !pendingDatasets.isEmpty else { return }
        for task in scheduledSyncTasks.values { task.cancel() }
        scheduledSyncTasks = [:]
        let dirty = Array(pendingDatasets)
        var backgroundID: UIBackgroundTaskIdentifier = .invalid
        backgroundID = UIApplication.shared.beginBackgroundTask(withName: "QiraatFirebaseFlush") {
            if backgroundID != .invalid {
                UIApplication.shared.endBackgroundTask(backgroundID)
                backgroundID = .invalid
            }
        }
        Task { @MainActor [weak self] in
            defer {
                if backgroundID != .invalid {
                    UIApplication.shared.endBackgroundTask(backgroundID)
                    backgroundID = .invalid
                }
            }
            guard let self else { return }
            for item in dirty {
                await self.sync(dataset: item, coalesceIfActive: false)
            }
        }
    }

    /// Pulls/pushes when opening Statistics or Memorization if not synced very recently.
    public func syncOnScreenAppear(dataset: ProgressDataset) async {
        guard session != nil, !preparing else { return }
        if pendingDatasets.contains(dataset) || Date().timeIntervalSince(lastScreenSyncAt[dataset] ?? .distantPast) >= 10 {
            lastScreenSyncAt[dataset] = Date()
            await sync(dataset: dataset)
        }
    }

    public func syncNow(dataset: ProgressDataset? = nil) async {
        await sync(resolution: nil, dataset: dataset, importGuest: false)
    }

    public func sync(
        resolution: Resolution? = nil,
        dataset: ProgressDataset? = nil,
        importGuest: Bool = false,
        coalesceIfActive: Bool = true
    ) async {
        let isExplicit = resolution != nil || dataset != nil || importGuest || !coalesceIfActive
        if let existing = activeSyncTask {
            await existing.value
            if !isExplicit { return }
        }
        guard !busy, let accountID = session?.accountID, let config = configuration, let directory else { return }

        let storagesSnapshot = storages
        let databaseURLsSnapshot = resolvedDatabaseURLs()
        let openConflictsSnapshot = conflicts
        let pendingDatasetsSnapshot = pendingDatasets
        let apiSessionSnapshot = apiSession
        let guestProvider = guestSnapshotProvider
        let tokenProvider: @Sendable (_ forceRefresh: Bool) async throws -> String = { [weak self] forceRefresh in
            guard let self else { throw CloudError.sessionExpired }
            return try await self.accessToken(config, expectedAccountID: accountID, forceRefresh: forceRefresh)
        }
        let appliedCallback: @Sendable (ProgressDataset) async -> Void = { [weak self] applied in
            await MainActor.run {
                self?.onDatasetApplied?(applied)
            }
        }

        let task = Task { @MainActor in
            busy = true
            error = nil
            defer {
                busy = false
                activeSyncTask = nil
            }

            let request = CloudSyncRequest(
                configuration: config,
                accountID: accountID,
                directory: directory,
                storages: storagesSnapshot,
                databaseURLs: databaseURLsSnapshot,
                resolution: resolution,
                dataset: dataset,
                importGuest: importGuest,
                openConflicts: openConflictsSnapshot,
                pendingDatasets: pendingDatasetsSnapshot,
                coalesceIfActive: coalesceIfActive,
                apiSession: apiSessionSnapshot,
                tokenProvider: tokenProvider,
                guestSnapshotProvider: guestProvider,
                onDatasetApplied: appliedCallback
            )

            let outcome = await worker.sync(request)

            for item in outcome.syncedDatasets {
                pendingDatasets.remove(item)
            }
            for item in outcome.clearedConflicts {
                conflicts[item] = nil
            }
            for (item, rev) in outcome.newConflicts {
                conflicts[item] = rev
            }
            if let syncedAt = outcome.lastSyncDate {
                lastSync = syncedAt
            }
            if let message = outcome.errorMessage {
                self.error = message
            }
            if outcome.didExpireSession, session?.accountID == accountID {
                clearExpiredSession()
            }
            consecutiveNoChangePolls = outcome.anyChanged ? 0 : min(consecutiveNoChangePolls + 1, 10)
        }
        activeSyncTask = task
        await task.value
    }

    // MARK: - Testing & Token Management

    public func seedSessionForTesting(
        accountID: String,
        accessToken: String,
        refreshToken: String?,
        expiry: Date,
        email: String? = nil,
        name: String? = nil
    ) {
        guard let issuer = configuration?.issuer else { return }
        session = Session(
            accountID: accountID,
            accessToken: accessToken,
            refreshToken: refreshToken,
            expiry: expiry,
            issuer: issuer,
            email: email,
            name: name
        )
    }

    public func accessToken(_ config: CloudConfiguration, forceRefresh: Bool = false) async throws -> String {
        try await accessToken(config, expectedAccountID: nil, forceRefresh: forceRefresh)
    }

    private func accessToken(
        _ config: CloudConfiguration,
        expectedAccountID: String?,
        forceRefresh: Bool
    ) async throws -> String {
        if let inFlight = refreshTask {
            return try await inFlight.value
        }
        guard let session else {
            throw expectedAccountID != nil ? CloudError.sessionExpired : CloudError.signIn
        }
        if let expectedAccountID, session.accountID != expectedAccountID {
            throw CloudError.sessionExpired
        }
        if !forceRefresh, session.expiry.timeIntervalSinceNow > 60 {
            return session.accessToken
        }
        guard let refresh = session.refreshToken, !refresh.isEmpty else {
            if !forceRefresh, session.expiry.timeIntervalSinceNow > 0 { return session.accessToken }
            clearExpiredSession()
            throw CloudError.sessionExpired
        }

        let accountID = session.accountID
        let worker = self.worker
        let apiSession = self.apiSession
        let task = Task<String, Error> { @MainActor in
            let tokens: CloudTokens
            if config.firebaseAPIKey != nil {
                do {
                    tokens = try await worker.refreshFirebaseToken(
                        configuration: config,
                        refreshToken: refresh,
                        expectedAccountID: accountID,
                        apiSession: apiSession
                    )
                } catch FirebaseEmailAuth.Failure.expired {
                    clearExpiredSession()
                    throw CloudError.sessionExpired
                } catch {
                    throw CloudError.connection
                }
            } else {
                do {
                    tokens = try await worker.refreshOAuthTokens(
                        configuration: config,
                        refreshToken: refresh,
                        apiSession: apiSession
                    )
                } catch CloudError.sessionExpired {
                    clearExpiredSession()
                    throw CloudError.sessionExpired
                }
            }
            guard self.session?.accountID == accountID else { throw CloudError.sessionExpired }
            try saveSession(tokens, config: config, accountID: accountID, fallbackRefresh: refresh)
            Self.logger.debug("refreshed access token cleanly")
            return tokens.access_token
        }
        refreshTask = task
        defer { refreshTask = nil }
        return try await task.value
    }

    public func requestWithRefresh(
        _ config: CloudConfiguration,
        initialToken: String,
        url: URL,
        method: String = "GET",
        body: Data? = nil,
        contentType: String = "application/json"
    ) async throws -> (Data, String) {
        do {
            let data = try await CloudSyncWorker.request(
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
            let refreshed = try await accessToken(config, forceRefresh: true)
            let data = try await CloudSyncWorker.request(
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

    // MARK: - Private Helpers

    private func resolvedDatabaseURLs() -> [ProgressDataset: URL] {
        var urls = databaseURLs
        for (dataset, storage) in storages where urls[dataset] == nil {
            if let dbPort = storage as? any BackupDatabasePort {
                urls[dataset] = dbPort.databaseURL
            }
        }
        return urls
    }

    private static func normalizedEmail(_ raw: String) -> String {
        raw.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\u{200E}\u{200F}\u{FEFF}")))
    }

    nonisolated static func pkce() throws -> (verifier: String, challenge: String, state: String) {
        let verifier = try random()
        return (verifier, base64URL(Data(SHA256.hash(data: Data(verifier.utf8)))), try random())
    }

    /// Best effort: tells the server to forget the refresh token. Signing out never waits for or depends on it.
    private func revoke(_ session: Session?) {
        guard let config = configuration, config.firebaseAPIKey == nil, let token = session?.refreshToken else { return }
        var form = URLComponents()
        form.queryItems = ["token": token, "token_type_hint": "refresh_token", "client_id": config.clientID]
            .map { URLQueryItem(name: $0.key, value: $0.value) }
        var request = URLRequest(url: config.issuer.appending(path: "oauth2/revoke"), timeoutInterval: 15)
        request.httpMethod = "POST"
        request.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
        request.httpBody = form.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B").data(using: .utf8)
        let urlSession = authSession
        Task.detached { _ = try? await urlSession.data(for: request) }
    }

    private func clearExpiredSession() {
        if persistKeychain {
            _ = SecItemDelete(Self.keychainQuery as CFDictionary)
        }
        session = nil
        preparing = false
        conflicts = [:]
        error = CloudError.sessionExpired.errorDescription
    }

    private func openBrowser(_ url: URL) async throws -> URL {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        guard let scene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first else {
            throw CloudError.signIn
        }
        anchor.windowScene = scene
        return try await withCheckedThrowingContinuation { continuation in
            let browser = ASWebAuthenticationSession(url: url, callbackURLScheme: "com.shazlka.qiraat") { url, error in
                if let url { continuation.resume(returning: url) }
                else { continuation.resume(throwing: error ?? CloudError.signIn) }
            }
            browser.presentationContextProvider = anchor
            browser.prefersEphemeralWebBrowserSession = true
            self.browser = browser
            if !browser.start() { continuation.resume(throwing: CloudError.signIn) }
        }
    }

    private func saveSession(
        _ tokens: CloudTokens,
        config: CloudConfiguration,
        accountID: String,
        fallbackRefresh: String? = nil,
        email: String? = nil,
        name: String? = nil
    ) throws {
        // A token refresh keeps the account details the person signed in with.
        let known = session?.accountID == accountID ? session : nil
        let saved = Session(
            accountID: accountID,
            accessToken: tokens.access_token,
            refreshToken: tokens.refresh_token ?? fallbackRefresh,
            expiry: Date().addingTimeInterval(TimeInterval(tokens.expires_in)),
            issuer: config.issuer,
            email: email ?? known?.email,
            name: name ?? known?.name
        )
        let data = try JSONEncoder().encode(saved)
        if persistKeychain {
            let query = Self.keychainQuery
            let updated = SecItemUpdate(query as CFDictionary, [kSecValueData: data] as CFDictionary)
            if updated == errSecItemNotFound {
                var insertion = query
                insertion[kSecValueData] = data
                insertion[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
                guard SecItemAdd(insertion as CFDictionary, nil) == errSecSuccess else { throw CloudError.signIn }
            } else if updated != errSecSuccess {
                throw CloudError.signIn
            }
        }
        session = saved
    }

    private static var keychainQuery: [CFString: Any] {
        [kSecClass: kSecClassGenericPassword, kSecAttrService: "com.shazlka.qiraat.cloud", kSecAttrAccount: "session"]
    }

    private static func keychainData() -> Data? {
        var query = keychainQuery
        query[kSecReturnData] = true
        var value: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &value) == errSecSuccess else { return nil }
        return value as? Data
    }

    private nonisolated static func base64URL(_ data: Data) -> String {
        data.base64EncodedString().replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    private nonisolated static func random() throws -> String {
        var bytes = [UInt8](repeating: 0, count: 32)
        guard SecRandomCopyBytes(kSecRandomDefault, bytes.count, &bytes) == errSecSuccess else { throw CloudError.signIn }
        return base64URL(Data(bytes))
    }
}

@MainActor
private final class CloudBrowserAnchor: NSObject, ASWebAuthenticationPresentationContextProviding {
    weak var windowScene: UIWindowScene?

    func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        let scene = windowScene
            ?? scenes.first { $0.activationState == .foregroundActive }
            ?? scenes.first!
        return scene.windows.first(where: \.isKeyWindow)
            ?? scene.windows.first
            ?? ASPresentationAnchor(windowScene: scene)
    }
}
