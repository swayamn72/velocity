import SwiftUI

/// Something the app asks or tells the rider, on a card at the bottom of the screen: a menu,
/// "are you sure?" or an error. All of them look and work the same.
struct Question: Identifiable {
    struct Choice {
        let name: String
        let icon: Icon?
        let kind: GoStyle.Kind
        /// Runs while the card is still there, so that it can show an error.
        let work: (() async throws -> Void)?
        /// Runs once the card is gone, because it opens something else.
        let next: (() -> Void)?

        static func work(
            _ name: String, _ icon: Icon? = nil, kind: GoStyle.Kind = .main,
            _ work: @escaping () async throws -> Void
        ) -> Choice {
            Choice(name: name, icon: icon, kind: kind, work: work, next: nil)
        }

        static func open(
            _ name: String, _ icon: Icon? = nil, kind: GoStyle.Kind = .quiet,
            _ next: @escaping () -> Void
        ) -> Choice {
            Choice(name: name, icon: icon, kind: kind, work: nil, next: next)
        }
    }

    let title: String
    var text: String?
    var choices: [Choice] = []
    var cancel = "Cancel"

    var id: String { title + (text ?? "") }
}

extension View {
    func ask(_ question: Binding<Question?>) -> some View {
        modifier(Asking(question: question))
    }

    /// Shows an error. Something the rider cancelled is not an error.
    func errorAlert(_ error: Binding<(any Error)?>) -> some View {
        ask(
            Binding(
                get: { error.wrappedValue.flatMap(Question.init(error:)) },
                set: { if $0 == nil { error.wrappedValue = nil } }))
    }
}

extension Question {
    init?(error: any Error) {
        if error is CancellationError { return nil }
        self.init(
            title: "That didn't work",
            text: (error as? APIError)?.message ?? error.localizedDescription,
            cancel: "OK")
    }
}

private struct Asking: ViewModifier {
    @Binding var question: Question?
    @State private var next: (() -> Void)?

    func body(content: Content) -> some View {
        content.sheet(item: $question) {
            let run = next
            next = nil
            run?()
        } content: { question in
            QuestionCard(question: question) { next = $0 }
        }
    }
}

/// A card at the bottom of the screen, as tall as what is on it. The sheet itself is the card,
/// because iOS would draw its own glass around another one.
struct BottomCard<Content: View>: View {
    @ViewBuilder let content: Content
    @State private var height: CGFloat = 320

    var body: some View {
        ScrollView {
            VStack(spacing: 10) { content }
                .padding(.horizontal, 20)
                .padding(.top, 26)
                .padding(.bottom, 12)
                .frame(maxWidth: .infinity)
                .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .scrollIndicators(.hidden)
        .inCard()
        .velocityLook()
        .presentationDetents([.height(height)])
        .presentationBackground(Theme.card)
        .presentationCornerRadius(38)
        .presentationDragIndicator(.hidden)
    }
}

private struct QuestionCard: View {
    @Environment(\.dismiss) private var dismiss
    let question: Question
    let runAfterwards: (@escaping () -> Void) -> Void

    var body: some View {
        BottomCard {
            Text(question.title).text(.heading).multilineTextAlignment(.center)
                .accessibilityAddTraits(.isHeader)
            if let text = question.text {
                Text(text).foregroundStyle(Theme.dim).multilineTextAlignment(.center)
                    .padding(.bottom, 4)
            }
            ForEach(Array(question.choices.enumerated()), id: \.offset) { _, choice in
                button(choice)
            }
            Button(question.cancel) { dismiss() }
                .buttonStyle(.go(question.choices.isEmpty ? .main : .quiet))
        }
    }

    private func button(_ choice: Question.Choice) -> some View {
        AsyncButton {
            if let work = choice.work { try await work() }
            if let next = choice.next { runAfterwards(next) }
            dismiss()
        } label: {
            if let icon = choice.icon { Symbol(icon, size: 22) }
            Text(choice.name)
        }
        .buttonStyle(.go(choice.kind))
    }
}

/// A button for something that takes a moment. It can't be tapped twice, and shows errors.
struct AsyncButton<Label: View>: View {
    let action: () async throws -> Void
    @ViewBuilder let label: Label

    @State private var isWorking = false
    @State private var error: (any Error)?

    var body: some View {
        Button {
            isWorking = true
            Task {
                do { try await action() } catch { self.error = error }
                isWorking = false
            }
        } label: {
            HStack(spacing: 10) { label }
                .opacity(isWorking ? 0 : 1)
                .overlay { if isWorking { ProgressView() } }
        }
        .disabled(isWorking)
        .errorAlert($error)
    }
}
