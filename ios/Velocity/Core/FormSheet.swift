import SwiftUI

/// The frame around each small form: a title, the fields, and a Save button.
struct FormSheet<Fields: View>: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    let canSave: Bool
    var saveLabel = "Save"
    let save: () async throws -> Void
    @ViewBuilder let fields: Fields

    var body: some View {
        Page(title, leave: .close) {
            fields
        } footer: {
            AsyncButton {
                try await save()
                dismiss()
            } label: {
                Text(saveLabel)
            }
            .buttonStyle(.go())
            .disabled(!canSave)
        }
    }
}

extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespaces).isEmpty }
    /// With a capital letter at the start.
    var asSentence: String { prefix(1).uppercased() + dropFirst() }
}
