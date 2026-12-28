import Foundation

enum APIError: Error, Equatable {
    /// The backend refused, with one of the short names in docs/api.md.
    case refused(String)
    /// No connection, or it was too slow.
    case offline
    /// A reply this version of the app doesn't understand.
    case unexpected

    static let notLoggedIn = APIError.refused("not_logged_in")

    /// What the rider sees.
    var message: String {
        switch self {
        case .offline:
            "Can't connect. Check your internet connection."
        case .refused("invalid_phone"):
            "Enter the phone number with country code, such as +91 98765 43210."
        case .refused("too_many_bikes"):
            "You can add up to 10 bikes."
        case .refused("invalid_request"):
            "Something you entered can't be used. Please check it."
        case .refused("invalid_google_token"):
            "Google login didn't work. Please try again."
        case .refused("not_logged_in"):
            "Please log in again."
        case .refused, .unexpected:
            "Something went wrong. Please try again."
        }
    }
}
