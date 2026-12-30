import SwiftUI

/// One post with its comments.
struct PostView: View {
    @Environment(Session.self) private var session
    @Environment(\.dismiss) private var dismiss
    private let link: PostLink
    @State private var post: Post

    @State private var comments: [Comment]?
    @State private var text = ""
    @State private var reporting: Comment?
    @State private var question: Question?
    @State private var error: (any Error)?

    init(link: PostLink) {
        self.link = link
        _post = State(initialValue: link.post)
    }

    var body: some View {
        Page("Post") {
            PostCard(
                post: post,
                onChange: { new in
                    link.onChange(new)
                    if let new { post = new } else { dismiss() }
                },
                onHide: {
                    link.onHide($0)
                    dismiss()
                }
            )
            SectionTitle("Comments")
            if let comments {
                if comments.isEmpty { Text("No comments yet.").note() }
                ForEach(comments) { row($0) }
            } else if error == nil {
                Waiting()
            }
        } footer: {
            field
        }
        .sheet(item: $reporting) { comment in
            ReportForm(rider: comment.authorId, name: comment.authorName ?? "Rider", quote: comment.text)
        }
        .ask($question)
        .task { await load() }
        .refreshable { await load() }
        .errorAlert($error)
    }

    private func row(_ comment: Comment) -> some View {
        HStack(alignment: .top, spacing: 12) {
            RiderPicture(rider: comment.authorId, photo: comment.authorPhotoId, size: 38)
            VStack(alignment: .leading, spacing: 2) {
                HStack(alignment: .firstTextBaseline) {
                    Text(comment.authorName ?? "Rider").text(.strong)
                    Text(comment.createdAt, format: .relative(presentation: .named)).note()
                }
                Text(comment.text)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button { question = options(comment) } label: {
                Symbol(.more, size: 20).frame(width: 40, height: 40)
            }
            .buttonStyle(.press)
            .accessibilityLabel("Options for this comment")
        }
        .box(padding: 10)
    }

    private func options(_ comment: Comment) -> Question {
        let isMine = comment.authorId == session.profile?.id
        var choices: [Question.Choice] = []
        if !isMine { choices.append(.open("Report", .flag) { reporting = comment }) }
        if isMine || post.authorId == session.profile?.id {
            choices.append(
                .work("Delete comment", .trash, kind: .quiet) {
                    try await session.api.deleteComment(comment.id)
                    await load()
                })
        }
        return Question(title: "Comment by \(comment.authorName ?? "a rider")", choices: choices)
    }

    private var field: some View {
        HStack(alignment: .bottom, spacing: 8) {
            TextField("Write a comment", text: $text, axis: .vertical).lineLimit(1...4).field()
            AsyncButton {
                try await session.api.comment(text, on: post.id)
                text = ""
                await load()
            } label: {
                Text("Send")
            }
            .buttonStyle(.go())
            .frame(width: 96)
            .disabled(text.isBlank || text.count > 500)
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
            link.onChange(new)
        } catch is CancellationError {
        } catch {
            self.error = error
        }
    }
}
