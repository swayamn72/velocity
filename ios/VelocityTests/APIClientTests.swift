import Foundation
import Testing

@testable import Velocity

/// A pretend backend. It remembers what it was asked.
private final class FakeBackend {
    var requests: [URLRequest] = []
    /// Access tokens it accepts.
    var validTokens: Set<String> = []
    var refreshWorks = true
    var isOffline = false
    private var refreshes = 0

    func client(_ store: TokenStore) -> APIClient {
        APIClient(baseURL: URL(string: "https://test.invalid")!, tokens: store) {
            try await self.reply($0)
        }
    }

    func count(_ path: String) -> Int {
        requests.filter { $0.url?.path == path }.count
    }

    private func reply(_ request: URLRequest) async throws -> (Data, URLResponse) {
        requests.append(request)
        await Task.yield()
        if isOffline { throw URLError(.notConnectedToInternet) }
        switch request.url!.path {
        case "/auth/google", "/auth/apple", "/auth/refresh":
            guard refreshWorks else { return answer(401, #"{"error": "not_logged_in"}"#) }
            refreshes += 1
            validTokens = ["access-\(refreshes)"]
            return answer(200, """
                {"access_token": "access-\(refreshes)", "refresh_token": "refresh-\(refreshes)"}
                """)
        case "/broken":
            return answer(502, "<html>")
        case "/full":
            return answer(409, #"{"error": "too_many_bikes"}"#)
        default:
            let token = request.value(forHTTPHeaderField: "Authorization")?
                .replacingOccurrences(of: "Bearer ", with: "")
            guard validTokens.contains(token ?? "") else {
                return answer(401, #"{"error": "not_logged_in"}"#)
            }
            return answer(200, #"["ok"]"#)
        }
    }

    private func answer(_ status: Int, _ body: String) -> (Data, URLResponse) {
        let url = URL(string: "https://test.invalid")!
        return (
            Data(body.utf8),
            HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)!
        )
    }
}

struct APIClientTests {
    private let backend = FakeBackend()
    private let store = MemoryTokenStore("refresh-0")

    @Test func loggingInSavesTheRefreshToken() async throws {
        store.delete()
        let api = backend.client(store)
        try await api.logIn(googleIdToken: "from-google")
        #expect(store.load() == "refresh-1")
        let body = try #require(backend.requests.first?.httpBody)
        let sent = try JSONDecoder().decode([String: String].self, from: body)
        #expect(sent == ["id_token": "from-google", "platform": "ios"])
        let _: [String] = try await api.get("/me")
        #expect(backend.count("/auth/refresh") == 0)
    }

    @Test func anAppleLoginSendsTheNonceThatAppleHashed() async throws {
        store.delete()
        let api = backend.client(store)
        try await api.logIn(AppleLogin(idToken: "from-apple", nonce: "once", name: nil))
        #expect(store.load() == "refresh-1")
        let body = try #require(backend.requests.first?.httpBody)
        let sent = try JSONDecoder().decode([String: String].self, from: body)
        #expect(sent == ["id_token": "from-apple", "nonce": "once", "platform": "ios"])
        // Known answer for SHA-256.
        #expect(
            AppleLogin.hash("abc")
                == "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad")
        #expect(AppleLogin.newNonce().count == 64)
        #expect(AppleLogin.newNonce() != AppleLogin.newNonce())
    }

    @Test func anExpiredTokenIsReplacedWithoutTheRiderNoticing() async throws {
        let api = backend.client(store)
        let _: [String] = try await api.get("/me")
        backend.validTokens = []
        let reply: [String] = try await api.get("/me")
        #expect(reply == ["ok"])
        #expect(store.load() == "refresh-2")
    }

    @Test func requestsAtTheSameTimeShareOneRefresh() async throws {
        let api = backend.client(store)
        async let first: [String] = api.get("/me")
        async let second: [String] = api.get("/me/rides")
        async let third: [String] = api.get("/me")
        _ = try await (first, second, third)
        #expect(backend.count("/auth/refresh") == 1)
    }

    @Test func aRefusedLoginLogsOut() async {
        backend.refreshWorks = false
        let api = backend.client(store)
        var loggedOut = 0
        api.onLoggedOut = { loggedOut += 1 }
        await #expect(throws: APIError.notLoggedIn) {
            let _: [String] = try await api.get("/me")
        }
        #expect(loggedOut == 1)
        #expect(store.load() == nil)
    }

    @Test func noSignalDoesNotLogOut() async {
        backend.isOffline = true
        let api = backend.client(store)
        await #expect(throws: APIError.offline) {
            let _: [String] = try await api.get("/me")
        }
        #expect(store.load() == "refresh-0")
    }

    @Test func otherErrorsReachTheScreen() async {
        let api = backend.client(store)
        await #expect(throws: APIError.refused("too_many_bikes")) {
            let _: [String] = try await api.get("/full")
        }
        await #expect(throws: APIError.unavailable) {
            let _: [String] = try await api.get("/broken")
        }
    }
}
