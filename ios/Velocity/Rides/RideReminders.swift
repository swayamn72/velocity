import UserNotifications

/// Tells riders that a ride is coming. The phone makes these alerts itself, from the rides it
/// saw last, so they also work without internet.
enum RideReminders {
    struct Reminder: Equatable {
        let id: String
        let ride: UUID
        let title: String
        let text: String
        let date: Date
    }

    static let settingKey = "rideReminders"
    /// Riders can turn them off. They are on at first.
    private static var isOn: Bool {
        UserDefaults.standard.object(forKey: settingKey) as? Bool ?? true
    }

    private static let prefix = "ride-reminder-"

    /// One a day before and one an hour before, for the next rides the rider is in.
    static func plan(for rides: [RideSummary], now: Date = .now) -> [Reminder] {
        rides
            .filter { $0.status == .scheduled && $0.myStatus == .approved && $0.startsAt > now }
            .sorted { $0.startsAt < $1.startsAt }
            // iOS keeps at most 64 alerts for an app, and the bikes need some too.
            .prefix(15)
            .flatMap { ride in
                let time = ride.startsAt.formatted(.dateTime.weekday(.wide).hour().minute())
                return [("day", 24 * 3600.0, "Ride tomorrow"), ("hour", 3600.0, "Ride in one hour")]
                    .map { name, before, title in
                        Reminder(
                            id: "\(prefix)\(ride.id)-\(name)", ride: ride.id, title: title,
                            text: "\(ride.title), \(time)",
                            date: ride.startsAt.addingTimeInterval(-before))
                    }
            }
            .filter { $0.date > now }
    }

    /// Replaces the old ones, so changed and cancelled rides are right again.
    static func schedule(_ rides: [RideSummary]) async {
        #if DEBUG
        if Demo.isOn { return }
        #endif
        await clear()
        guard isOn else { return }
        let center = UNUserNotificationCenter.current()
        for reminder in plan(for: rides) {
            let content = UNMutableNotificationContent()
            content.title = reminder.title
            content.body = reminder.text
            content.sound = .default
            // Tapping it opens the ride, like a notification from the backend.
            content.userInfo = ["ride_id": reminder.ride.uuidString]
            let parts = Calendar.current.dateComponents(
                [.year, .month, .day, .hour, .minute, .second], from: reminder.date)
            let trigger = UNCalendarNotificationTrigger(dateMatching: parts, repeats: false)
            try? await center.add(
                UNNotificationRequest(identifier: reminder.id, content: content, trigger: trigger))
        }
    }

    static func clear() async {
        let center = UNUserNotificationCenter.current()
        let ids = await center.pendingNotificationRequests().map(\.identifier)
        center.removePendingNotificationRequests(
            withIdentifiers: ids.filter { $0.hasPrefix(prefix) })
    }
}
