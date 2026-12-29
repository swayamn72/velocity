import Foundation
import Testing
import UIKit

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

    @Test func aRiderAlwaysHasTheSameHelmet() throws {
        let rider = try #require(UUID(uuidString: "6F9619FF-8B86-4D01-B42D-00CF4FC964E1"))
        #expect(Helmet.number(for: rider) == Helmet.number(for: rider))
        #expect((0..<50).allSatisfy { _ in (0..<6).contains(Helmet.number(for: UUID())) })
        for number in 0..<6 { #expect(UIImage(named: "helmet-\(number)") != nil) }
        for hour in [2, 5, 12, 22] {
            #expect(UIImage(named: Scenery.name(id: rider, hour: hour)) != nil)
        }
        #expect(UIFont(name: "Doto-Black", size: 20) != nil)
        let costs = Costs(
            total: 900, expenses: [],
            payments: [.init(from: rider, fromName: nil, to: UUID(), toName: nil, amount: 300)])
        #expect(costs.balance(of: rider) == -300)
        #expect(costs.balance(of: costs.payments[0].to) == 300)
    }

    @Test func theRecapHasNoSpeed() throws {
        let json = """
            {"id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F5", "title": "Lavasa loop",
             "status": "ended", "visibility": "public", "starts_at": "2026-12-20T01:00:00Z",
             "started_at": "2026-12-20T01:00:00Z", "ended_at": "2026-12-20T03:00:00Z",
             "max_riders": 12, "rider_count": 4,
             "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964E1"}
            """
        let ride = try APIClient.decoder.decode(RideSummary.self, from: Data(json.utf8))
        let card = RecapCard(ride: ride, myDistance: 80_000, photo: nil)
        #expect(card.facts.map(\.label) == ["Distance", "Time", "Riders"])
        #expect(ride.requirements == nil)
    }

    @Test func nearbyPlacesAreSortedAndCallable() {
        let place = Place(lat: 0, lng: 0, name: "Pump", area: nil)
        let places = [9_000, 60_000, 200].map {
            NearbyPlace(place: place, meters: Double($0), phone: nil)
        }
        #expect(NearbySearch.closest(places).map(\.meters) == [200, 9_000])
        #expect(NearbyView.callLink("+91 98765-43210")?.absoluteString == "tel:+919876543210")
        #expect(NearbyView.callLink("none") == nil)
    }

    @Test func theLevelBarFillsWithinALevel() throws {
        let level = Level(level: 3, xp: 435, fromXp: 300, nextXp: 600, lastRide: nil)
        #expect(level.progress == 0.45)
        #expect(level.name == "Weekend rider")
    }

    @Test func aBadgeIsEarnedAtItsGoal() {
        #expect(Badge(kind: "rides", goal: 10, progress: 10).isEarned)
        #expect(!Badge(kind: "rides", goal: 10, progress: 9).isEarned)
        #expect(Badge(kind: "something new", goal: 1, progress: 0).title == nil)
    }
}
