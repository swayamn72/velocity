import SwiftUI

struct NameForm: View {
    @Environment(Session.self) private var session
    @State var name: String

    var body: some View {
        FormSheet(title: "Your name", canSave: !name.isBlank) {
            try await session.save(name: name)
        } fields: {
            TextField("Name", text: $name).textContentType(.name)
        }
    }
}

struct BikeForm: View {
    @Environment(Session.self) private var session
    @State private var make = ""
    @State private var model = ""
    @State private var engine = ""
    @State private var isElectric = false

    var body: some View {
        FormSheet(title: "Add a bike", canSave: canSave) {
            try await session.addBike(
                make: make, model: model, engineCc: isElectric ? nil : Int(engine))
        } fields: {
            TextField("Make, such as Royal Enfield", text: $make)
            TextField("Model, such as Himalayan", text: $model)
            Toggle("Electric", isOn: $isElectric)
            if !isElectric {
                TextField("Engine size in cc", text: $engine).keyboardType(.numberPad)
            }
        }
    }

    private var canSave: Bool {
        !make.isBlank && !model.isBlank && (isElectric || (1...10_000).contains(Int(engine) ?? 0))
    }
}

struct ContactForm: View {
    @Environment(Session.self) private var session
    let slot: Int
    @State private var name = ""
    @State private var phone = "+91 "

    var body: some View {
        FormSheet(title: "Emergency contact", canSave: !name.isBlank && phone.count > 8) {
            try await session.setContact(slot: slot, name: name, phone: phone)
        } fields: {
            TextField("Name", text: $name)
            TextField("Phone with country code", text: $phone).keyboardType(.phonePad)
        }
    }
}

/// The frame around each small form: a title, Cancel and Save.
private struct FormSheet<Fields: View>: View {
    @Environment(\.dismiss) private var dismiss
    let title: String
    let canSave: Bool
    let save: () async throws -> Void
    @ViewBuilder let fields: Fields

    var body: some View {
        NavigationStack {
            Form { fields }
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
                            Text("Save")
                        }
                        .disabled(!canSave)
                    }
                }
        }
        .presentationDetents([.medium, .large])
    }
}

private extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespaces).isEmpty }
}
