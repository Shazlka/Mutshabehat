import AuthenticationServices
import CryptoKit
import Foundation
import OSLog
import Security
import UIKit

enum CloudError: LocalizedError, Equatable {
    case unavailable, signIn, sessionExpired, invalidData, changed, connection

    var errorDescription: String? {
        switch self {
        case .unavailable: "خدمة المزامنة غير مهيأة في هذا الإصدار."
        case .signIn: "تعذر تسجيل الدخول. حاول مرة أخرى."
        case .sessionExpired: "انتهت جلسة السحابة. يرجى تسجيل الدخول مرة أخرى."
        case .invalidData: "تعذر قراءة بيانات التقدم."
        case .changed: "تغيّرت البيانات أثناء المزامنة. أعد المحاولة."
        case .connection: "تعذر الاتصال بالمزامنة. تقدّمك محفوظ على الجهاز."
        }
    }
}

struct CloudConfiguration {
    let origin: URL
    let issuer: URL
    let clientID: String
    var firebaseAPIKey: String? = nil

    static var current: Self? {
        let info = Bundle.main.infoDictionary ?? [:]
        if let key = info["QiraatFirebaseAPIKey"] as? String, key.hasPrefix("AIza"),
           let origin = URL(string: "https://qiraat-mobile-sync.firebaseapp.com") {
            return Self(origin: origin, issuer: origin, clientID: "", firebaseAPIKey: key)
        }
        guard let origin = info["QiraatCloudOrigin"] as? String, let origin = URL(string: origin), origin.scheme == "https",
              let issuer = info["QiraatCloudIssuer"] as? String, let issuer = URL(string: issuer), issuer.scheme == "https",
              let id = info["QiraatCloudClientID"] as? String, !id.isEmpty else { return nil }
        return Self(origin: origin, issuer: issuer, clientID: id)
    }

    var redirect: String { origin.appending(path: "auth/mobile-callback").absoluteString }
}

@MainActor
@Observable
final class CloudAccount {
    private struct Tokens: Codable {
        let access_token: String
        let refresh_token: String?
        let expires_in: Int
        var id_token: String? = nil
    }

    private struct Session: Codable {
        let accountID: String
        let accessToken: String
        let refreshToken: String?
        let expiry: Date
        let issuer: URL
        var email: String? = nil
        var name: String? = nil
    }

    private struct Remote: Codable {
        let revision: Int
        let snapshot: ProgressSnapshot?
        var unchanged: Bool? = nil
    }

    private struct Baseline: Codable {
        let revision: Int
        let fingerprint: String
    }

    enum Resolution { case device, cloud }

    /// Seconds between foreground syncs. Firebase mode backs off cleanly while idle (30s -> 60s -> 120s)
    /// and checks a single shared `meta` doc (1 read total); local edits push within seconds via `scheduleSync`.
    var liveSyncInterval: Int {
        guard usesFirebase else { return 5 }
        switch consecutiveNoChangePolls {
        case 0..<2: return 30
        case 2..<5: return 60
        default: return 120
        }
    }
    var usesFirebase: Bool { configuration?.firebaseAPIKey != nil }
    private static let logger = Logger(subsystem: "com.shazlka.qiraat", category: "CloudSync")

    let configuration: CloudConfiguration?
    /// In-memory only: no cookies or credentials from sign-in ever reach disk.
    var authSession = URLSession(configuration: .ephemeral)
    var apiSession = URLSession.shared
    private var session: Session?
    private var refreshTask: Task<String, Error>?
    private var activeSyncTask: Task<Void, Never>?
    private var browser: ASWebAuthenticationSession?
    private let anchor = CloudBrowserAnchor()
    private let persistKeychain: Bool
    private var stamps: [ProgressDataset: UInt64] = [:]
    private var cachedEnvelopes: [ProgressDataset: FirebaseManifestEnvelope] = [:]
    private var allowV2Writes = true
    private var consecutiveNoChangePolls = 0
    private var scheduledSyncTasks: [ProgressDataset: Task<Void, Never>] = [:]
    private var pendingDatasets: Set<ProgressDataset> = []
    private var lastScreenSyncAt: [ProgressDataset: Date] = [:]
    private weak var observedLibrary: MushafLibrary?
    var accountID: String? { session?.accountID }
    var email: String? { session?.email }
    /// The name to show for the account: its name, else the part of the email before the @, else a short id.
    var displayName: String? {
        guard let session else { return nil }
        if let name = session.name, !name.isEmpty { return name }
        if let email = session.email, let local = email.split(separator: "@").first { return String(local) }
        return "مستخدم Qiraat #\(session.accountID.prefix(6))"
    }
    private(set) var preparing = false
    private(set) var busy = false
    private(set) var lastSync: Date?
    private(set) var conflicts: [ProgressDataset: Int] = [:]
    var error: String?

