import SwiftUI

/// Posts, clubs and other riders.
struct CommunityView: View {
    enum Section: String, CaseIterable { case posts = "Posts", clubs = "Clubs", riders = "Riders" }

    @Environment(Session.self) private var session
    @State private var path = NavigationPath()
    @State private var section = Section.posts

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                switch section {
                case .posts: FeedView(path: $path, section: $section)
                case .clubs: ClubsView(path: $path, section: $section)
                case .riders: RidersView(section: $section)
                }
            }
            .navigationTitle("Community")
            // The rider tapped a notification about a post.
            .task(id: session.postToOpen) {
                guard let id = session.postToOpen else { return }
                section = .posts
                path = NavigationPath()
                let post = try? await session.api.post(id)
                session.postToOpen = nil
                if let post { path.append(PostLink(post: post)) }
            }
        }
    }
}

struct CommunityPicker: View {
    @Binding var section: CommunityView.Section

    var body: some View {
        Picker("Show", selection: $section) {
            ForEach(CommunityView.Section.allCases, id: \.self) { Text($0.rawValue) }
        }
        .pickerStyle(.segmented)
        .cardRow()
    }
}

/// Rides of the people I follow, my clubs, and finding new clubs.
struct ClubsView: View {
    @Environment(Session.self) private var session
    @Binding var path: NavigationPath
    @Binding var section: CommunityView.Section
    @State private var rides: [RideSummary] = []
    @State private var clubs: [Club]?
    @State private var query = ""
    @State private var found: [Club]?
    @State private var isCreating = false
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            CommunityPicker(section: $section)
            if let found {
                Section("Search results") {
                    if found.isEmpty {
                        Text("No clubs with this name.").foregroundStyle(.secondary)
                    }
                    rows(found)
                }
            } else {
                Section("My clubs") {
                    if let clubs, clubs.isEmpty {
                        Text("Search for a club, or create your own.")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(clubs ?? []) { card($0) }
                }
                Section("Rides from riders you follow") {
                    if rides.isEmpty {
                        Text("Follow riders to see their public rides here.")
                            .foregroundStyle(.secondary)
                    }
                    ForEach(rides) { ride in
                        NavigationLink(value: RideView.Source.ride(ride.id)) {
                            RideRow(ride: ride)
                        }
                    }
                }
            }
        }
        .navigationDestination(for: RideView.Source.self) { RideView(source: $0) }
        .navigationDestination(for: Club.ID.self) { ClubView(id: $0) }
        .toolbar {
            Button("New club", systemImage: "plus") { isCreating = true }
        }
        .searchable(text: $query, prompt: "Find a club")
        .onSubmit(of: .search) { Task { await search() } }
        .onChange(of: query) { if query.isEmpty { found = nil } }
        .sheet(isPresented: $isCreating) { ClubForm { path.append($0.id) } }
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func rows(_ clubs: [Club]) -> some View {
        ForEach(clubs) { club in
            NavigationLink(value: club.id) {
                HStack(spacing: 14) {
                    IconTile("person.3.fill")
                    names(club)
                }
            }
        }
    }

    private func card(_ club: Club) -> some View {
        Button { path.append(club.id) } label: {
            VStack(alignment: .leading, spacing: 0) {
                Scenery(club: club).frame(height: 140)
                names(club).padding(16)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.glass)
            .clipShape(.rect(cornerRadius: 26))
            .overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(Theme.line) }
            .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .cardRow()
    }

    private func names(_ club: Club) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(club.name).font(.headline)
            Text(club.subtitle).font(.subheadline).foregroundStyle(.secondary)
        }
    }

    private func load() async {
        do {
            async let clubs = session.api.myClubs()
            async let rides = session.api.followedRides()
            (self.clubs, self.rides) = try await (clubs, rides)
        } catch {
            self.error = error
        }
    }

    private func search() async {
        guard !query.isBlank else { return }
        do {
            found = try await session.api.findClubs(query)
        } catch {
            self.error = error
        }
    }
}

extension Club {
    var subtitle: String {
        var parts = [memberCount == 1 ? "1 member" : "\(memberCount) members"]
        if let area { parts.insert(area, at: 0) }
        if myStatus == .requested { parts.append("waiting for the owner") }
        if let requestCount, requestCount > 0 { parts.append("\(requestCount) waiting") }
        return parts.joined(separator: " · ")
    }
}

struct ClubForm: View {
    @Environment(Session.self) private var session
    var club: Club?
    let onSaved: (Club) -> Void
    @State private var info = ClubInfo()

    init(editing club: Club? = nil, onSaved: @escaping (Club) -> Void) {
        self.club = club
        self.onSaved = onSaved
        _info = State(
            initialValue: ClubInfo(
                name: club?.name ?? "", about: club?.about ?? "", area: club?.area ?? ""))
    }

    var body: some View {
        FormSheet(
            title: club == nil ? "New club" : "Edit club",
            canSave: !info.name.isBlank && info.name.count <= 50 && info.about.count <= 1000
                && info.area.count <= 100
        ) {
            onSaved(try await session.api.save(info, club: club?.id))
        } fields: {
            TextField("Name", text: $info.name)
            TextField("Area, such as Mumbai", text: $info.area)
            Section {
                TextField("About the club", text: $info.about, axis: .vertical).lineLimit(3...8)
            } footer: {
                Text("Anyone can find the club. You approve everyone who wants to join.")
            }
        }
    }
}
