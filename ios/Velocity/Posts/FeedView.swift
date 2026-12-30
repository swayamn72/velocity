import SwiftUI

/// Posts of everyone, or only of riders I follow. Newest first.
struct FeedView: View {
    @Environment(Session.self) private var session
    @Binding var path: NavigationPath
    /// A new number loads the list again.
    let refresh: Int

    @State private var posts: [Post]?
    @State private var onlyFollowing = false
    @State private var hasMore = false
    @State private var error: (any Error)?

    private struct Reason: Equatable {
        let onlyFollowing: Bool
        let refresh: Int
    }

    var body: some View {
        // Not a lazy one: inside a page with more than posts, scrolling it froze the app.
        VStack(alignment: .leading, spacing: 12) {
            Button {
                onlyFollowing.toggle()
            } label: {
                Text(onlyFollowing ? "From riders you follow" : "From everyone")
                Symbol(.down, size: 18)
            }
            .buttonStyle(.words)
            .accessibilityHint("Changes whose posts you see")
            ForEach(posts ?? []) { post in
                PostCard(
                    post: post, onOpen: { path.append(link(to: post)) },
                    onChange: { replace(post.id, with: $0) }, onHide: hide
                )
            }
            if hasMore {
                AsyncButton { try await loadMore() } label: { Text("Show older posts") }
                    .buttonStyle(.go(.quiet))
            }
            if let posts, posts.isEmpty {
                Nothing(
                    .camera, "No posts yet",
                    onlyFollowing
                        ? "Follow riders to see their posts here." : "Write the first one.")
            } else if posts == nil, error == nil {
                Waiting()
            }
        }
        .task(id: Reason(onlyFollowing: onlyFollowing, refresh: refresh)) { await load() }
        .errorAlert($error)
    }

    private func link(to post: Post) -> PostLink {
        PostLink(post: post, onChange: { replace(post.id, with: $0) }, onHide: hide)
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

    private func loadMore() async throws {
        guard let last = posts?.last else { return }
        let page = try await session.api.posts(following: onlyFollowing, before: last.id)
        // Drop the page if the list was loaded again meanwhile.
        guard posts?.last?.id == last.id else { return }
        posts? += page
        hasMore = page.count == APIClient.postsPerPage
    }
}

/// Opens a post. It carries the post, so the screen has something to show at once.
struct PostLink: Hashable {
    let post: Post
    /// Gets the new version, or nothing if the post was deleted.
    var onChange: (Post?) -> Void = { _ in }
    /// Gets the rider who was blocked.
    var onHide: (UUID) -> Void = { _ in }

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
    @State private var question: Question?
    @State private var error: (any Error)?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let photo = post.photoId {
                RemotePhoto(id: photo)
                    .aspectRatio(4 / 3, contentMode: .fit)
                    .accessibilityElement()
                    .accessibilityLabel("Photo by \(post.displayName)")
            }
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    Button { isShowingAuthor = true } label: {
                        Row(
                            post.displayName,
                            [post.ride, post.createdAt.formatted(.relative(presentation: .named))]
                                .compactMap(\.self).joined(separator: ", ")
                        ) {
                            RiderPicture(rider: post.authorId, photo: post.authorPhotoId, size: 42)
                        }
                    }
                    .buttonStyle(.press)
                    Button { question = options } label: {
                        Symbol(.more, size: 20).frame(width: 40, height: 44)
                    }
                    .buttonStyle(.press)
                    .accessibilityLabel("Options for this post")
                }
                if let text = post.text { Text(text) }
                HStack(spacing: 18) {
                    count(
                        .heart, post.likes,
                        post.iLike ? "Unlike, \(post.likes) likes" : "Like, \(post.likes) likes",
                        color: post.iLike ? AnyShapeStyle(Theme.accent) : AnyShapeStyle(Theme.ink),
                        action: like)
                    if let onOpen {
                        count(.comment, post.comments, "Comments, \(post.comments)", action: onOpen)
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 12)
        }
        .background(Theme.box)
        .clipShape(.rect(cornerRadius: 26))
        .sheet(isPresented: $isShowingAuthor) { RiderView(id: post.authorId, leave: .close) }
        .sheet(isPresented: $isReporting) {
            ReportForm(rider: post.authorId, name: post.displayName, post: post.id)
        }
        .ask($question)
        .errorAlert($error)
    }

    private func count(
        _ icon: Icon, _ number: Int, _ name: String,
        color: AnyShapeStyle = AnyShapeStyle(Theme.ink), action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 7) {
                Symbol(icon, size: 22).foregroundStyle(color)
                Text("\(number)").text(.strong)
            }
            .frame(minWidth: 44, minHeight: 44)
        }
        .buttonStyle(.press)
        .accessibilityLabel(name)
    }

    private var options: Question {
        if post.authorId == session.profile?.id {
            return Question(
                title: "Delete this post?", text: "Its likes and comments go too.",
                choices: [
                    .work("Delete post") {
                        try await session.api.deletePost(post.id)
                        onChange(nil)
                    }
                ])
        }
        return Question(
            title: "Post by \(post.displayName)",
            choices: [
                .open("Report", .flag) { isReporting = true },
                .open("Block \(post.displayName)", .block) { question = block },
            ])
    }

    private var block: Question {
        Question(
            title: "Block \(post.displayName)?",
            text: "You won't see each other's posts and rides.",
            choices: [
                .work("Block") {
                    try await session.api.block(post.authorId)
                    onHide(post.authorId)
                }
            ])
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
}
