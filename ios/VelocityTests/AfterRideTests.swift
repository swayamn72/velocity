import Foundation
import Testing

@testable import Velocity

struct AfterRideTests {
    @Test func amountsBecomeExactPaise() {
        #expect(Rupees.paise(from: "250") == 25_000)
        #expect(Rupees.paise(from: "1,249.5") == 124_950)
        #expect(Rupees.paise(from: "0.29") == 29)
        for wrong in ["", "0", "abc", "-5", "1.234", "1.2.3", "9999999"] {
            #expect(Rupees.paise(from: wrong) == nil, "\(wrong)")
        }
    }

    private let bike = Bike(id: UUID(), make: "KTM", model: "390 Duke", engineCc: 373)

    @Test func remindersComeAWeekBeforeAndOnTheDay() throws {
        let due = BikeReminder(bikeId: bike.id, kind: .insurance, dueOn: "2027-03-10")
        let start = try #require(due.date(daysBefore: 30))
        let alerts = ReminderAlerts.alerts([due], bikes: [bike], now: start)
        #expect(alerts.map(\.title) == ["Insurance due in a week", "Insurance due today"])
        #expect(alerts.map(\.date) == [due.date(daysBefore: 7), due.date()])
        // In the last week only the second is left, and afterwards none.
        let lastWeek = try #require(due.date(daysBefore: 3))
        #expect(ReminderAlerts.alerts([due], bikes: [bike], now: lastWeek).count == 1)
        let after = try #require(due.date(daysBefore: -1))
        #expect(ReminderAlerts.alerts([due], bikes: [bike], now: after).isEmpty)
        #expect(ReminderAlerts.alerts([due], bikes: [], now: start).isEmpty)
    }

    @Test func aDueDateStaysTheSameDay() throws {
        var calendar = Calendar(identifier: .buddhist)
        for zone in ["Asia/Kolkata", "America/Los_Angeles", "Pacific/Auckland"] {
            calendar.timeZone = try #require(TimeZone(identifier: zone))
            let due = BikeReminder(bikeId: bike.id, kind: .service, dueOn: "2027-03-01")
            let date = try #require(due.date(calendar: calendar))
            #expect(BikeReminder.text(date, calendar: calendar) == "2027-03-01")
        }
    }

    @Test func aBadgeIsEarnedAtItsGoal() {
        #expect(Badge(kind: "rides", goal: 10, progress: 10).isEarned)
        #expect(!Badge(kind: "rides", goal: 10, progress: 9).isEarned)
        #expect(Badge(kind: "something new", goal: 1, progress: 0).title == nil)
    }
}
