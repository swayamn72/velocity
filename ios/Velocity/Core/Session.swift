import Foundation
import Observation

/// Who is logged in. Screens read it, and update by themselves when it changes.
@Observable
final class Session {
    enum State: Equatable {
        case loading
        /// There is a saved login, but the backend can't be reached.
        case offline
        case loggedOut
        case loggedIn(Profile)
    }

    private(set) var state = State.loading
    /// The live ride this phone is connected to, if any.
    private(set) var live: LiveRide?
    /// Set when the rider taps a notification. The rides screen opens it.
    var rideToOpen: UUID?
    /// The same for a post and for another rider's profile.
    var postToOpen: UUID?
    var riderToOpen: UUID?
    /// Set when the rider scans a QR code with the iPhone's camera. It waits until they log in.
    var inviteToOpen: InviteCode?
    let api: APIClient
    private let openSocket: (URLRequest) -> LiveSocket

    init(api: APIClient, openSocket: @escaping (URLRequest) -> LiveSocket = { WebSocket($0) }) {
        self.api = api
        self.openSocket = openSocket
        api.onLoggedOut = { [weak self] in self?.showLogin() }
    }

    static func forApp() -> Session {
        #if DEBUG
        if let demo = Demo.session() { return demo }
        #endif
        let address = Bundle.main.object(forInfoDictionaryKey: "APIBaseURL") as? String
        guard var url = address.flatMap(URL.init(string:)) else {
            fatalError("API_BASE_URL in project.yml is not a web address")
        }
        #if DEBUG
        url = ServerAddress.saved ?? url
        #endif
        return Session(
            api: APIClient(
                baseURL: url,
                tokens: KeychainTokenStore(),
                transport: { try await URLSession.shared.data(for: $0) }))
    }

    var profile: Profile? {
        if case .loggedIn(let profile) = state { profile } else { nil }
    }

    /// Continues where the rider left off.
    func start() async {
        guard api.hasLogin else {
            state = .loggedOut
            return
        }
        state = .loading
        do {
            try await reload()
            Task { await DistanceLog.sendAll(using: api) }
        } catch let error as APIError where error == .notLoggedIn {
            state = .loggedOut
        } catch {
            state = .offline
        }
    }

    func logIn(googleIdToken: String) async throws {
        try await api.logIn(googleIdToken: googleIdToken)
        try await reload()
    }

    func logIn(_ login: AppleLogin) async throws {
        try await api.logIn(login)
        try await reload()
    }

    func logOut() async {
        live?.stop()
        await api.logOut()
        DistanceLog.clear()
        MyPhone.clear()
        await ReminderAlerts.clear()
        await RideReminders.clear()
        showLogin()
    }

    private func showLogin() {
        live?.stop()
        live = nil
        rideToOpen = nil
        postToOpen = nil
        riderToOpen = nil
        inviteToOpen = nil
        state = .loggedOut
    }

    /// Opens the live map of a ride. Going back to the same one doesn't start again.
    func goLive(_ ride: UUID) -> LiveRide? {
        guard let profile else { return nil }
        if let live, live.rideId == ride, !live.isOver { return live }
        live?.stop()
        var audio: VoiceAudio = PhoneAudio()
        #if DEBUG
        if Demo.isOn { audio = SilentAudio() }
        #endif
        let new = LiveRide(
            rideId: ride, myId: profile.id, api: api, audio: audio, openSocket: openSocket)
        #if DEBUG
        new.start(sharingLocation: !Demo.isOn)
        #else
        new.start()
        #endif
        live = new
        return new
    }

    // MARK: - Profile

    func reload() async throws {
        state = .loggedIn(try await api.get("/me"))
    }

    func save(name: String, confirmAge: Bool = false) async throws {
        struct Changes: Encodable {
            let name: String
            /// Left out of the request when empty.
            let ageConfirmed: Bool?
        }
        let changes = Changes(name: name, ageConfirmed: confirmAge ? true : nil)
        state = .loggedIn(try await api.send("PATCH", "/me", changes))
    }

    /// Without a username the old one stays.
    func save(name: String, username: String?) async throws {
        struct Changes: Encodable {
            let name: String
            let username: String?
        }
        state = .loggedIn(
            try await api.send("PATCH", "/me", Changes(name: name, username: username)))
    }

    /// Empty brings back the helmet.
    func setPhoto(_ id: UUID?) async throws {
        if let id {
            try await api.run("PUT", "/me/photo", body: ["photo_id": id])
        } else {
            try await api.delete("/me/photo")
        }
        try await reload()
    }

    func deleteAccount() async throws {
        try await api.delete("/me")
        api.forget()
        DistanceLog.clear()
        MyPhone.clear()
        await ReminderAlerts.clear()
        await RideReminders.clear()
        showLogin()
    }

    func addBike(make: String, model: String, engineCc: Int?) async throws {
        struct NewBike: Encodable {
            let make: String
            let model: String
            let engineCc: Int?
        }
        let _: Bike = try await api.send(
            "POST", "/me/bikes", NewBike(make: make, model: model, engineCc: engineCc))
        try await reload()
    }

    func removeBike(_ bike: Bike) async throws {
        try await api.delete("/me/bikes/\(bike.id.uuidString.lowercased())")
        try await reload()
    }

    func setContact(slot: Int, name: String, phone: String) async throws {
        // People write numbers with spaces and dashes. The backend wants only + and digits.
        let digits = phone.filter { $0 == "+" || $0.isNumber }
        let _: Contact = try await api.send(
            "PUT", "/me/contacts/\(slot)", ["name": name, "phone": digits])
        try await reload()
    }

    func removeContact(_ contact: Contact) async throws {
        try await api.delete("/me/contacts/\(contact.slot)")
        try await reload()
    }
}
