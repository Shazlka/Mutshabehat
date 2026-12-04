import Foundation

public struct FirebaseEmailAuth: Sendable {
    public typealias Send = @Sendable (URL, Data, String) async throws -> (Int, Data)

    public struct Credential: Decodable, Equatable, Sendable {
        public let uid: String
        public let token: String
        public let refresh: String
        public let expires: Int

        public init(uid: String, token: String, refresh: String, expires: Int) {
            self.uid = uid
            self.token = token
            self.refresh = refresh
            self.expires = expires
        }
    }

    public enum Failure: Error, Equatable, Sendable {
        case invalidCredentials, invalidEmail, weakPassword, emailExists, rateLimited, userDisabled, expired, unavailable
    }

    public let key: String
    public let send: Send

    public init(key: String, send: @escaping Send) {
        self.key = key
        self.send = send
    }

    public func signIn(email: String, password: String, create: Bool) async throws -> Credential {
        let endpoint = create ? "accounts:signUp" : "accounts:signInWithPassword"
        let body = try JSONSerialization.data(withJSONObject: ["email": email, "password": password, "returnSecureToken": true])
        let data = try await request("https://identitytoolkit.googleapis.com/v1/\(endpoint)", body: body)
        struct Reply: Decodable {
            let localId: String
            let idToken: String
            let refreshToken: String
            let expiresIn: String
        }
        let reply = try JSONDecoder().decode(Reply.self, from: data)
        return try credential(reply.localId, reply.idToken, reply.refreshToken, reply.expiresIn)
    }

    public func refresh(_ token: String) async throws -> Credential {
        var form = URLComponents()
        form.queryItems = [.init(name: "grant_type", value: "refresh_token"), .init(name: "refresh_token", value: token)]
        guard let encoded = form.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B") else { throw Failure.unavailable }
        let data = try await request("https://securetoken.googleapis.com/v1/token", body: Data(encoded.utf8),
                                     contentType: "application/x-www-form-urlencoded", refreshing: true)
        struct Reply: Decodable {
            let user_id: String
            let id_token: String
            let refresh_token: String
            let expires_in: String
            let project_id: String
        }
        let reply = try JSONDecoder().decode(Reply.self, from: data)
        guard ["194343406194", "qiraat-mobile-sync"].contains(reply.project_id) else { throw Failure.expired }
        return try credential(reply.user_id, reply.id_token, reply.refresh_token, reply.expires_in)
    }

    public func sendVerification(idToken: String) async throws {
        let body = try JSONSerialization.data(withJSONObject: ["requestType": "VERIFY_EMAIL", "idToken": idToken])
        _ = try await request("https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode", body: body)
    }

    public func sendReset(email: String) async throws {
        let bytes = try JSONSerialization.data(withJSONObject: ["requestType": "PASSWORD_RESET", "email": email])
        do {
            _ = try await request("https://identitytoolkit.googleapis.com/v1/accounts:sendOobCode", body: bytes)
        } catch Failure.invalidCredentials {
            // The recovery UI gives the same reply for an unknown account.
        }
    }

    private func credential(_ uid: String, _ token: String, _ refresh: String, _ expires: String) throws -> Credential {
        guard !uid.isEmpty, !token.isEmpty, !refresh.isEmpty, let seconds = Int(expires), (1...86400).contains(seconds) else {
            throw Failure.unavailable
        }
        return Credential(uid: uid, token: token, refresh: refresh, expires: seconds)
    }

    private func request(_ endpoint: String, body: Data, contentType: String = "application/json",
                         refreshing: Bool = false) async throws -> Data {
        guard let url = URL(string: endpoint)?.appending(queryItems: [.init(name: "key", value: key)]) else {
            throw Failure.unavailable
        }
        let (status, data) = try await send(url, body, contentType)
        if status == 200 { return data }
        throw Self.failure(status: status, data: data, refreshing: refreshing)
    }

    private static func failure(status: Int, data: Data, refreshing: Bool) -> Failure {
        let error = ((try? JSONSerialization.jsonObject(with: data)) as? [String: Any])?["error"] as? [String: Any]
        let raw = (error?["message"] as? String ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        let code = raw.split(separator: ":", maxSplits: 1).first.map { $0.trimmingCharacters(in: .whitespaces) } ?? ""
        if refreshing {
            if ["TOKEN_EXPIRED", "USER_DISABLED", "USER_NOT_FOUND", "INVALID_REFRESH_TOKEN"].contains(code) {
                return .expired
            }
            return .unavailable
        }
        switch code {
        case "EMAIL_EXISTS":
            return .emailExists
        case "INVALID_EMAIL", "MISSING_EMAIL":
            return .invalidEmail
        case "WEAK_PASSWORD":
            return .weakPassword
        case "TOO_MANY_ATTEMPTS_TRY_LATER":
            return .rateLimited
        case "USER_DISABLED":
            return .userDisabled
        case "OPERATION_NOT_ALLOWED", "API_KEY_INVALID", "INVALID_API_KEY":
            return .unavailable
        default:
            return (status == 400 || status == 401) ? .invalidCredentials : .unavailable
        }
    }
}
