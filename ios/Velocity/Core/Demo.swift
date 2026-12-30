#if DEBUG
import SwiftUI

/// Made-up data for screenshots and UI tests. It is not part of the released app.
/// Start the app with `-demo` and `new`, `setup`, `rider`, `moderator`, `live` or `help`. Add `-dark` for dark mode.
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
                transport: { reply(to: $0, mode: mode) }),
            openSocket: { _ in DemoSocket(needsHelp: mode == "help") })
    }

    private static func reply(to request: URLRequest, mode: String) -> (Data, URLResponse) {
        if request.url!.path.hasPrefix("/photos/") {
            let photo = UIImage(named: "ride-rain")?.jpegData(compressionQuality: 0.8) ?? Data()
            return (photo, HTTPURLResponse(
                url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!)
        }
        let json = switch request.url!.path {
        case "/auth/refresh", "/auth/google", "/auth/apple":
            #"{"access_token": "demo", "refresh_token": "demo"}"#
        case "/me":
            switch mode {
            case "setup": newRider
            case "moderator":
                rider.replacing("\"age_confirmed\"", with: "\"is_moderator\": true, \"age_confirmed\"")
            default: rider
            }
        case "/me/badges":
            badges
        case "/maps/search":
            foundPlaces
        case "/maps/name":
            #"{"name": "12 Hill Road", "address": "12 Hill Road, Bandra", "area": "Bandra"}"#
        case "/maps/nearby":
            String(decoding: request.httpBody ?? Data(), as: UTF8.self).contains("hospital")
                ? nearbyPlaces.replacingOccurrences(of: "Hill Road Fuel", with: "City Hospital")
                : nearbyPlaces
        // The finished ride took another road, which we don't have.
        case let path where path.hasSuffix("F5/route"):
            "{}"
        case let path where path.hasSuffix("/route"):
            route
        case "/me/level":
            """
            {"level": 7, "xp": 2456, "from_xp": 2100, "next_xp": 2800,
             "last_ride": {"title": "Lavasa loop", "end_area": "Lavasa", "distance": 128,
                           "hosting": 0, "new_place": 25}}
            """
        case "/posts":
            request.httpMethod == "POST" ? newPost : "[\(ridePost), \(textPost)]"
        case let path where path.hasPrefix("/posts/") && path.hasSuffix("/comments"):
            comments
        case let path where path.hasPrefix("/posts/"):
            ridePost
        case "/me/invites":
            "[\(invitedRide)]"
        case "/me/notifications":
            request.httpMethod == "PUT"
                ? String(decoding: request.httpBody ?? Data(), as: UTF8.self)
                : #"{"signals": true, "requests": true, "followers": true, "posts": false}"#
        case "/me/following", "/me/followers", "/riders/search":
            riders
        case let path where path.hasPrefix("/rides/") && path.hasSuffix("/invites"):
            rideInvites
        case let path where path.hasSuffix("F7/join"):
            invitedRide.replacing("\"my_status\": null, \"invited\": true", with: "\"my_status\": \"approved\"")
                .replacing("\"details\": null", with: "\"details\": \(invitedDetails)")
        case let path where path.hasSuffix("F7"):
            invitedRide
        case "/me/reminders":
            reminders
        case "/moderation/reports":
            reports
        case "/moderation/suspensions":
            "[]"
        case let path where path.hasSuffix("/expenses"):
            costs
        case "/me/rides":
            "[\(joinedRide), \(hostedRide), \(finishedRide)]"
        case "/me/clubs", "/clubs/search":
            "[\(club)]"
        case "/me/following/rides":
            "[\(joinedRide)]"
        case let path where path.hasPrefix("/clubs/") && path.hasSuffix("/rides"):
            "[\(hostedRide)]"
        case let path where path.hasPrefix("/clubs/") && path.hasSuffix("/members"):
            clubMembers
        case let path where path.hasPrefix("/clubs/"):
            club
        case let path where path.hasPrefix("/riders/"):
            otherRider
        case "/me/totals":
            #"{"rides": 14, "hosted": 5, "distance_m": 1284000, "longest_m": 212000}"#
        case "/rides/search":
            "{\"rides\": [\(openRide), \(joinedRide)], \"next\": null}"
        case let path where path.hasSuffix("/requests"):
            requests
        case let path where path.hasSuffix("/signals"):
            request.httpMethod == "GET" ? "[]" : "{}"
        case let path where path.hasSuffix("/contacts"):
            #"[{"slot": 1, "name": "Father", "phone": "+919876500000"}]"#
        case let path where path.hasSuffix("F6/join"):
            openRide.replacing("\"my_status\": null", with: "\"my_status\": \"requested\"")
        case let path where path.hasSuffix("F6"):
            openRide
        case let path where path.hasSuffix("F5"):
            finishedRide
        case let path where path.hasSuffix("F4"):
            joinedRide
        default:
            hostedRide
        }
        // One ride for all screens: still planned, or on the road.
        let body = mode == "live" || mode == "help"
            ? json.replacing("\"status\": \"scheduled\", \"visibility\": \"invite_only\"",
                with: "\"status\": \"live\", \"visibility\": \"invite_only\"")
            : json
        let response = HTTPURLResponse(
            url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
        return (Data(body.utf8), response)
    }

    /// The next Sunday that isn't tomorrow, or some days after it. The time is in UTC.
    private static func sunday(_ days: Int, _ time: String) -> String {
        let calendar = Calendar(identifier: .gregorian)
        let earliest = Date.now.addingTimeInterval(36 * 60 * 60)
        let sunday = calendar.nextDate(
            after: earliest, matching: DateComponents(hour: 6, weekday: 1),
            matchingPolicy: .nextTime) ?? earliest
        let day = sunday.addingTimeInterval(Double(days) * 24 * 60 * 60)
        return day.formatted(.iso8601.year().month().day()) + "T\(time)Z"
    }

    private static let newRider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "email": "asha@example.com",
         "photo_url": null, "age_confirmed": false, "bikes": [], "emergency_contacts": []}
        """

    private static let rider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "username": "asharides", "email": "asha@example.com",
         "photo_url": null, "age_confirmed": true,
         "bikes": [
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F1",
            "make": "Royal Enfield", "model": "Himalayan", "engine_cc": 452},
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F2",
            "make": "Ather", "model": "450X", "engine_cc": null}],
         "emergency_contacts": [{"slot": 1, "name": "Mother", "phone": "+919876543210"}]}
        """

    private static let hostedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F3", "title": "Lonavala",
         "status": "scheduled", "visibility": "invite_only",
         "start_area": "Bandra", "end_area": "Lonavala",
         "starts_at": "\(sunday(0, "00:30:00.123456"))", "max_riders": 10, "rider_count": 3,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "host_name": "Asha",
         "end_lat": 18.75, "end_lng": 73.4, "road_km": 88,
         "my_status": "approved",
         "details": {
           "start": {"lat": 19.05495, "lng": 72.8294, "name": "12 Hill Road", "area": "Bandra"},
           "end": {"lat": 18.75436, "lng": 73.40632, "name": "Lonavala", "area": "Lonavala"},
           "stops": [{"lat": 18.78693, "lng": 73.34418, "name": "Chai at Khopoli", "area": null}],
           "invite_code": "K7M2QX9RTP", "request_count": 2,
           "members": [
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "role": "host", "in_closed_channel": true,
              "bike_make": "Royal Enfield", "bike_model": "Himalayan"},
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "role": "sweep", "in_closed_channel": true,
              "bike_make": "KTM", "bike_model": "390 Adventure"},
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "name": "Meera", "role": "rider", "in_closed_channel": false,
              "bike_make": null, "bike_model": null}]}}
        """

    private static let joinedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F4", "title": "Matheran",
         "status": "scheduled", "visibility": "public",
         "start_area": "Panvel", "end_area": "Matheran",
         "end_lat": 19.0, "end_lng": 73.25, "road_km": 80,
         "starts_at": "\(sunday(7, "00:30:00"))", "max_riders": 15, "rider_count": 9,
         "pace": "steady", "experience": "some", "min_engine_cc": 250,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "host_name": "Kabir",
         "my_status": "requested", "distance_km": 34, "details": null}
        """

    private static let openRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F6", "title": "Alibaug",
         "status": "scheduled", "visibility": "public",
         "start_area": "Panvel", "end_area": "Alibaug",
         "end_lat": 18.65, "end_lng": 72.85, "road_km": 95,
         "starts_at": "\(sunday(6, "02:00:00"))", "max_riders": 8, "rider_count": 4,
         "pace": "relaxed", "experience": "anyone", "min_engine_cc": 0,
         "join_form": {"phone": true, "licence": true, "questions": ["Where will you meet us?"]},
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "host_name": "Meera",
         "my_status": null, "distance_km": 41, "details": null}
        """

    private static let invitedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F7", "title": "Breakfast at Karjat",
         "status": "scheduled", "visibility": "invite_only",
         "start_area": "Thane", "end_area": "Karjat",
         "end_lat": 18.9, "end_lng": 73.3, "road_km": 62,
         "starts_at": "\(sunday(13, "00:30:00"))", "max_riders": 6, "rider_count": 2,
         "pace": "relaxed", "experience": "anyone", "min_engine_cc": 0,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "host_name": "Kabir",
         "my_status": null, "invited": true, "details": null}
        """

    private static let invitedDetails = """
        {"start": {"lat": 19.2183, "lng": 72.9781, "name": "Thane station", "area": "Thane"},
         "end": {"lat": 18.9107, "lng": 73.3236, "name": "Karjat", "area": "Karjat"},
         "invite_code": null, "request_count": null, "members": []}
        """

    private static let riders = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "username": "kabir_390"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3", "name": "Rohan", "username": "rohan",
          "photo_id": "6F9619FF-8B86-4D01-B42D-00CF4FC96461"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "name": "Zoya", "username": null}]
        """

    private static let rideInvites = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "name": "Zoya", "status": "open"}]
        """

    private static let finishedRide = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F5", "title": "Lavasa loop",
         "status": "ended", "visibility": "public", "start_area": "Pune", "end_area": "Lavasa",
         "starts_at": "2026-12-20T01:00:00Z", "started_at": "2026-12-20T01:10:00Z",
         "ended_at": "2026-12-20T05:25:00Z", "max_riders": 12, "rider_count": 2,
         "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "host_name": "Kabir",
         "my_status": "approved",
         "details": {
           "start": {"lat": 18.5204, "lng": 73.8567, "name": "Shaniwar Wada", "area": "Pune"},
           "end": {"lat": 18.4097, "lng": 73.5066, "name": "Lavasa", "area": "Lavasa"},
           "invite_code": null, "request_count": null,
           "members": [
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "role": "host",
              "bike_make": "KTM", "bike_model": "390 Adventure", "distance_m": 131400},
             {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "role": "rider",
              "bike_make": "Royal Enfield", "bike_model": "Himalayan", "distance_m": 128700}]}}
        """

    private static let ridePost = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96451", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2",
         "author_name": "Meera", "author_photo_id": null, "text": "Rain all the way up, and worth every minute.",
         "photo_id": "6F9619FF-8B86-4D01-B42D-00CF4FC96461", "ride_title": "Lavasa loop",
         "ride_distance_m": 128700, "likes": 42, "comments": 2, "i_like": false,
         "created_at": "2026-12-28T09:30:00.123Z"}
        """

    private static let textPost = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96452", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3",
         "author_name": "Rohan", "author_photo_id": null, "text": "First ride with a group. Thank you all!",
         "photo_id": null, "ride_title": null, "ride_distance_m": null, "likes": 7, "comments": 0,
         "i_like": true, "created_at": "2026-12-27T15:00:00Z"}
        """

    private static let newPost = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96453", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF",
         "author_name": "Asha", "author_photo_id": null, "text": "Chai at Khopoli",
         "photo_id": null, "ride_title": null, "ride_distance_m": null, "likes": 0, "comments": 0,
         "i_like": false, "created_at": "2026-12-28T10:00:00Z"}
        """

    private static let comments = """
        [{"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96471", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1",
          "author_name": "Kabir", "author_photo_id": null, "text": "That last bend, though!",
          "created_at": "2026-12-28T10:00:00Z"},
         {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC96472", "author_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4",
          "author_name": "Zoya", "author_photo_id": null, "text": "Take me along next time",
          "created_at": "2026-12-28T10:20:00Z"}]
        """

    private static let club = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964C1", "name": "Mumbai Coast Riders",
         "about": "Easy rides along the coast, every Sunday.", "area": "Mumbai",
         "owner_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "owner_name": "Asha",
         "member_count": 3, "my_status": "approved", "request_count": 1}
        """

    private static let clubMembers = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3", "name": "Rohan", "status": "requested"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "name": "Asha", "status": "approved"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "status": "approved"},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "name": "Meera", "status": "approved"}]
        """

    private static let otherRider = """
        {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "name": "Kabir", "username": "kabir_390", "rides": 31, "hosted": 12,
         "followers": 48, "following": 20, "i_follow": false,
         "bikes": [{"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964B1", "make": "KTM",
                    "model": "390 Adventure", "engine_cc": 373}]}
        """

    private static let badges = """
        [{"kind": "distance_km", "goal": 100, "progress": 100},
         {"kind": "distance_km", "goal": 1000, "progress": 1000},
         {"kind": "distance_km", "goal": 5000, "progress": 1284},
         {"kind": "rides", "goal": 10, "progress": 10},
         {"kind": "rides", "goal": 50, "progress": 14},
         {"kind": "hosted", "goal": 10, "progress": 5},
         {"kind": "places", "goal": 10, "progress": 8}]
        """

    private static let reminders = """
        [{"bike_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F1", "kind": "service", "due_on": "2027-02-14"},
         {"bike_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F1", "kind": "insurance", "due_on": "2027-06-30"}]
        """

    private static let reports = """
        [{"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964A1", "reason": "Kept overtaking inside the group and shouted at us.",
          "created_at": "2026-12-21T09:30:00Z", "reporter_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "reporter_name": "Meera",
          "reported_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "reported_name": "Zoya", "ride_title": "Lavasa loop",
          "reporters": 2}]
        """

    private static let costs = """
        {"total": 185000,
         "expenses": [
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964A3", "title": "Breakfast", "amount": 65000, "paid_by": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF",
            "paid_by_name": "Asha", "split_between": ["6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "6F9619FF-8B86-4D01-B42D-00CF4FC964E1"]},
           {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964A2", "title": "Fuel", "amount": 120000, "paid_by": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1",
            "paid_by_name": "Kabir", "split_between": ["6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "6F9619FF-8B86-4D01-B42D-00CF4FC964E1"]}],
         "payments": [{"from": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "from_name": "Asha", "to": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "to_name": "Kabir",
                       "amount": 27500}]}
        """

    private static let foundPlaces = """
        [{"lat": 18.75436, "lng": 73.40632, "name": "Lonavala", "address": "Pune District, Maharashtra", "area": "Lonavala"},
         {"lat": 18.78693, "lng": 73.34418, "name": "Khopoli", "address": "Raigad, Maharashtra", "area": "Khopoli"}]
        """

    private static let nearbyPlaces = """
        [{"lat": 19.0581, "lng": 72.8347, "name": "Hill Road Fuel", "address": "Hill Road, Bandra",
          "phone": "+91 22 5550 0101", "opening_hours": "24/7", "distance_m": 610},
         {"lat": 19.0668, "lng": 72.8335, "name": "Carter Road Pump", "address": "Khar West",
          "phone": null, "opening_hours": null, "distance_m": 1420},
         {"lat": 19.0472, "lng": 72.8392, "name": "Reclamation Fuel Station", "address": "Bandra Reclamation",
          "phone": "+91 22 5550 0102", "opening_hours": null, "distance_m": 1850}]
        """

    /// From Bandra to Lonavala, with a stop in Khopoli. The line is a real road.
    private static let route = #"""
        {"meters": 87970, "seconds": 9000,
         "legs": [{"meters": 75606, "seconds": 7500, "ends_at": 107},
                  {"meters": 12364, "seconds": 1500, "ends_at": 163}],
         "turns": [
           {"at": 0, "kind": "start", "text": "Go east on Hill Road.", "road": "Hill Road", "exit": null},
           {"at": 92, "kind": "left", "text": "Turn left onto Khopoli Road.", "road": "Khopoli Road", "exit": null},
           {"at": 107, "kind": "arrive", "text": "You have arrived.", "road": null, "exit": null},
           {"at": 140, "kind": "keep_right", "text": "Keep right.", "road": null, "exit": null},
           {"at": 163, "kind": "arrive", "text": "You have arrived.", "road": null, "exit": null}],
         "line": "mthsBwno{LmGwAkS|@Fwk@pLItKqDt[mCz@cAoMaf@sHoFjk@_c@aGgMjAy]rGuVnFcFb@eDsNsMyh@ciBzCiEoAsy@pRay@~[{]vBgHR{V~K_x@a_@kg@s}@moDa`@_gCoDsJkZe]S{RtNe|D~H]vMbCrz@q@|E}Abw@wp@nEkBviAsJzAyBq@gHz@cFpW{YdLeQnGkq@W}JsFuNwzAmgCYiEzA{HnwBylDlJaX`_@uv@n}@i_AbKyIrOaHf`@ge@foCwbCx_B}kAtVyb@vl@sg@fWs_@lGaGl`@mKtN}WjW}Cb_@g`@dGkCzVKlGoHpEiMtIoGtY}B~F{D~E_LtIsIhCoFt@cqBtA}Rk@yY`Foh@|ByH`KaPlW}\\hI_WpRg]tYqO|m@cRrf@{HbIwCbf@_@ndAwWzY}Bv]eKbYeUxI}Sl_@s[ht@uf@rVkZ~Wsq@xUkRrZ{f@vX{N`d@wh@zNo^zTic@zGsSvOsGjG|BrCmJo@eUlNmKh@yCtDwCdH{@pKlAEeCvBk@rOg@n@aCjSiApGdDwBhCpFkBjMh@jAUBuArChAkBdBvIr@p@vDoCn@Tz@hPw@VaBqDaC~D{IkCyEcGyB{J{Tme@iZgCiDvEkAxEb@n@[[uGxVmIbSUhe@uUoAmNgCkG|B}D`@oE_OaSMeEnBaFoBaInAiE_AeMfBwTfZyr@~E{Pf@sIcAuK"}
        """#

    private static let requests = """
        [{"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E3", "name": "Rohan", "role": "rider",
          "bike_make": "Triumph", "bike_model": "Speed 400",
          "answers": {"phone": "+919876511111", "has_licence": true, "questions": [
            {"question": "Where will you meet us?", "answer": "At the Panvel fuel station"}]}},
         {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E4", "name": "Zoya", "role": "rider",
          "bike_make": null, "bike_model": null}]
        """
}

/// Three riders on the road, one of whom may need help.
private final class DemoSocket: LiveSocket {
    private var messages: [String]

    init(needsHelp: Bool) {
        let now = Date.now.formatted(.iso8601)
        messages = [
            """
            {"type": "snapshot", "locations": [
              {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1", "lat": 18.84188, "lng": 73.28025,
               "heading": 144, "received_at": "\(now)"},
              {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "lat": 18.85293, "lng": 73.27667,
               "heading": 162, "received_at": "\(now)"},
              {"user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "lat": 18.86496, "lng": 73.27305,
               "heading": 179, "received_at": "\(now)"}]}
            """
        ]
        guard needsHelp else { return }
        messages.append(
            """
            {"type": "signal", "signal": {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964D1",
             "user_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E2", "type": "help",
             "lat": 18.86496, "lng": 73.27305, "created_at": "\(now)"}}
            """)
    }

    func receive() async throws -> SocketMessage {
        while messages.isEmpty { try await Task.sleep(for: .milliseconds(100)) }
        return .text(messages.removeLast())
    }

    func send(_ message: SocketMessage) async throws {
        guard case .text(let text) = message, text.contains(#""talk""#) else { return }
        messages.append(#"{"type": "talk_allowed", "channel": "group"}"#)
    }

    func ping(onAnswer: @escaping @Sendable () -> Void) { onAnswer() }
    func close() {}
}

/// A walkie-talkie without a microphone or a speaker.
final class SilentAudio: VoiceAudio {
    private var microphone: AsyncStream<Data>.Continuation?

    func start() throws {}
    func stop() {}
    func newSpeaker() {}
    func play(_ packet: Data) {}
    func finishSpeaker() {}

    func record() async throws -> AsyncStream<Data> {
        let (packets, microphone) = AsyncStream.makeStream(of: Data.self)
        self.microphone = microphone
        return packets
    }

    func stopRecording() {
        microphone?.finish()
        microphone = nil
    }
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
