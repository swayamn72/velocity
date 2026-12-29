import SwiftUI

struct ProfileView: View {
    @Environment(Session.self) private var session
    @State private var sheet: Sheet?
    @State private var isDeleting = false
    @AppStorage(CrashDetector.settingKey) private var crashDetection = false
    @State private var error: (any Error)?

    private enum Sheet: Identifiable {
        case name, bike, contact(slot: Int)

        var id: String { "\(self)" }
    }

    var body: some View {
        NavigationStack {
            Form {
                if let profile = session.profile {
                    Section("About you") {
                        Button { sheet = .name } label: {
                            LabeledContent("Name", value: profile.name ?? "")
                        }
                        .foregroundStyle(.primary)
                        LabeledContent("Email", value: profile.email ?? "")
                    }
                    TotalsSection()
                    Section { NavigationLink("Badges") { BadgesView() } }
                    bikes(profile.bikes)
                    contacts(profile.emergencyContacts)
                }
                Section {
                    Toggle("Crash detection", isOn: $crashDetection)
                } footer: {
                    Text("During a live ride, asks if you're OK after a hard hit and a sudden stop. "
                        + "If you don't answer in 30 seconds, the group is asked for help. "
                        + "It's experimental and can miss a crash. It doesn't call emergency services.")
                }
                Section {
                    NavigationLink("Blocked riders") { BlockedRidersView() }
                }
                if session.profile?.isModerator == true {
                    Section { NavigationLink("Review reports") { ModerationView() } }
                }
                Section {
                    Button("Log out") { Task { await session.logOut() } }
                    Button("Delete account", role: .destructive) { isDeleting = true }
                }
            }
            .navigationTitle("Profile")
            .refreshable { await attempt { try await session.reload() } }
            .sheet(item: $sheet) { sheet in
                switch sheet {
                case .name: NameForm(name: session.profile?.name ?? "")
                case .bike: BikeForm()
                case .contact(let slot): ContactForm(slot: slot)
                }
            }
            .confirmationDialog(
                "Delete your account?", isPresented: $isDeleting, titleVisibility: .visible
            ) {
                Button("Delete account", role: .destructive) {
                    Task { await attempt { try await session.deleteAccount() } }
                }
            } message: {
                Text("Your details are removed and rides you host are cancelled. "
                    + "This can't be undone.")
            }
            .errorAlert($error)
        }
    }

    private func bikes(_ bikes: [Bike]) -> some View {
        Section("Bikes") {
            ForEach(bikes) { bike in
                NavigationLink {
                    BikeView(bike: bike)
                } label: {
                    LabeledContent(
                        "\(bike.make) \(bike.model)",
                        value: bike.engineCc.map { "\($0) cc" } ?? "")
                }
                .swipeActions {
                    Button("Remove", role: .destructive) {
                        Task { await attempt { try await session.removeBike(bike) } }
                    }
                }
            }
            Button("Add a bike") { sheet = .bike }
        }
    }

    private func contacts(_ contacts: [Contact]) -> some View {
        Section {
            ForEach(contacts) { contact in
                LabeledContent(contact.name, value: contact.phone)
                    .swipeActions {
                        Button("Remove", role: .destructive) {
                            Task { await attempt { try await session.removeContact(contact) } }
                        }
                    }
            }
            if let slot = (1...3).first(where: { slot in !contacts.contains { $0.slot == slot } }) {
                Button("Add a contact") { sheet = .contact(slot: slot) }
            }
        } header: {
            Text("Emergency contacts")
        } footer: {
            Text("The host of your ride sees these only if you send Help.")
        }
    }

    private func attempt(_ action: () async throws -> Void) async {
        do { try await action() } catch { self.error = error }
    }
}
