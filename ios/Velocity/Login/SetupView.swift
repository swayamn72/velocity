import SwiftUI

/// The first thing after logging in for the first time.
struct SetupView: View {
    @Environment(Session.self) private var session
    @State var name: String
    @State private var isAdult = false

    var body: some View {
        NavigationStack {
            Form {
                Section("Your name") {
                    TextField("Name", text: $name)
                        .textContentType(.name)
                }
                Section {
                    Toggle("I am 18 or older", isOn: $isAdult)
                } footer: {
                    Text("Riders on Velocity must be adults.")
                }
                Section {
                    AsyncButton {
                        try await session.save(name: name, confirmAge: true)
                    } label: {
                        Text("Continue").frame(maxWidth: .infinity)
                    }
                    .disabled(!isAdult || name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .navigationTitle("Welcome")
            .toolbar {
                Button("Log out") { Task { await session.logOut() } }
            }
        }
    }
}