    convenience init() {
        self.init(configuration: CloudConfiguration.current, persistKeychain: true)
    }

    init(configuration: CloudConfiguration?, persistKeychain: Bool = true) {
        self.configuration = configuration
        self.persistKeychain = persistKeychain
#if DEBUG
        if ProcessInfo.processInfo.environment["QIRAAT_TEST_ISOLATION"] == "1" { return }
#endif
        guard persistKeychain else { return }
        if let bytes = Self.keychainData(), let saved = try? JSONDecoder().decode(Session.self, from: bytes),
           saved.issuer == configuration?.issuer {
            session = saved
            preparing = needsSetup
        }
    }

    var directory: URL? {
        guard let session else { return nil }
        let key = SHA256.hash(data: Data("\(session.issuer.absoluteString)|\(session.accountID)".utf8))
            .map { String(format: "%02x", $0) }.joined()
        return URL.applicationSupportDirectory.appending(path: "CloudAccounts/\(key)", directoryHint: .isDirectory)
    }

    private var setupMarker: URL? { directory?.appending(path: "setup-completed") }

    private var needsSetup: Bool {
        setupMarker.map { !FileManager.default.fileExists(atPath: $0.path) } ?? false
    }

    func finishSetup() {
        guard !busy, let setupMarker else { return }
        do {
            try Data().write(to: setupMarker, options: .atomic)
            preparing = false
        } catch {
            self.error = CloudError.invalidData.errorDescription
        }
    }

