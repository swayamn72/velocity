import SwiftUI
import UserNotifications

struct BikeReminder: Decodable, Equatable {
    enum Kind: String, Codable, CaseIterable, Identifiable {
        case service, insurance, pollution, registration

        var id: String { rawValue }
        var label: String {
            switch self {
            case .service: "Service"
            case .insurance: "Insurance"
            case .pollution: "Pollution certificate"
            case .registration: "Registration"
            }
        }
    }

    let bikeId: UUID
    let kind: Kind
    /// A day without a time, such as "2027-03-01", so it is the same day everywhere.
    let dueOn: String

    static func text(_ date: Date, calendar: Calendar = .current) -> String {
        let day = gregorian(calendar).dateComponents([.year, .month, .day], from: date)
        return String(format: "%04d-%02d-%02d", day.year ?? 0, day.month ?? 0, day.day ?? 0)
    }

    /// Nine in the morning of the day, `days` earlier.
    func date(daysBefore days: Int = 0, calendar: Calendar = .current) -> Date? {
        let parts = dueOn.split(separator: "-").compactMap { Int($0) }
        guard parts.count == 3 else { return nil }
        let calendar = Self.gregorian(calendar)
        let day = DateComponents(year: parts[0], month: parts[1], day: parts[2], hour: 9)
        return calendar.date(from: day).flatMap {
            calendar.date(byAdding: .day, value: -days, to: $0)
        }
    }

    /// The phone may use another calendar, but the backend never does.
    private static func gregorian(_ calendar: Calendar) -> Calendar {
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        return gregorian
    }
}

extension APIClient {
    func reminders() async throws -> [BikeReminder] { try await get("/me/reminders") }

    /// Without a date the reminder is removed.
    func remind(_ bike: UUID, _ kind: BikeReminder.Kind, on date: Date?) async throws {
        let path = "/me/bikes/\(bike)/reminders/\(kind.rawValue)"
        guard let date else { return try await delete(path) }
        try await run("PUT", path, body: ["due_on": BikeReminder.text(date)])
    }
}

/// The phone shows these by itself, a week before and on the day. It needs no signal.
enum ReminderAlerts {
    private static let prefix = "bike-reminder-"

    static func schedule(_ reminders: [BikeReminder], bikes: [Bike]) async {
        await clear()
        #if DEBUG
        if Demo.isOn { return }
        #endif
        for alert in alerts(reminders, bikes: bikes) {
            let content = UNMutableNotificationContent()
            content.title = alert.title
            content.body = alert.body
            content.sound = .default
            let time = Calendar.current.dateComponents(
                [.year, .month, .day, .hour, .minute], from: alert.date)
            let trigger = UNCalendarNotificationTrigger(dateMatching: time, repeats: false)
            try? await UNUserNotificationCenter.current().add(
                UNNotificationRequest(identifier: alert.id, content: content, trigger: trigger))
        }
    }

    static func clear() async {
        let old = await UNUserNotificationCenter.current().pendingNotificationRequests()
            .map(\.identifier)
        UNUserNotificationCenter.current().removePendingNotificationRequests(
            withIdentifiers: old.filter { $0.hasPrefix(prefix) })
    }

    struct Alert: Equatable {
        let id: String
        let title: String
        let body: String
        let date: Date
    }

    /// iOS keeps at most 64 per app, so only the next ones are planned.
    static func alerts(
        _ reminders: [BikeReminder], bikes: [Bike], now: Date = .now
    ) -> [Alert] {
        let all = reminders.flatMap { reminder -> [Alert] in
            guard let bike = bikes.first(where: { $0.id == reminder.bikeId }) else { return [] }
            return [7, 0].compactMap { days in
                guard let date = reminder.date(daysBefore: days), date > now else { return nil }
                return Alert(
                    id: "\(prefix)\(bike.id)-\(reminder.kind.rawValue)-\(days)",
                    title: "\(reminder.kind.label) due \(days == 0 ? "today" : "in a week")",
                    body: "\(bike.make) \(bike.model)", date: date)
            }
        }
        return Array(all.sorted { $0.date < $1.date }.prefix(30))
    }
}

/// One bike, and when its service and papers are due.
struct BikeView: View {
    @Environment(Session.self) private var session
    let bike: Bike

    @State private var reminders: [BikeReminder]?
    @State private var editing: BikeReminder.Kind?
    @State private var error: (any Error)?

    var body: some View {
        GlassList {
            if let reminders {
                Section {
                    ForEach(BikeReminder.Kind.allCases) { kind in
                        let date = reminders.first { $0.bikeId == bike.id && $0.kind == kind }?.date()
                        Button { editing = kind } label: {
                            LabeledContent(
                                kind.label,
                                value: date?.formatted(date: .abbreviated, time: .omitted) ?? "Add")
                        }
                        .foregroundStyle(.primary)
                    }
                } header: {
                    Text("Due dates")
                } footer: {
                    Text("Your phone reminds you a week before, and on the day.")
                }
            }
        }
        .overlay { if reminders == nil, error == nil { ProgressView() } }
        .navigationTitle("\(bike.make) \(bike.model)")
        .sheet(item: $editing) { kind in
            let old = reminders?.first { $0.bikeId == bike.id && $0.kind == kind }
            ReminderForm(kind: kind, old: old?.date()) { date in
                try await session.api.remind(bike.id, kind, on: date)
                await load()
                if date != nil { await Notifications.ask() }
            }
        }
        .task { await load() }
        .errorAlert($error)
    }

    private func load() async {
        do {
            let new = try await session.api.reminders()
            reminders = new
            await ReminderAlerts.schedule(new, bikes: session.profile?.bikes ?? [])
        } catch {
            self.error = error
        }
    }
}

private struct ReminderForm: View {
    @Environment(\.dismiss) private var dismiss
    let kind: BikeReminder.Kind
    let old: Date?
    let save: (Date?) async throws -> Void
    @State private var date: Date

    init(kind: BikeReminder.Kind, old: Date?, save: @escaping (Date?) async throws -> Void) {
        self.kind = kind
        self.old = old
        self.save = save
        _date = State(initialValue: old ?? .now)
    }

    var body: some View {
        FormSheet(title: kind.label, canSave: true) {
            try await save(date)
        } fields: {
            DatePicker("Due on", selection: $date, displayedComponents: .date)
            if old != nil {
                AsyncButton(role: .destructive) {
                    try await save(nil)
                    dismiss()
                } label: {
                    Text("Remove reminder")
                }
            }
        }
    }
}
