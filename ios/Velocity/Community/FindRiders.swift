import SwiftUI

extension RiderName {
    /// Such as "@kabir_390".
    var handle: String? { username.map { "@\($0)" } }
}

/// A rider in a list, with something to do on the right.
struct RiderRow<Action: View>: View {
    let rider: RiderName
    @ViewBuilder let action: Action

    var body: some View {
        Row(rider.displayName, rider.handle) {
            RiderPicture(rider: rider.userId, photo: rider.photoId)
        } end: {
            action
        }
        .box(padding: 10)
    }
}

/// Searches when the rider taps the button on the keyboard.
struct SearchField: View {
    let name: String
    @Binding var text: String
    let search: () async -> Void

    var body: some View {
        HStack(spacing: 10) {
            Symbol(.search, size: 22)
            TextField(name, text: $text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .onSubmit { Task { await search() } }
            if !text.isEmpty {
                Button { text = "" } label: { Symbol(.close, size: 20).frame(width: 34, height: 34) }
                    .buttonStyle(.press)
                    .accessibilityLabel("Clear")
            }
        }
        .field()
    }
}

/// Finding other riders, and the ones I follow.
struct FriendsView: View {
    @Environment(Session.self) private var session

    @State private var following: [RiderName]?
    @State private var query = ""
    @State private var found: [RiderName]?
    @State private var showing: RiderName?
    @State private var error: (any Error)?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SearchField(name: "Name or @username", text: $query) { await search() }
            if let found {
                if found.isEmpty { Text("No riders with this name.").note() }
                rows(found)
            } else if let following {
                NavigationLink { FollowersView() } label: {
                    Row(opening: .heart, "Your followers").box()
                }
                .buttonStyle(.press)
                SectionTitle("Riders you follow")
                if following.isEmpty {
                    Text("Search for a name or @username to find your friends.").note()
                }
                rows(following)
            } else if error == nil {
                Waiting()
            }
        }
        .onChange(of: query) { if query.isEmpty { found = nil } }
        .sheet(item: $showing, onDismiss: { Task { await load() } }) {
            RiderView(id: $0.userId, leave: .close)
        }
        .task { await load() }
        .errorAlert($error)
    }

    private func rows(_ riders: [RiderName]) -> some View {
        ForEach(riders) { rider in
            Button { showing = rider } label: { RiderRow(rider: rider) { Forward() } }
                .buttonStyle(.press)
        }
    }

    private func load() async {
        do {
            following = try await session.api.following()
        } catch is CancellationError {
        } catch {
            self.error = error
        }
    }

    private func search() async {
        do {
            found = try await session.api.findRiders(query)
        } catch {
            self.error = error
        }
    }
}

extension APIClient {
    /// Fewer than two letters would only list strangers, so that finds nobody.
    func findRiders(_ text: String) async throws -> [RiderName] {
        let text = text.trimmingCharacters(in: .whitespaces)
        guard text.count(where: { $0 != "@" }) >= 2 else { return [] }
        return try await send("POST", "/riders/search", ["text": text])
    }
}
