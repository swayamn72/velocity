import SwiftUI

/// The first thing after logging in for the first time.
struct SetupView: View {
    @Environment(Session.self) private var session
    @State var name: String
    @State private var isAdult = false

    var body: some View {
        Page("Welcome", leave: .none) {
            Text("What do your friends call you?").text(.big)
            TextField("Name", text: $name).textContentType(.name).field()
            Toggle("I am 18 or older", isOn: $isAdult).toggleStyle(.velocity).box()
            Text("Riders on Velocity must be adults.").note()
        } actions: {
            RoundButton(icon: .logOut, name: "Log out") { Task { await session.logOut() } }
        } footer: {
            AsyncButton {
                try await session.save(name: name, confirmAge: true)
            } label: {
                Text("Continue")
            }
            .buttonStyle(.go())
            .disabled(!isAdult || name.isBlank)
        }
    }
}
