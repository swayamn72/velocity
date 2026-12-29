import Foundation
import Testing

@testable import Velocity

struct SessionTests {
    private func session(token: String?, reply: @escaping APIClient.Transport) -> Session {
        Session(
            api: APIClient(
                baseURL: URL(string: "https://test.invalid")!,
                tokens: MemoryTokenStore(token), transport: reply))
    }

    @Test func aNewPhoneIsLoggedOut() async {
        let session = session(token: nil) { _ in throw URLError(.badURL) }
        await session.start()
        #expect(session.state == .loggedOut)
    }

    @Test func noSignalAtTheStartIsNotALogout() async {
        let session = session(token: "saved") { _ in throw URLError(.timedOut) }
        await session.start()
        #expect(session.state == .offline)
    }

    @Test func datesWithPartsOfASecondCanBeRead() async throws {
        let session = session(token: "saved") { request in
            let ride = """
                [{"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F3", "title": "Ride", "status": "live",
                  "visibility": "public", "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F4",
                  "start_area": null, "end_area": null, "starts_at": "2027-01-10T00:30:00.123456Z",
                  "max_riders": 5, "rider_count": 1, "host_name": null, "my_status": "approved",
                  "something_new": 1}]
                """
            let isLogin = request.url!.path == "/auth/refresh"
            let body = isLogin ? #"{"access_token": "a", "refresh_token": "b"}"# : ride
            let response = HTTPURLResponse(
                url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
            return (Data(body.utf8), response)
        }
        let rides: [RideSummary] = try await session.api.get("/me/rides")
        #expect(rides.first?.startsAt == Date(timeIntervalSince1970: 1_799_541_000))
    }

    @Test func onlySafeServerAddressesAreAccepted() {
        let good = "https://a-b.trycloudflare.com"
        #expect(ServerAddress.parse(" a-b.trycloudflare.com\n")?.absoluteString == good)
        #expect(ServerAddress.parse(good + "/health")?.absoluteString == good)
        for bad in ["", "hello", "http://a.example.com", "ftp://a.example.com"] {
            #expect(ServerAddress.parse(bad) == nil, "\(bad)")
        }
    }

    @Test func theKeychainKeepsTheToken() {
        let store = KeychainTokenStore()
        defer { store.delete() }
        store.save("first")
        store.save("second")
        #expect(store.load() == "second")
        store.delete()
        #expect(store.load() == nil)
    }
}
