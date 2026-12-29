import SwiftUI

/// The frame around each small form: a title, Cancel and Save.
struct FormSheet<Fields: View>: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    let canSave: Bool
    var saveLabel = "Save"
    let save: () async throws -> Void
    @ViewBuilder let fields: Fields

    var body: some View {
        NavigationStack {
            Form { GlassRows { fields } }
                .onGlow()
                .navigationTitle(title)
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("Cancel") { dismiss() }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        AsyncButton {
                            try await save()
                            dismiss()
                        } label: {
                            Text(saveLabel)
                        }
                        .disabled(!canSave)
                    }
                }
        }
    }
}

extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespaces).isEmpty }
}
