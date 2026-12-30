import SwiftUI

/// The Crew tab: posts, friends and clubs.
struct CommunityView: View {
    enum Section: String, CaseIterable { case posts = "Posts", friends = "Friends", clubs = "Clubs" }

    @Environment(Session.self) private var session
    @State private var path = NavigationPath()
    @State private var section = Section.posts
    @State private var isWriting = false
    @State private var isCreating = false
    /// A new number loads the posts again.
    @State private var refresh = 0

    var body: some View {
        NavigationStack(path: $path) {
            FullCard {
                EmptyView()
            } content: {
                header
                ChipPicker(selection: $section, choices: Section.allCases) { $0.rawValue }
                switch section {
                case .posts: FeedView(path: $path, refresh: refresh)
                case .friends: FriendsView()
                case .clubs: ClubsView(path: $path)
                }
            } footer: {
                TabBar()
            }
            .refreshable { refresh += 1 }
            .navigationDestination(for: PostLink.self) { PostView(link: $0) }
            .navigationDestination(for: RideView.Source.self) { RideView(source: $0) }
            .navigationDestination(for: Club.ID.self) { ClubView(id: $0) }
        }
        .sheet(isPresented: $isWriting) { NewPostView { refresh += 1 } }
        .sheet(isPresented: $isCreating) { ClubForm { path.append($0.id) } }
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

    private var header: some View {
        HStack(alignment: .bottom) {
            Text("Your crew").text(.big)
                .foregroundStyle(Theme.titleGradient)
                .accessibilityAddTraits(.isHeader)
            Spacer()
            switch section {
            case .posts: RoundButton(icon: .pencil, name: "New post", size: 50) { isWriting = true }
            case .clubs: RoundButton(icon: .plus, name: "New club", size: 50) { isCreating = true }
            case .friends: EmptyView()
            }
        }
        .padding(.top, 180)
        // The picture fades into the card.
        .background(alignment: .top) {
            Image("crew").resizable().scaledToFill()
                .frame(height: 226)
                .frame(maxWidth: .infinity)
                .clipped()
                .mask {
                    LinearGradient(
                        stops: [
                            .init(color: .black, location: 0.5), .init(color: .clear, location: 0.92),
                        ], startPoint: .top, endPoint: .bottom)
                }
                .padding(.horizontal, -16)
                .accessibilityHidden(true)
        }
    }
}

/// My clubs, the rides of people I follow, and finding new clubs.
struct ClubsView: View {
    @Environment(Session.self) private var session
    @Binding var path: NavigationPath
    @State private var rides: [RideSummary] = []
    @State private var clubs: [Club]?
    @State private var query = ""
    @State private var found: [Club]?
    @State private var error: (any Error)?

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            SearchField(name: "Find a club", text: $query) { await search() }
            if let found {
                if found.isEmpty { Text("No clubs with this name.").note() }
                ForEach(found) { card($0) }
            } else if let clubs {
                if clubs.isEmpty {
                    Nothing(.users, "No clubs yet", "Search for a club, or create your own.")
                }
                ForEach(clubs) { card($0) }
                SectionTitle("Rides from riders you follow")
                if rides.isEmpty { Text("Follow riders to see their rides here.").note() }
                ForEach(rides) { ride in
                    Button { path.append(RideView.Source.ride(ride.id)) } label: {
                        RideRow(ride: ride)
                    }
                    .buttonStyle(.press)
                }
            } else if error == nil {
                Waiting()
            }
        }
        .onChange(of: query) { if query.isEmpty { found = nil } }
        .task { await load() }
        .errorAlert($error)
    }

    private func card(_ club: Club) -> some View {
        Button { path.append(club.id) } label: {
            PictureCard(title: club.name, detail: club.subtitle, height: 160) {
                Scenery(club: club)
            }
        }
        .buttonStyle(.press)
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
        return parts.joined(separator: ", ")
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
            TextField("Such as Coast Riders", text: $info.name).field().named("Name")
            TextField("Such as Mumbai", text: $info.area).field().named("Area")
            TextField("What do you ride, and when?", text: $info.about, axis: .vertical)
                .lineLimit(3...8)
                .field()
                .named("About the club")
            Text("Anyone can find the club. You approve everyone who wants to join.").note()
        }
    }
}
