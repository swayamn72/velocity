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
        HStack(spacing: 14) {
            RiderPicture(rider: rider.userId, photo: rider.photoId)
            VStack(alignment: .leading) {
                Text(rider.displayName).font(.headline)
                if let handle = rider.handle {
                    Text(handle).font(.subheadline).foregroundStyle(.secondary)
                }
            }
            Spacer(minLength: 0)
            action
        }
        .contentShape(.rect)
    }
}

/// Finding other riders, and the ones I follow.
struct RidersView: View {
    @Environment(Session.self) private var session
    @Binding var section: CommunityView.Section

    @State private var following: [RiderName]?
    @State private var query = ""
    @State private var found: [RiderName]?
    @State private var showing: RiderName?
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            CommunityPicker(section: $section)
            if let found {
                Section("Search results") {
                    if found.isEmpty {
                        Text("No riders with this name.").foregroundStyle(.secondary)
                    }
                    rows(found)
                }
            } else {
                Section("Riders you follow") {
                    if let following, following.isEmpty {
                        Text("Search for a name or @username to find your friends.")
                            .foregroundStyle(.secondary)
                    }
                    rows(following ?? [])
                }
                Section {
                    NavigationLink("Followers") { FollowersView() }
                }
            }
        }
        .searchable(text: $query, prompt: "Name or @username")
        .textInputAutocapitalization(.never)
        .autocorrectionDisabled()
        .onSubmit(of: .search) { Task { await search() } }
        .onChange(of: query) { if query.isEmpty { found = nil } }
        .sheet(item: $showing, onDismiss: { Task { await load() } }) { RiderView(id: $0.userId) }
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func rows(_ riders: [RiderName]) -> some View {
        ForEach(riders) { rider in
            Button { showing = rider } label: { RiderRow(rider: rider) { EmptyView() } }
                .foregroundStyle(.primary)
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