    /// Signs in or registers with email and password entirely inside the app. No browser is opened.
    func signIn(email: String, password: String, create: Bool) async {
        guard !busy, session == nil, let config = configuration else { return }
        busy = true
        error = nil
        defer { busy = false }
        do {
            let address = Self.normalizedEmail(email)
            if let auth = firebaseAuth(config) {
                guard !address.isEmpty, address.utf8.count <= 254, !password.isEmpty, password.utf8.count <= 4096
                else { throw CloudError.signIn }
                let credential = try await auth.signIn(email: address, password: password, create: create)
                try saveSession(Tokens(access_token: credential.token, refresh_token: credential.refresh,
                                       expires_in: credential.expires), config: config, accountID: credential.uid, email: address)
                preparing = needsSetup
                return
            }
            let (verifier, challenge, state) = try Self.pkce()
            let client = CloudAuthClient(configuration: config, session: authSession)
            let code = try await client.authorize(email: address, password: password, create: create,
                                                  challenge: challenge, state: state)
            try await completeSignIn(config, code: code, verifier: verifier, email: address,
                                     name: create ? address.split(separator: "@").first.map(String.init) : nil)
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
    func signInWithBrowser() async {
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
                  let code = parts?.queryItems?.first(where: { $0.name == "code" })?.value else { throw CloudError.signIn }
            try await completeSignIn(config, code: code, verifier: verifier)
        } catch let authError as ASWebAuthenticationSessionError where authError.code == .canceledLogin {
        } catch let failure as CloudError {
            self.error = failure.errorDescription
        } catch is URLError {
            self.error = CloudError.connection.errorDescription
        } catch {
            self.error = CloudError.signIn.errorDescription
        }
    }

    func sendFirebaseVerification() async throws {
        guard !busy, let config = configuration, let auth = firebaseAuth(config) else { throw CloudError.unavailable }
        busy = true
        defer { busy = false }
        let token = try await accessToken(config)
        try await auth.sendVerification(idToken: token)
    }

    func sendFirebaseReset(email: String) async throws {
        guard let config = configuration, let auth = firebaseAuth(config) else { throw CloudError.unavailable }
        try await auth.sendReset(email: Self.normalizedEmail(email))
    }

    private static func normalizedEmail(_ raw: String) -> String {
        raw.trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "\u{200E}\u{200F}\u{FEFF}")))
    }

    private func firebaseAuth(_ config: CloudConfiguration) -> FirebaseEmailAuth? {
        guard let key = config.firebaseAPIKey else { return nil }
        return FirebaseEmailAuth(key: key) { url, body, contentType in
            try await self.performHTTP(url, method: "POST", body: body, contentType: contentType, timeout: 45)
        }
    }

    private func completeSignIn(_ config: CloudConfiguration, code: String, verifier: String,
                                email: String? = nil, name: String? = nil) async throws {
        let tokens = try await token(config, parameters: [
            "grant_type": "authorization_code", "code": code, "code_verifier": verifier, "redirect_uri": config.redirect,
        ])
        struct Identity: Decodable { let id: String }
        let data = try await request(config.origin.appending(path: "v1/account"), accessToken: tokens.access_token)
        let identity = try JSONDecoder().decode(Identity.self, from: data)
        let claims = Self.profileClaims(fromIDToken: tokens.id_token)
        try saveSession(tokens, config: config, accountID: identity.id, email: email ?? claims.email, name: name ?? claims.name)
        preparing = needsSetup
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

    private static func pkce() throws -> (verifier: String, challenge: String, state: String) {
        let verifier = try random()
        return (verifier, base64URL(Data(SHA256.hash(data: Data(verifier.utf8)))), try random())
    }

    func signOut() {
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
        stamps = [:]
        cachedEnvelopes = [:]
        consecutiveNoChangePolls = 0
        session = nil
        preparing = false
        error = nil
        lastSync = nil
        conflicts = [:]
    }

    /// Attaches a library reference so delayed background flushes have access to its stores even after views vanish.
    func attach(library: MushafLibrary) {
        observedLibrary = library
    }

    /// Schedules a debounced incremental upload for a single dataset after local progress changes.
    func scheduleSync(_ dataset: ProgressDataset, library: MushafLibrary? = nil, delay: TimeInterval = 2.0,
                      coalesceWithoutReset: Bool = false) {
        guard session != nil, !preparing else { return }
        let targetLibrary = library ?? observedLibrary
        guard let targetLibrary else { return }
        observedLibrary = targetLibrary
        pendingDatasets.insert(dataset)
        consecutiveNoChangePolls = 0
        if coalesceWithoutReset, scheduledSyncTasks[dataset] != nil { return }
        scheduledSyncTasks[dataset]?.cancel()
        scheduledSyncTasks[dataset] = Task { @MainActor [weak self, weak targetLibrary] in
            try? await Task.sleep(for: .seconds(max(0.2, delay)))
            guard !Task.isCancelled, let self, let targetLibrary else { return }
            self.scheduledSyncTasks[dataset] = nil
            await self.sync(library: targetLibrary, dataset: dataset)
        }
    }

    /// Flushes any locally mutated datasets immediately when leaving the screen or moving to background.
    func flushPendingSync(library: MushafLibrary? = nil) {
        guard session != nil, !preparing, !pendingDatasets.isEmpty else { return }
        let targetLibrary = library ?? observedLibrary
        guard let targetLibrary else { return }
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
        Task { @MainActor [weak self, weak targetLibrary] in
            defer {
                if backgroundID != .invalid {
                    UIApplication.shared.endBackgroundTask(backgroundID)
                    backgroundID = .invalid
                }
            }
            guard let self, let targetLibrary else { return }
            for item in dirty {
                await self.sync(library: targetLibrary, dataset: item)
            }
        }
    }

    /// Pulls/pushes when opening Statistics or Memorization if not synced very recently.
    func syncOnScreenAppear(library: MushafLibrary, dataset: ProgressDataset) async {
        guard session != nil, !preparing else { return }
        observedLibrary = library
        if pendingDatasets.contains(dataset) || Date().timeIntervalSince(lastScreenSyncAt[dataset] ?? .distantPast) >= 10 {
            lastScreenSyncAt[dataset] = Date()
            await sync(library: library, dataset: dataset)
        }
    }

    func sync(library: MushafLibrary, resolution: Resolution? = nil, dataset: ProgressDataset? = nil,
              importGuest: Bool = false) async {
        observedLibrary = library
        let isExplicit = resolution != nil || dataset != nil || importGuest
        // Checked again after each wait: several callers can be waiting for the same pass, and only one may go next.
        while let existing = activeSyncTask {
            guard isExplicit else { return }
            await existing.value
        }
        guard !busy, session != nil, let config = configuration, let directory else { return }
        let task = Task { @MainActor in
            busy = true
            error = nil
            defer {
                busy = false
                activeSyncTask = nil
            }
            let firebase = try? firebaseProgress(config)

            // 1-read fast path: check shared `meta` doc before inspecting individual datasets.
            if let firebase, dataset == nil, !importGuest, resolution == nil, conflicts.isEmpty, pendingDatasets.isEmpty {
                if let metaRevs = try? await firebase.readMeta(),
                   let khatmaStamp = databaseStamp(.khatma, library: library),
                   let memStamp = databaseStamp(.memorization, library: library),
                   stamps[.khatma] == khatmaStamp,
                   stamps[.memorization] == memStamp,
                   let kBase = readBaseline(in: directory, dataset: .khatma),
                   let mBase = readBaseline(in: directory, dataset: .memorization),
                   kBase.revision == (metaRevs[.khatma] ?? 0),
                   mBase.revision == (metaRevs[.memorization] ?? 0),
                   await readCachedSnapshot(in: directory, dataset: .khatma) != nil,
                   await readCachedSnapshot(in: directory, dataset: .memorization) != nil {
                    lastSync = Date()
                    consecutiveNoChangePolls = min(consecutiveNoChangePolls + 1, 10)
                    return
                }
            }

            var anyChanged = false
            for item in dataset.map({ [$0] }) ?? ProgressDataset.allCases {
                do {
                    var changed = false
                    for attempt in 0..<2 {
                        do {
                            changed = try await syncDataset(
                                item, library: library, config: config, directory: directory,
                                firebase: firebase, resolution: resolution, importGuest: importGuest
                            )
                            break
                        } catch CloudError.changed where attempt == 0 && !importGuest && resolution == nil {
                            // Another device committed right before us; immediately re-read its delta, merge, and retry.
                            cachedEnvelopes[item] = nil
                            continue
                        }
                    }
                    if changed { anyChanged = true }
                    // A newer change scheduled during this pass is not in it; keep it pending so leaving the app uploads it.
                    if scheduledSyncTasks[item] == nil { pendingDatasets.remove(item) }
                    lastSync = Date()
                } catch is CancellationError {
                    return
                } catch let failure as CloudError {
                    Self.logger.warning("\(item.rawValue, privacy: .public) sync failed: \(failure.errorDescription ?? "", privacy: .public)")
                    self.error = failure.errorDescription
                    if session == nil { break }
                } catch is URLError {
                    Self.logger.warning("\(item.rawValue, privacy: .public) sync network failure")
                    self.error = CloudError.connection.errorDescription
                } catch {
                    Self.logger.warning("\(item.rawValue, privacy: .public) sync failed: \(error.localizedDescription, privacy: .public)")
                    self.error = error.localizedDescription
                }
            }
            consecutiveNoChangePolls = anyChanged ? 0 : min(consecutiveNoChangePolls + 1, 10)
        }
        activeSyncTask = task
        await task.value
    }

    private func syncDataset(
        _ item: ProgressDataset,
        library: MushafLibrary,
        config: CloudConfiguration,
        directory: URL,
        firebase: FirebaseProgress?,
        resolution: Resolution?,
        importGuest: Bool
    ) async throws -> Bool {
        let perfState = PerfSignpost.begin("sync.dataset")
        defer { PerfSignpost.end("sync.dataset", perfState) }
        var token = try await accessToken(config)
        let endpoint = config.origin.appending(path: "v1/progress/\(item.rawValue)")
        let file = directory.appending(path: "\(item.rawValue)-baseline.json")
        let base = readBaseline(in: directory, dataset: item)
        var cachedBaseSnapshot = await readCachedSnapshot(in: directory, dataset: item)
        let currentStamp = databaseStamp(item, library: library)
        let openConflict = conflicts[item]
        let knownRevision = importGuest ? 0 : (openConflict ?? base?.revision ?? 0)

        let remote: Remote
        if let firebase {
            let result = try await firebase.read(item, known: knownRevision, knownSnapshot: cachedBaseSnapshot)
            if let envelope = result.envelope { cachedEnvelopes[item] = envelope }
            remote = Remote(revision: result.revision, snapshot: result.snapshot, unchanged: result.unchanged)
        } else {
            let lookup = importGuest ? endpoint : endpoint.appending(queryItems: [
                URLQueryItem(name: "known", value: String(knownRevision)),
            ])
            let (bytes, latestToken) = try await requestWithRefresh(config, initialToken: token, url: lookup)
            token = latestToken
            remote = try await offMain { try JSONDecoder().decode(Remote.self, from: bytes) }
        }

        // Fast no-op path: unchanged on cloud and untouched on disk since last sync.
        if remote.unchanged == true, !importGuest, resolution == nil, openConflict == nil,
           let currentStamp, stamps[item] == currentStamp, base != nil, cachedBaseSnapshot != nil {
            conflicts[item] = nil
            return false
        }

        // Keep the stamp tied to the database state this capture can contain; never refresh it after an await.
        var syncedStamp = databaseStamp(item, library: library)
        let (local, hash) = try await captureLocal(item, library: library)
        if cachedBaseSnapshot == nil, let base, base.fingerprint == hash {
            cachedBaseSnapshot = local
            await writeCachedSnapshot(local, in: directory, dataset: item)
        }

        let hasLocalChanges = base.map { $0.fingerprint != hash } ?? item.hasProgress(local)
        if remote.unchanged == true, !hasLocalChanges {
            if let syncedStamp { stamps[item] = syncedStamp }
            conflicts[item] = nil
            return false
        }

        var revision = remote.revision
        var finalSnapshot = local
        let choice = conflicts[item] == remote.revision ? resolution : nil

        if importGuest {
            guard remote.snapshot == nil, !hasLocalChanges else { throw CloudError.changed }
            let guest: ProgressSnapshot
            switch item {
            case .khatma:
                let database = QuranReadingDatabase.shared
                guest = try await Task.detached(priority: .utility) {
                    try database.readOnlyCloudSnapshot()
                }.value
            case .memorization:
                let database = MemorizationDatabase()
                guest = try await Task.detached(priority: .utility) {
                    try database.readOnlyCloudSnapshot()
                }.value
            }
            guard item.hasProgress(guest) else { return false }
            (finalSnapshot, syncedStamp) = try await apply(guest, to: item, library: library, expecting: local)
            revision = try await upload(
                finalSnapshot, previousSnapshot: item.emptySnapshot(), item: item,
                revision: revision, endpoint: endpoint, config: config, token: token, firebase: firebase
            )
        } else if let incoming = remote.snapshot, incoming == local {
            // Another pass or prior request already saved identical state.
        } else if let incoming = remote.snapshot, choice == .cloud || !hasLocalChanges {
            (finalSnapshot, syncedStamp) = try await apply(incoming, to: item, library: library, expecting: local)
        } else if remote.revision == 0 || choice == .device || base?.revision == remote.revision {
            if !hasLocalChanges && remote.revision == 0 { return false }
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
                local, previousSnapshot: previousForDelta, item: item,
                revision: revision, endpoint: endpoint, config: config, token: token, firebase: firebase
            )
        } else if let incoming = remote.snapshot, choice == nil {
            // Concurrent edits on both devices: run 3-way semantic merge instead of dropping edits into a manual conflict.
            let commonBase = cachedBaseSnapshot ?? item.emptySnapshot()
            let merged = try await offMain { try item.merge(base: commonBase, local: local, remote: incoming) }
            if merged == local {
                guard try await captureLocal(item, library: library).snapshot == local else { throw CloudError.changed }
                finalSnapshot = local
            } else {
                (finalSnapshot, syncedStamp) = try await apply(merged, to: item, library: library, expecting: local)
            }
            if merged != incoming {
                revision = try await upload(
                    finalSnapshot, previousSnapshot: incoming, item: item,
                    revision: revision, endpoint: endpoint, config: config, token: token, firebase: firebase
                )
            }
        } else {
            conflicts[item] = remote.revision
            return true
        }

        let appliedHash = try await Task.detached(priority: .utility) {
            try ProgressDataset.fingerprint(finalSnapshot)
        }.value
        let baseline = Baseline(revision: revision, fingerprint: appliedHash)
        try JSONEncoder().encode(baseline).write(to: file, options: .atomic)
        await writeCachedSnapshot(finalSnapshot, in: directory, dataset: item)
        stamps[item] = syncedStamp
        conflicts[item] = nil
        return true
    }

    private func readBaseline(in directory: URL, dataset: ProgressDataset) -> Baseline? {
        let file = directory.appending(path: "\(dataset.rawValue)-baseline.json")
        return (try? Data(contentsOf: file)).flatMap { try? JSONDecoder().decode(Baseline.self, from: $0) }
    }

    private func snapshotCacheFile(in directory: URL, dataset: ProgressDataset) -> URL {
        directory.appending(path: "\(dataset.rawValue)-snapshot.bin")
    }

    private func readCachedSnapshot(in directory: URL, dataset: ProgressDataset) async -> ProgressSnapshot? {
        let file = snapshotCacheFile(in: directory, dataset: dataset)
        return await Task.detached(priority: .utility) {
            guard let raw = try? Data(contentsOf: file),
                  let decompressed = try? WireCompression.decompress(raw),
                  let snapshot = try? JSONDecoder().decode(ProgressSnapshot.self, from: decompressed) else {
                return nil
            }
            return snapshot
        }.value
    }

    private func writeCachedSnapshot(_ snapshot: ProgressSnapshot, in directory: URL,
                                     dataset: ProgressDataset) async {
        let file = snapshotCacheFile(in: directory, dataset: dataset)
        await Task.detached(priority: .utility) {
            let encoder = JSONEncoder()
            encoder.outputFormatting = [.sortedKeys]
            guard let encoded = try? encoder.encode(snapshot) else { return }
            let compressed = WireCompression.compress(encoded)
            try? compressed.write(to: file, options: .atomic)
        }.value
    }

    private func databaseStamp(_ dataset: ProgressDataset, library: MushafLibrary) -> UInt64? {
        let baseURL: URL?
        switch dataset {
        case .khatma:
            baseURL = library.readingDatabase.fileURL
        case .memorization:
            baseURL = library.memorizationStore?.database.fileURL
        }
        guard let baseURL else { return nil }
        return Self.fileStamp(baseURL)
    }

    nonisolated private static func fileStamp(_ baseURL: URL) -> UInt64? {
        let paths = [baseURL.path, baseURL.path + "-wal"]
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

    /// Writes a snapshot that came from the cloud (or a merge) off the main thread, then refreshes the screens.
    /// Throws `.changed` without writing if the device's data moved on since `expected` was read.
    private func apply(_ value: ProgressSnapshot, to dataset: ProgressDataset, library: MushafLibrary,
                       expecting expected: ProgressSnapshot) async throws -> (ProgressSnapshot, UInt64?) {
        switch dataset {
        case .khatma:
            let database = library.readingDatabase
            let url = database.fileURL
            let result = try await offMain {
                try database.applyCloudSnapshot(value, expecting: expected) { Self.fileStamp(url) }
            }
            library.readingTracker.reloadFromDatabase()
            NotificationCenter.default.post(name: .readingDatabaseDidUpdate, object: nil)
            return result
        case .memorization:
            guard let store = library.memorizationStore else { throw CloudError.invalidData }
            let database = store.database
            let url = database.fileURL
            let result = try await offMain {
                try database.applyCloudSnapshot(value, expecting: expected) { Self.fileStamp(url) }
            }
            store.reloadFromDatabase()
            return result
        }
    }

    private func captureLocal(_ item: ProgressDataset,
                              library: MushafLibrary) async throws -> (snapshot: ProgressSnapshot, fingerprint: String) {
        switch item {
        case .khatma:
            let database = library.readingDatabase
            return try await Task.detached(priority: .utility) {
                let snapshot = try database.readOnlyCloudSnapshot()
                return (snapshot, try ProgressDataset.fingerprint(snapshot))
            }.value
        case .memorization:
            guard let database = library.memorizationStore?.database else { throw CloudError.invalidData }
            return try await Task.detached(priority: .utility) {
                let snapshot = try database.readOnlyCloudSnapshot()
                return (snapshot, try ProgressDataset.fingerprint(snapshot))
            }.value
        }
    }

    private func firebaseProgress(_ config: CloudConfiguration) throws -> FirebaseProgress? {
        guard config.firebaseAPIKey != nil, let uid = session?.accountID else { return nil }
        return try FirebaseProgress(uid: uid) { url, method, body in
            guard self.session?.accountID == uid else { throw CloudError.sessionExpired }
            let token = try await self.accessToken(config)
            let reply = try await self.performHTTP(url, accessToken: token, method: method, body: body)
            if reply.0 != 401 { return reply }
            let refreshed = try await self.accessToken(config, forceRefresh: true)
            guard self.session?.accountID == uid else { throw CloudError.sessionExpired }
            return try await self.performHTTP(url, accessToken: refreshed, method: method, body: body)
        }
    }

    private func upload(_ snapshot: ProgressSnapshot, previousSnapshot: ProgressSnapshot? = nil, item: ProgressDataset,
                        revision: Int, endpoint: URL, config: CloudConfiguration, token: String,
                        firebase: FirebaseProgress?) async throws -> Int {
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
        let update = try await offMain { try JSONEncoder().encode(Remote(revision: revision, snapshot: snapshot)) }
        let (data, _) = try await requestWithRefresh(config, initialToken: token, url: endpoint, method: "PUT", body: update)
        return try JSONDecoder().decode(Remote.self, from: data).revision
    }

    func requestWithRefresh(_ config: CloudConfiguration, initialToken: String, url: URL, method: String = "GET",
                            body: Data? = nil, contentType: String = "application/json") async throws -> (Data, String) {
        do {
            return (try await request(url, accessToken: initialToken, method: method, body: body, contentType: contentType), initialToken)
        } catch CloudError.signIn {
            Self.logger.warning("\(method, privacy: .public) \(url.path, privacy: .public) returned 401; forcing token refresh")
            let refreshed = try await accessToken(config, forceRefresh: true)
            return (try await request(url, accessToken: refreshed, method: method, body: body, contentType: contentType), refreshed)
        }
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

    func seedSessionForTesting(accountID: String, accessToken: String, refreshToken: String?, expiry: Date,
                               email: String? = nil, name: String? = nil) {
        guard let issuer = configuration?.issuer else { return }
        session = Session(accountID: accountID, accessToken: accessToken, refreshToken: refreshToken,
                          expiry: expiry, issuer: issuer, email: email, name: name)
    }

    func accessToken(_ config: CloudConfiguration, forceRefresh: Bool = false) async throws -> String {
        if let inFlight = refreshTask {
            return try await inFlight.value
        }
        guard let session else { throw CloudError.signIn }
        if !forceRefresh, session.expiry.timeIntervalSinceNow > 60 { return session.accessToken }
        guard let refresh = session.refreshToken, !refresh.isEmpty else {
            if !forceRefresh, session.expiry.timeIntervalSinceNow > 0 { return session.accessToken }
            clearExpiredSession()
            throw CloudError.sessionExpired
        }
        let accountID = session.accountID
        let task = Task<String, Error> { @MainActor in
            let tokens: Tokens
            if let auth = firebaseAuth(config) {
                do {
                    let replacement = try await auth.refresh(refresh)
                    guard replacement.uid == accountID else { throw FirebaseEmailAuth.Failure.expired }
                    tokens = Tokens(access_token: replacement.token, refresh_token: replacement.refresh, expires_in: replacement.expires)
                } catch FirebaseEmailAuth.Failure.expired {
                    clearExpiredSession()
                    throw CloudError.sessionExpired
                } catch {
                    throw CloudError.connection
                }
            } else {
                tokens = try await refreshTokens(config, refreshToken: refresh)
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

    private func refreshTokens(_ config: CloudConfiguration, refreshToken: String) async throws -> Tokens {
        let form = tokenFormBody(config, parameters: ["grant_type": "refresh_token", "refresh_token": refreshToken])
        let (status, data) = try await performHTTP(
            config.issuer.appending(path: "oauth2/token"),
            method: "POST",
            body: form,
            contentType: "application/x-www-form-urlencoded",
            timeout: 45
        )
        if (200..<300).contains(status) {
            do {
                return try JSONDecoder().decode(Tokens.self, from: data)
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
            clearExpiredSession()
            throw CloudError.sessionExpired
        }
        throw CloudError.connection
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

    private func tokenFormBody(_ config: CloudConfiguration, parameters: [String: String]) -> Data? {
        var form = URLComponents()
        form.queryItems = (parameters.merging(["client_id": config.clientID, "resource": config.origin.absoluteString]) { existing, _ in existing })
            .map { URLQueryItem(name: $0.key, value: $0.value) }
        return form.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B").data(using: .utf8)
    }

    private func token(_ config: CloudConfiguration, parameters: [String: String]) async throws -> Tokens {
        let data = try await request(
            config.issuer.appending(path: "oauth2/token"),
            method: "POST",
            body: tokenFormBody(config, parameters: parameters),
            contentType: "application/x-www-form-urlencoded",
            timeout: 45
        )
        return try JSONDecoder().decode(Tokens.self, from: data)
    }

    private func performHTTP(_ url: URL, accessToken: String? = nil, method: String = "GET", body: Data? = nil,
                             contentType: String = "application/json", timeout: TimeInterval = 120) async throws -> (Int, Data) {
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: timeout)
        request.httpMethod = method
        request.httpBody = body
        if body != nil { request.setValue(contentType, forHTTPHeaderField: "Content-Type") }
        if let accessToken { request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization") }
        do {
            let (data, response) = try await apiSession.data(for: request)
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

    private func request(_ url: URL, accessToken: String? = nil, method: String = "GET", body: Data? = nil,
                         contentType: String = "application/json", timeout: TimeInterval = 120) async throws -> Data {
        let (status, data) = try await performHTTP(url, accessToken: accessToken, method: method, body: body,
                                                   contentType: contentType, timeout: timeout)
        switch status {
        case 200: return data
        case 401: throw CloudError.signIn
        case 409: throw CloudError.changed
        case 400:
            Self.logger.warning("\(method, privacy: .public) \(url.path, privacy: .public) returned 400")
            throw CloudError.invalidData
        default:
            Self.logger.warning("\(method, privacy: .public) \(url.path, privacy: .public) returned \(status)")
            throw CloudError.connection
        }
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

    private func saveSession(_ tokens: Tokens, config: CloudConfiguration, accountID: String,
                             fallbackRefresh: String? = nil, email: String? = nil, name: String? = nil) throws {
        // A token refresh keeps the account details the person signed in with.
        let known = session?.accountID == accountID ? session : nil
        let saved = Session(accountID: accountID, accessToken: tokens.access_token,
                            refreshToken: tokens.refresh_token ?? fallbackRefresh,
                            expiry: Date().addingTimeInterval(TimeInterval(tokens.expires_in)), issuer: config.issuer,
                            email: email ?? known?.email, name: name ?? known?.name)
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

    private static func base64URL(_ data: Data) -> String {
        data.base64EncodedString().replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    private static func random() throws -> String {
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
