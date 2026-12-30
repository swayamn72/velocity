import Foundation

enum APIError: Error, Equatable {
    /// The backend refused, with one of the short names in docs/api.md.
    case refused(String)
    /// No connection, or it was too slow.
    case offline
    /// The internet works, but our server is off or being updated.
    case unavailable
    /// A reply this version of the app doesn't understand.
    case unexpected

    static let notLoggedIn = APIError.refused("not_logged_in")

    /// What the rider sees.
    var message: String {
        switch self {
        case .offline:
            "Can't connect. Check your internet connection."
        case .unavailable:
            "Velocity isn't available right now. Please try again in a few minutes."
        case .refused("invalid_phone"):
            "Enter the phone number with country code, such as +91 98765 43210."
        case .refused("invalid_username"):
            "A username has 3 to 20 letters, numbers or _."
        case .refused("username_taken"):
            "Someone else has this username. Please try another."
        case .refused("already_asked"):
            "This rider has already asked to join. You can approve them on the page of the ride."
        case .refused("too_many_invites"):
            "You've invited a lot of riders today. Please try again tomorrow."
        case .refused("too_many_bikes"):
            "You can add up to 10 bikes."
        case .refused("invalid_request"):
            "Something you entered can't be used. Please check it."
        case .refused("invalid_google_token"):
            "Google login didn't work. Please try again."
        case .refused("invalid_apple_token"):
            "Apple login didn't work. Please try again."
        case .refused("not_found"):
            "This isn't available any more."
        case .refused("no_route"):
            "There is no road between these places."
        case .refused("maps_unavailable"):
            "Places and roads aren't available right now. Please try again in a few minutes."
        case .refused("ride_full"):
            "This ride is full."
        case .refused("cannot_join"):
            "Your request was declined, so you can't ask again."
        case .refused("join_form_changed"):
            "The host changed the questions. Open the ride again, then try once more."
        case .refused("wrong_ride_state"):
            "The ride has changed in the meantime. Please open it again."
        case .refused("too_many_rides"):
            "You can host up to 20 rides at a time."
        case .refused("too_many_posts"):
            "You've posted a lot today. Please try again tomorrow."
        case .refused("too_many_clubs"):
            "You can own up to 5 clubs."
        case .refused("too_many_expenses"):
            "A ride can have up to 100 costs."
        case .refused("suspended"):
            "This account is suspended, because riders reported it."
        case .refused("club_full"):
            "This club is full."
        case .refused("too_many_requests"):
            "That was a lot at once. Please wait a minute."
        case .refused("too_many_reports"):
            "You've sent many reports today. Please try again tomorrow."
        case .refused("not_logged_in"):
            "Please log in again."
        case .refused, .unexpected:
            "Something went wrong. Please try again."
        }
    }
}
