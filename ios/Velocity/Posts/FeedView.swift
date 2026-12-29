import SwiftUI

/// Posts of everyone, or only of riders I follow. Newest first.
struct FeedView: View {
    @Environment(Session.self) private var session
    @Binding var path: NavigationPath
    @Binding var section: CommunityView.Section

    @State private var posts: [Post]?
    @State private var onlyFollowing = false
    @State private var hasMore = false
    @State private var isWriting = false
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            CommunityPicker(section: $section)
            ForEach(posts ?? []) { post in
                PostCard(
                    post: post, onOpen: { path.append(PostLink(post: post)) },
                    onChange: { replace(post.id, with: $0) }, onHide: hide
                )
                .cardRow()
                .task { if post.id == posts?.last?.id { await loadMore() } }
            }
        }
        .overlay {
            if let posts, posts.isEmpty {
                ContentUnavailableView(
                    "No posts yet", systemImage: "photo.on.rectangle",
                    description: Text(
                        onlyFollowing
                            ? "Follow riders to see their posts here." : "Write the first one."))
            } else if posts == nil, error == nil {
                ProgressView()
            }
        }
        .toolbar {
            Menu("Show", systemImage: "line.3.horizontal.decrease") {
                Picker("Show", selection: $onlyFollowing) {
                    Text("Everyone").tag(false)
                    Text("Riders I follow").tag(true)
                }
            }
            Button("New post", systemImage: "square.and.pencil") { isWriting = true }
        }
        .navigationDestination(for: PostLink.self) { link in
            PostView(post: link.post, onChange: { replace(link.post.id, with: $0) }, onHide: hide)
        }
        .sheet(isPresented: $isWriting) { NewPostView { posts = [$0] + (posts ?? []) } }
        .task(id: onlyFollowing) { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func replace(_ id: UUID, with post: Post?) {
        guard let index = posts?.firstIndex(where: { $0.id == id }) else { return }
        if let post { posts?[index] = post } else { posts?.remove(at: index) }
    }

    /// After blocking someone, everything they wrote goes.
    private func hide(_ rider: UUID) {
        posts?.removeAll { $0.authorId == rider }
    }

    private func load() async {
        do {
            let page = try await session.api.posts(following: onlyFollowing)
            posts = page
            hasMore = page.count == APIClient.postsPerPage
        } catch is CancellationError {
        } catch {
            self.error = error
        }
    }

    private func loadMore() async {
        guard hasMore, let last = posts?.last else { return }
        hasMore = false
        guard
            let page = try? await session.api.posts(following: onlyFollowing, before: last.id),
            posts?.last?.id == last.id
        else {
            hasMore = true
            return
        }
        posts? += page
        hasMore = page.count == APIClient.postsPerPage
    }
}

/// Opens a post. It carries the post, so the screen has something to show at once.
struct PostLink: Hashable {
    let post: Post

    static func == (a: PostLink, b: PostLink) -> Bool { a.post.id == b.post.id }
    func hash(into hasher: inout Hasher) { hasher.combine(post.id) }
}

struct PostCard: View {
    @Environment(Session.self) private var session
    let post: Post
    /// Shows the comments. Empty if they are already on the screen.
    var onOpen: (() -> Void)?
    /// Gets the new version, or nothing if the post was deleted.
    let onChange: (Post?) -> Void
    /// Gets the rider who was blocked.
    let onHide: (UUID) -> Void

    @State private var isShowingAuthor = false
    @State private var isReporting = false
    @State private var asking: Question?
    @State private var error: (any Error)?

    private enum Question { case delete, block }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Button { isShowingAuthor = true } label: {
                    HStack(spacing: 12) {
                        RiderPicture(rider: post.authorId, photo: post.authorPhotoId)
                        VStack(alignment: .leading) {
                            Text(post.displayName).font(.headline)
                            Text(post.createdAt, format: .relative(presentation: .named))
                                .font(.subheadline).foregroundStyle(.secondary)
                        }
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                Spacer()
                menu
            }
            if let text = post.text { Text(text) }
            if let photo = post.photoId {
                RemotePhoto(id: photo)
                    .aspectRatio(4 / 3, contentMode: .fit)
                    .clipShape(.rect(cornerRadius: 18))
                    .accessibilityElement()
                    .accessibilityLabel("Photo by \(post.displayName)")
            }
            if let ride = post.ride {
                Label(ride, systemImage: "map.fill")
                    .font(.subheadline.weight(.semibold))
            }
            HStack(spacing: 10) {
                Button { like() } label: {
                    Label("\(post.likes)", systemImage: post.iLike ? "heart.fill" : "heart")
                        .frame(minWidth: 44, minHeight: 44)
                        .contentShape(.rect)
                }
                .foregroundStyle(post.iLike ? Color.accentColor : .primary)
                .accessibilityLabel(post.iLike ? "Unlike, \(post.likes) likes" : "Like, \(post.likes) likes")
                if let onOpen {
                    // A normal link would add an arrow and make the whole card one button.
                    Button(action: onOpen) { comments.contentShape(.rect) }
                        .accessibilityLabel("Comments, \(post.comments)")
                } else {
                    comments
                }
                Spacer()
            }
            .font(.headline)
            .buttonStyle(.plain)
        }
        .glassCard()
        .sheet(isPresented: $isShowingAuthor) { RiderView(id: post.authorId) }
        .sheet(isPresented: $isReporting) {
            ReportForm(rider: post.authorId, name: post.displayName, post: post.id)
        }
        .confirmationDialog(
            asking == .block ? "Block \(post.displayName)?" : "Delete this post?",
            isPresented: Binding(get: { asking != nil }, set: { if !$0 { asking = nil } }),
            titleVisibility: .visible, presenting: asking
        ) { question in
            switch question {
            case .delete:
                Button("Delete post", role: .destructive) {
                    attempt {
                        try await session.api.deletePost(post.id)
                        onChange(nil)
                    }
                }
            case .block:
                Button("Block", role: .destructive) {
                    attempt {
                        try await session.api.block(post.authorId)
                        onHide(post.authorId)
                    }
                }
            }
        } message: { question in
            if question == .block {
                Text("You won't see each other's posts and rides.")
            } else {
                Text("Its likes and comments go too.")
            }
        }
        .errorAlert($error)
    }

    private var comments: some View {
        Label("\(post.comments)", systemImage: "bubble")
            .frame(minWidth: 44, minHeight: 44)
            .accessibilityLabel("Comments, \(post.comments)")
    }

    private var menu: some View {
        Menu {
            if post.authorId == session.profile?.id {
                Button("Delete post", role: .destructive) { asking = .delete }
            } else {
                Button("Report") { isReporting = true }
                Button("Block", role: .destructive) { asking = .block }
            }
        } label: {
            Image(systemName: "ellipsis").frame(width: 44, height: 44).contentShape(.rect)
        }
        .accessibilityLabel("Options for this post")
    }

    /// The heart changes at once. It goes back if the backend can't be reached.
    private func like() {
        let old = post
        onChange(old.withLike(!old.iLike))
        Task {
            do {
                try await session.api.setLike(!old.iLike, on: old.id)
            } catch {
                onChange(old)
                self.error = error
            }
        }
    }

    private func attempt(_ action: @escaping () async throws -> Void) {
        Task {
            do { try await action() } catch { self.error = error }
        }
    }
}
