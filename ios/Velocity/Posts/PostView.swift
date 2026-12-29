import SwiftUI

/// One post with its comments.
struct PostView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    @State var post: Post
    let onChange: (Post?) -> Void
    let onHide: (UUID) -> Void

    @State private var comments: [Comment]?
    @State private var text = ""
    @State private var reporting: Comment?
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            PostCard(
                post: post,
                onChange: { new in
                    onChange(new)
                    if let new { post = new } else { dismiss() }
                },
                onHide: {
                    onHide($0)
                    dismiss()
                }
            )
            .cardRow()
            Section("Comments") {
                if let comments, comments.isEmpty {
                    Text("No comments yet.").foregroundStyle(.secondary)
                }
                ForEach(comments ?? []) { row($0) }
            }
        }
        .safeAreaInset(edge: .bottom) { field }
        .navigationTitle("Post")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $reporting) { comment in
            ReportForm(rider: comment.authorId, name: comment.authorName ?? "Rider", quote: comment.text)
        }
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func row(_ comment: Comment) -> some View {
        let isMine = comment.authorId == session.profile?.id
        return HStack(alignment: .top, spacing: 12) {
            RiderPicture(rider: comment.authorId, photo: comment.authorPhotoId, size: 38)
            VStack(alignment: .leading, spacing: 2) {
                HStack {
                    Text(comment.authorName ?? "Rider").font(.headline)
                    Text(comment.createdAt, format: .relative(presentation: .named))
                        .font(.footnote).foregroundStyle(.secondary)
                }
                Text(comment.text)
            }
            Spacer(minLength: 0)
            Menu {
                if !isMine { Button("Report") { reporting = comment } }
                if isMine || post.authorId == session.profile?.id {
                    Button("Delete comment", role: .destructive) { delete(comment) }
                }
            } label: {
                Image(systemName: "ellipsis").frame(width: 44, height: 32).contentShape(.rect)
            }
            .accessibilityLabel("Options for this comment")
        }
    }

    private var field: some View {
        HStack(alignment: .bottom, spacing: 10) {
            TextField("Write a comment", text: $text, axis: .vertical)
                .lineLimit(1...4)
                .padding(.horizontal, 18)
                .padding(.vertical, 13)
                .background(Theme.glass, in: .rect(cornerRadius: 24))
            AsyncButton {
                try await session.api.comment(text, on: post.id)
                text = ""
                await load()
            } label: {
                Text("Send")
            }
            .buttonStyle(.pill(.gradient, isWide: false, height: 48))
            .disabled(text.isBlank || text.count > 500)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background(.bar)
    }

    private func delete(_ comment: Comment) {
        Task {
            do {
                try await session.api.deleteComment(comment.id)
                await load()
            } catch {
                self.error = error
            }
        }
    }

    private func load() async {
        do {
            let id = post.id
            async let newPost = session.api.post(id)
            async let newComments = session.api.comments(on: id)
            let (new, list) = try await (newPost, newComments)
            post = new
            comments = list
            onChange(new)
        } catch is CancellationError {
        } catch {
            self.error = error
        }
    }
}
