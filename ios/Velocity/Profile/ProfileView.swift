import SwiftUI

struct ProfileView: View {
    @Environment(Session.self) private var session
    @State private var sheet: Sheet?
    @State private var isDeleting = false
    @AppStorage(CrashDetector.settingKey) private var crashDetection = false
    @State private var error: (any Error)?

    private enum Sheet: Identifiable {
        case profile, bike, contact(slot: Int)

        var id: String { "\(self)" }
    }

    var body: some View {
        NavigationStack {
            GlassList {
                if let profile = session.profile {
                    Section {
                        header(profile)
                        TotalsCard().cardRow()
                    }
                    Section {
                        NavigationLink { LevelView() } label: {
                            Label("Level and XP", systemImage: "star.fill")
                        }
                        NavigationLink { BadgesView() } label: {
                            Label("Badges", systemImage: "medal.fill")
                        }
                    }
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
                    NavigationLink("Notifications") { NotificationSettingsView() }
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
                case .profile:
                    if let profile = session.profile { EditProfileForm(profile: profile) }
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

    private func header(_ profile: Profile) -> some View {
        HStack(spacing: 16) {
            RiderPicture(rider: profile.id, photo: profile.photoId, size: 76)
            VStack(alignment: .leading, spacing: 2) {
                Text(profile.name ?? "").font(.title2.bold())
                if let username = profile.username { Text("@\(username)") }
                Text(profile.email ?? "").font(.subheadline).foregroundStyle(.secondary)
            }
            Spacer()
            Button("Edit profile", systemImage: "pencil") { sheet = .profile }
                .labelStyle(.iconOnly)
                .buttonStyle(.pill(.glass, isWide: false, height: 48))
        }
        .cardRow()
    }

    private func bikes(_ bikes: [Bike]) -> some View {
        Section("Garage") {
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
