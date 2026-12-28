#if DEBUG
import SwiftUI

/// Made-up data for screenshots and UI tests. It is not part of the released app.
/// Start the app with `-demo` and `new`, `setup` or `rider`. Add `-dark` for dark mode.
enum Demo {
    /// Empty means that the app follows the phone's setting, as it normally does.
    static var colorScheme: ColorScheme? {
        ProcessInfo.processInfo.arguments.contains("-dark") ? .dark : nil
    }

    static func session() -> Session? {
        let arguments = ProcessInfo.processInfo.arguments
        guard let index = arguments.firstIndex(of: "-demo"), index + 1 < arguments.count else {
            return nil
        }
        let mode = arguments[index + 1]
        return Session(
            api: APIClient(
                baseURL: URL(string: "https://demo.invalid")!,
                tokens: MemoryTokenStore(mode == "new" ? nil : "demo"),
                transport: { reply(to: $0, isSetUp: mode == "rider") }))
    }

    private static func reply(to request: URLRequest, isSetUp: Bool) -> (Data, URLResponse) {
        let json = switch request.url!.path {
        case "/auth/refresh", "/auth/google":
            #"{"access_token": "demo", "refresh_token": "demo"}"#
        case "/me/rides":
            rides
        default:
            isSetUp ? rider : newRider
        }
        let response = HTTPURLResponse(
            url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
        return (Data(json.utf8), response)
    }

    private static let newRider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "email": "asha@example.com",
         "photo_url": null, "age_confirmed": false, "bikes": [], "emergency_contacts": []}
        """

    private static let rider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "email": "asha@example.com",
         "photo_url": null, "age_confirmed": true,
         "bikes": [
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F1",
            "make": "Royal Enfield", "model": "Himalayan", "engine_cc": 452},
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F2",
            "make": "Ather", "model": "450X", "engine_cc": null}],
         "emergency_contacts": [{"slot": 1, "name": "Mother", "phone": "+919876543210"}]}
        """

    private static let rides = """
        [{"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F3", "title": "Sunday coffee run",
          "status": "scheduled", "start_area": "Bandra", "end_area": "Lonavala",
          "starts_at": "2027-01-10T00:30:00.123456Z", "max_riders": 10, "rider_count": 6,
          "host_name": "Asha", "my_status": "approved"},
         {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F4", "title": "Coast road to Alibaug",
          "status": "scheduled", "start_area": "Panvel", "end_area": "Alibaug",
          "starts_at": "2027-01-16T01:00:00Z", "max_riders": 15, "rider_count": 9,
          "host_name": "Kabir", "my_status": "requested"}]
        """
}

final class MemoryTokenStore: TokenStore {
    private var token: String?

    init(_ token: String?) {
        self.token = token
    }

    func load() -> String? { token }
    func save(_ token: String) { self.token = token }
    func delete() { token = nil }
}
#endif
