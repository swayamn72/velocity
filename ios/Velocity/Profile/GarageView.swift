import SwiftUI

/// The Garage tab: this rider, their bikes, and what they did.
struct GarageView: View {
    @Environment(Session.self) private var session
    @State private var totals: Totals?
    @State private var level: Level?
    @State private var badges: [Badge] = []
    @State private var reminders: [BikeReminder] = []
    @State private var sheet: Sheet?

    private enum Sheet: String, Identifiable {
        case profile, bike
        var id: Self { self }
    }

    var body: some View {
        NavigationStack {
            FullCard {
                EmptyView()
            } content: {
                if let profile = session.profile {
                    header(profile)
                    Image("garage-bike").resizable().scaledToFill()
                        .frame(height: 190)
                        .clipped()
                        .padding(.horizontal, -16)
                        .accessibilityHidden(true)
                    bikes(profile.bikes)
                }
                progress
                NavigationLink { ContactsView() } label: {
                    Row(opening: .phone, "Emergency contacts", contacts).box()
                }
                NavigationLink { SettingsView() } label: { Row(opening: .settings, "Settings").box() }
            } footer: {
                TabBar()
            }
            .buttonStyle(.press)
            .refreshable { await load() }
            .task { await load() }
        }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .profile: if let profile = session.profile { EditProfileForm(profile: profile) }
            case .bike: BikeForm()
            }
        }
    }

    private func header(_ profile: Profile) -> some View {
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 0) {
                Text(profile.name ?? "").text(.big).lineLimit(1).minimumScaleFactor(0.5)
                    .accessibilityAddTraits(.isHeader)
                if let username = profile.username { Text("@\(username)").note() }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            Button { sheet = .profile } label: {
                RiderPicture(rider: profile.id, photo: profile.photoId, size: 64)
                    .overlay(alignment: .bottomTrailing) {
                        Symbol(.pencil, size: 13)
                            .foregroundStyle(Theme.onGradient)
                            .frame(width: 26, height: 26)
                            .background(Theme.gradient, in: .circle)
                    }
            }
            .accessibilityLabel("Edit profile")
        }
        .padding(.top, 18)
    }

    @ViewBuilder
    private func bikes(_ bikes: [Bike]) -> some View {
        ForEach(bikes) { bike in
            NavigationLink { BikeView(bike: bike) } label: {
                Row("\(bike.make) \(bike.model)", nextDate(of: bike)) {
                    Symbol(.motorbike, size: 28)
                } end: {
                    Forward()
                }
                .box()
            }
        }
        Button { sheet = .bike } label: { Row(.plus, "Add a bike").box() }
    }

    /// Such as "Service due 14 February".
    private func nextDate(of bike: Bike) -> String {
        let dates = reminders.filter { $0.bikeId == bike.id }
            .compactMap { reminder in reminder.date().map { (reminder.kind.label, $0) } }
        guard let next = dates.min(by: { $0.1 < $1.1 }) else {
            return "Add when its service is due"
        }
        return "\(next.0) due \(next.1.formatted(.dateTime.day().month(.wide)))"
    }

    @ViewBuilder
    private var progress: some View {
        NavigationLink { LevelView() } label: {
            VStack(spacing: 10) {
                Row(level.map { "Level \($0.level)" } ?? "Level") {
                    EmptyView()
                } end: {
                    if let level {
                        Text("\(level.nextXp - level.xp) XP to level \(level.level + 1)").note()
                    }
                }
                ProgressBar(value: level?.progress ?? 0)
            }
            .box()
        }
        Stats(items: [
            ("Distance", totals?.distanceM.asDistance ?? "–"),
            ("Rides", totals.map { "\($0.rides)" } ?? "–"),
            ("Hosted", totals.map { "\($0.hosted)" } ?? "–"),
        ])
        NavigationLink { BadgesView() } label: {
            Row(opening: .medal, "Badges", earned).box()
        }
    }

    private var earned: String? {
        badges.isEmpty ? nil : "\(badges.filter(\.isEarned).count) earned"
    }

    private var contacts: String {
        switch session.profile?.emergencyContacts.count ?? 0 {
        case 0: "Nobody yet"
        case 1: "1 person"
        case let count: "\(count) people"
        }
    }

    /// Without signal the old numbers stay. They aren't worth an error message.
    private func load() async {
        try? await session.reload()
        async let totals = try? session.api.totals()
        async let level = try? session.api.level()
        async let badges = try? session.api.badges()
        async let reminders = try? session.api.reminders()
        if let new = await totals { self.totals = new }
        if let new = await level { self.level = new }
        if let new = await badges { self.badges = new }
        if let new = await reminders { self.reminders = new }
    }
}

/// Who to call if this rider asks for help.
struct ContactsView: View {
    @Environment(Session.self) private var session
    @State private var adding: Slot?
    @State private var question: Question?

    private struct Slot: Identifiable { let id: Int }

    var body: some View {
        let contacts = session.profile?.emergencyContacts ?? []
        Page("Emergency contacts") {
            ForEach(contacts) { contact in
                Row(.phone, contact.name, contact.phone) {
                    RoundButton(icon: .trash, name: "Remove \(contact.name)") {
                        question = Question(
                            title: "Remove \(contact.name)?",
                            choices: [
                                .work("Remove") { try await session.removeContact(contact) }
                            ])
                    }
                }
                .box()
            }
            if contacts.isEmpty {
                Nothing(.phone, "Nobody yet", "Add up to three people, such as your family.")
            }
            Text("The host of your ride sees these only if you ask for help.").note()
        } footer: {
            if let slot = (1...3).first(where: { slot in !contacts.contains { $0.slot == slot } }) {
                Button("Add a contact") { adding = Slot(id: slot) }.buttonStyle(.go())
            }
        }
        .sheet(item: $adding) { ContactForm(slot: $0.id) }
        .ask($question)
    }
}
