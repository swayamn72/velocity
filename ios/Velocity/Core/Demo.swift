#if DEBUG
import SwiftUI

/// Made-up data for screenshots and UI tests. It is not part of the released app.
/// Start the app with `-demo` and `new`, `setup` or `rider`. Add `-dark` for dark mode.
enum Demo {
    /// Empty means that the app follows the phone's setting, as it normally does.
    static var colorScheme: ColorScheme? {
        ProcessInfo.processInfo.arguments.contains("-dark") ? .dark : nil
    }

    static var isOn: Bool { ProcessInfo.processInfo.arguments.contains("-demo") }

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
        case "/me":
            isSetUp ? rider : newRider
        case "/me/rides":
            "[\(joinedRide), \(hostedRide)]"
        case "/rides/search":
            "{\"rides\": [\(joinedRide)], \"next\": null}"
        case let path where path.hasSuffix("/requests"):
            requests
        case let path where path.hasSuffix("F4"):
            joinedRide
        default:
            hostedRide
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

    private static let hostedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F3", "title": "Sunday coffee run",
         "status": "scheduled", "visibility": "invite_only",
         "start_area": "Bandra", "end_area": "Lonavala",
         "starts_at": "2027-01-10T00:30:00.123456Z", "max_riders": 10, "rider_count": 3,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "host_name": "Asha",
         "my_status": "approved",
         "details": {
           "start": {"lat": 19.0596, "lng": 72.8295, "name": "12 Hill Road", "area": "Bandra"},
           "end": {"lat": 18.7546, "lng": 73.4062, "name": "Tiger Point Cafe", "area": "Lonavala"},
           "invite_code": "K7M2QX9RTP", "request_count": 2,
           "members": [
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "role": "host",
              "bike_make": "Royal Enfield", "bike_model": "Himalayan"},
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "role": "sweep",
              "bike_make": "KTM", "bike_model": "390 Adventure"},
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "name": "Meera", "role": "rider",
              "bike_make": null, "bike_model": null}]}}
        """

    private static let joinedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F4", "title": "Coast road to Alibaug",
         "status": "scheduled", "visibility": "public",
         "start_area": "Panvel", "end_area": "Alibaug",
         "starts_at": "2027-01-16T01:00:00Z", "max_riders": 15, "rider_count": 9,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "host_name": "Kabir",
         "my_status": "requested", "distance_km": 34, "details": null}
        """

    private static let requests = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3", "name": "Rohan", "role": "rider",
          "bike_make": "Triumph", "bike_model": "Speed 400"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "name": "Zoya", "role": "rider",
          "bike_make": null, "bike_model": null}]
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
