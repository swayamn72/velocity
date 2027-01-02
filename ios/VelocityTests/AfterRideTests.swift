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

    /// The same number as in the test of the Android app.
    @Test func iPhoneAndAndroidChooseTheSamePicture() throws {
        let rider = try #require(UUID(uuidString: "6F9619FF-8B86-4D01-B42D-00CF4FC964FF"))
        #expect(rider.picture(of: 6) == 1)
    }

    @Test func theBalanceIsWhatOthersOweThisRider() throws {
        let rider = UUID()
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

    @Test func nearbyPlacesCanBeCalled() throws {
        func place(_ phone: String) throws -> NearbyPlace {
            let json = """
                {"lat": 19, "lng": 72, "name": "Pump", "address": null, "phone": \(phone),
                 "opening_hours": null, "distance_m": 610.5}
                """
            return try APIClient.decoder.decode(NearbyPlace.self, from: Data(json.utf8))
        }
        let pump = try place(#""+91 98765-43210""#)
        #expect(pump.distanceM == 610.5)
        #expect(pump.callLink?.absoluteString == "tel:+919876543210")
        #expect(try place(#""none""#).callLink == nil)
        #expect(try place("null").callLink == nil)
    }

    @Test func everythingTheDesignNeedsIsInTheApp() throws {
        for icon in Icon.allCases {
            #expect(UIImage(named: "icons/\(icon.rawValue)") != nil, "\(icon.rawValue)")
        }
        for font in ["Regular", "Medium", "SemiBold", "Bold"] {
            #expect(UIFont(name: "HankenGrotesk-\(font)", size: 20) != nil, "\(font)")
        }
        let pictures =
            ["pine", "ghat", "coast", "tea", "fort", "bridge", "falls", "rider", "night"]
            .map { "ride-\($0)" }
            + ["group", "chai", "camp", "city"].map { "club-\($0)" }
            + (0..<3).map { "bike-\($0)" } + (0..<6).map { "helmet-\($0)" }
        for picture in pictures { #expect(UIImage(named: picture) != nil, "\(picture)") }
        for map in ["map-dark", "map-light"] {
            let file = try #require(Bundle.main.url(forResource: map, withExtension: "json"))
            let style = try JSONSerialization.jsonObject(with: Data(contentsOf: file))
            let sources = try #require((style as? NSDictionary)?["sources"] as? NSDictionary)
            #expect(sources["route"] != nil, "the road of the ride is drawn into this")
        }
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
