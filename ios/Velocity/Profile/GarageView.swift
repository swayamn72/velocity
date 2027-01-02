import SwiftUI

/// The Profile tab: this rider, what they did, and their bikes.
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
            TabPage {
                HStack {
                    Text("Rider passport").text(.heading)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .accessibilityAddTraits(.isHeader)
                    NavigationLink { SettingsView() } label: { RoundIcon(icon: .settings) }
                        .accessibilityLabel("Settings")
                }
                .padding(.leading, 4)
                .padding(.bottom, 2)
                if let profile = session.profile {
                    passport(profile)
                    bikes(profile.bikes)
                }
                badgeTiles
                NavigationLink { ContactsView() } label: {
                    Row(opening: .phone, "Emergency contacts", contacts).box()
                }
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

    /// Tapping it explains the levels. The button on the face is next to it and not inside, so
    /// that both can be tapped.
    private func passport(_ profile: Profile) -> some View {
        NavigationLink { LevelView() } label: {
            Passport(
                rider: profile.id, photo: profile.photoId, name: profile.name ?? "",
                details: [
                    level.map { "Level \($0.level), \($0.name)" }, profile.username.map { "@\($0)" },
                ].compactMap(\.self),
                numbers: [
                    (totals?.distanceM.asDistance ?? "–", "ridden"),
                    (totals.map { "\($0.rides)" } ?? "–", totals?.rides == 1 ? "ride" : "rides"),
                    (totals.map { "\($0.hosted)" } ?? "–", "hosted"),
                ]
            ) {
                VStack(alignment: .leading, spacing: 8) {
                    ProgressBar(value: level?.progress ?? 0)
                    if let level {
                        Text("\(level.nextXp - level.xp) XP to level \(level.level + 1)").note()
                    }
                }
            }
        }
        .overlay(alignment: .topLeading) {
            Button { sheet = .profile } label: {
                Color.clear
                    .frame(width: Passport<EmptyView>.faceSize, height: Passport<EmptyView>.faceSize)
                    .overlay(alignment: .bottomTrailing) {
                        Symbol(.pencil, size: 14)
                            .foregroundStyle(Theme.ink.light)
                            .frame(width: 28, height: 28)
                            .background(.white, in: .circle)
                    }
            }
            .accessibilityLabel("Edit profile")
            .padding(Passport<EmptyView>.edge)
        }
    }

    @ViewBuilder
    private func bikes(_ bikes: [Bike]) -> some View {
        ForEach(bikes) { bike in
            NavigationLink { BikeView(bike: bike) } label: {
                if bike.id == bikes.first?.id {
                    bikeCard(bike)
                } else {
                    Row(opening: .motorbike, "\(bike.make) \(bike.model)", nextDate(of: bike)).box()
                }
            }
        }
        Button { sheet = .bike } label: { Row(opening: .plus, "Add a bike").box() }
    }

    /// White in both modes, because the picture is.
    private func bikeCard(_ bike: Bike) -> some View {
        VStack(spacing: 4) {
            Row("\(bike.make) \(bike.model)", nextDate(of: bike)) {
                EmptyView()
            } end: {
                Forward()
            }
            BikePicture(bike: bike)
        }
        .padding(18)
        .onLight()
        .background(.white, in: .rect(cornerRadius: 26))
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

    /// Three that this rider has, and the next one.
    private var badgeTiles: some View {
        let known = badges.filter { $0.title != nil }
        let earned = Array(known.filter(\.isEarned).suffix(3))
        let next = Array(known.filter { !$0.isEarned }.prefix(4 - earned.count))
        return NavigationLink { BadgesView() } label: {
            if known.isEmpty {
                Row(opening: .medal, "Badges").box()
            } else {
                HStack(spacing: 8) {
                    ForEach(Array(earned.enumerated()), id: \.offset) { _, badge in
                        Tile(icon: badge.icon, text: badge.title ?? "", isSmall: true)
                    }
                    ForEach(Array(next.enumerated()), id: \.offset) { _, badge in
                        Tile(icon: .lock, text: badge.title ?? "", isSmall: true).opacity(0.5)
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityLabel("Badges")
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
