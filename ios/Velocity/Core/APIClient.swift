import Foundation

/// Talks to the backend. It adds the access token to each request, and gets a new one
/// when it has expired, so the rest of the app never has to think about tokens.
final class APIClient {
    /// Sends one request. Tests replace this, so they don't need a real backend.
    typealias Transport = (URLRequest) async throws -> (Data, URLResponse)

    /// Called when the backend no longer accepts this phone's login.
    var onLoggedOut: () -> Void = {}

    /// Only a test version of the app changes it, see `ServerAddress`.
    var baseURL: URL
    private let tokens: TokenStore
    private let transport: Transport
    /// Only kept in memory, because it lasts just 15 minutes.
    private var accessToken: String?
    private var refreshing: Task<String, Error>?

    init(baseURL: URL, tokens: TokenStore, transport: @escaping Transport) {
        self.baseURL = baseURL
        self.tokens = tokens
        self.transport = transport
    }

    var hasLogin: Bool { tokens.load() != nil }

    // MARK: - Login

    func logIn(googleIdToken: String) async throws {
        struct Body: Encodable {
            let idToken: String
            let platform = "ios"
        }
        try await logIn("/auth/google", Body(idToken: googleIdToken))
    }

    func logIn(_ login: AppleLogin) async throws {
        try await logIn("/auth/apple", login)
    }

    private func logIn(_ path: String, _ body: some Encodable) async throws {
        let data = try await send("POST", path, body: body)
        remember(try decode(Tokens.self, from: data))
    }

    /// The phone forgets the login even if the backend can't be reached.
    func logOut() async {
        _ = try? await request("POST", "/auth/logout")
        forget()
    }

    func forget() {
        accessToken = nil
        tokens.delete()
    }

    // MARK: - Requests for a logged-in rider

    func get<Reply: Decodable>(_ path: String) async throws -> Reply {
        try decode(Reply.self, from: await request("GET", path))
    }

    func send<Reply: Decodable>(
        _ method: String, _ path: String, _ body: some Encodable
    ) async throws -> Reply {
        try decode(Reply.self, from: await request(method, path, body: body))
    }

    func send<Reply: Decodable>(_ method: String, _ path: String) async throws -> Reply {
        try decode(Reply.self, from: await request(method, path))
    }

    /// For replies that aren't JSON, such as photos.
    func data(_ path: String) async throws -> Data {
        try await request("GET", path)
    }

    /// For requests that have no reply.
    func run(_ method: String, _ path: String, body: (any Encodable)? = nil) async throws {
        _ = try await request(method, path, body: body)
    }

    func delete(_ path: String) async throws {
        try await run("DELETE", path)
    }

    private func request(
        _ method: String, _ path: String, body: (any Encodable)? = nil
    ) async throws -> Data {
        let token = if let accessToken { accessToken } else { try await refresh() }
        do {
            return try await send(method, path, body: body, token: token)
        } catch let error as APIError where error == .notLoggedIn {
            // The token has expired. Another request may already have replaced it.
            if accessToken == token { accessToken = nil }
            let newToken = if let accessToken { accessToken } else { try await refresh() }
            return try await send(method, path, body: body, token: newToken)
        }
    }

    /// If several requests need a new token at once, they all wait for the same one.
    private func refresh() async throws -> String {
        if let refreshing { return try await refreshing.value }
        let task = Task {
            defer { refreshing = nil }
            return try await fetchNewTokens()
        }
        refreshing = task
        return try await task.value
    }

    private func fetchNewTokens() async throws -> String {
        guard let refreshToken = tokens.load() else { throw APIError.notLoggedIn }
        do {
            let data = try await send(
                "POST", "/auth/refresh", body: ["refresh_token": refreshToken])
            let new = try decode(Tokens.self, from: data)
            remember(new)
            return new.accessToken
        } catch let error as APIError where error == .notLoggedIn {
            forget()
            onLoggedOut()
            throw APIError.notLoggedIn
        }
    }

    private func remember(_ new: Tokens) {
        tokens.save(new.refreshToken)
        accessToken = new.accessToken
    }

    /// For opening the live connection. Make a normal request first, so the token is fresh.
    func liveRequest(_ path: String) throws -> URLRequest {
        guard let accessToken else { throw APIError.unexpected }
        var url = URLComponents(url: baseURL.appending(path: path), resolvingAgainstBaseURL: false)
        url?.scheme = baseURL.scheme == "https" ? "wss" : "ws"
        guard let url = url?.url else { throw APIError.unexpected }
        var request = URLRequest(url: url)
        request.setValue("Bearer \(accessToken)", forHTTPHeaderField: "Authorization")
        return request
    }

    // MARK: - Sending

    private func send(
        _ method: String, _ path: String, body: (any Encodable)? = nil, token: String? = nil
    ) async throws -> Data {
        // `appending(path:)` would treat the "?" as a part of the name.
        let parts = path.split(separator: "?", maxSplits: 1)
        var url = baseURL.appending(path: String(parts[0]))
        if parts.count == 2 {
            url.append(queryItems: URLComponents(string: "?\(parts[1])")?.queryItems ?? [])
        }
        var request = URLRequest(url: url, timeoutInterval: body is JPEG ? 60 : 20)
        request.httpMethod = method
        if let token {
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
        }
        if let photo = body as? JPEG {
            request.setValue("image/jpeg", forHTTPHeaderField: "Content-Type")
            request.httpBody = photo.data
        } else if let body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try Self.encoder.encode(body)
        }

        let data: Data
        let response: URLResponse
        do {
            (data, response) = try await transport(request)
        } catch let error as URLError where error.code == .cancelled {
            throw CancellationError()
        } catch is URLError {
            throw APIError.offline
        }
        guard let status = (response as? HTTPURLResponse)?.statusCode else {
            throw APIError.unexpected
        }
        if (200..<300).contains(status) { return data }

        struct Refusal: Decodable { let error: String }
        guard let refusal = try? Self.decoder.decode(Refusal.self, from: data) else {
            throw status >= 500 ? APIError.unavailable : APIError.unexpected
        }
        throw APIError.refused(refusal.error)
    }

    private func decode<Reply: Decodable>(_ type: Reply.Type, from data: Data) throws -> Reply {
        do {
            return try Self.decoder.decode(type, from: data)
        } catch {
            throw APIError.unexpected
        }
    }

    /// The backend writes `photo_url` where Swift writes `photoUrl`.
    static let encoder: JSONEncoder = {
        let encoder = JSONEncoder()
        encoder.keyEncodingStrategy = .convertToSnakeCase
        encoder.dateEncodingStrategy = .iso8601
        return encoder
    }()

    static let decoder: JSONDecoder = {
        let decoder = JSONDecoder()
        decoder.keyDecodingStrategy = .convertFromSnakeCase
        decoder.dateDecodingStrategy = .custom { decoder in
            let container = try decoder.singleValueContainer()
            // The backend sends parts of a second, which Swift's own format refuses.
            let text = try container.decode(String.self)
                .replacing(/\.\d+/, with: "")
            guard let date = try? Date(text, strategy: .iso8601) else {
                throw DecodingError.dataCorruptedError(
                    in: container, debugDescription: "Not a date: \(text)")
            }
            return date
        }
        return decoder
    }()
}
