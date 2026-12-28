import SwiftUI

extension View {
    /// Shows an error in a small window. Something the rider cancelled is not an error.
    func errorAlert(_ error: Binding<(any Error)?>) -> some View {
        let isShown = Binding(
            get: { error.wrappedValue != nil && !(error.wrappedValue is CancellationError) },
            set: { if !$0 { error.wrappedValue = nil } })
        let message = (error.wrappedValue as? APIError)?.message
            ?? error.wrappedValue?.localizedDescription ?? ""
        return alert("That didn't work", isPresented: isShown) {
            Button("OK") {}
        } message: {
            Text(message)
        }
    }
}

/// A button for something that takes a moment. It can't be tapped twice, and shows errors.
struct AsyncButton<Label: View>: View {
    var role: ButtonRole?
    let action: () async throws -> Void
    @ViewBuilder let label: Label

    @State private var isWorking = false
    @State private var error: (any Error)?

    var body: some View {
        Button(role: role) {
            isWorking = true
            Task {
                do { try await action() } catch { self.error = error }
                isWorking = false
            }
        } label: {
            label.opacity(isWorking ? 0 : 1).overlay { if isWorking { ProgressView() } }
        }
        .disabled(isWorking)
        .errorAlert($error)
    }
}
