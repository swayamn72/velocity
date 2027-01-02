import Foundation
import Testing
import UIKit

@testable import Velocity

struct RideTests {
    /// Answers every request with `reply`, and remembers what was sent.
    private final class Recorder {
        var last: URLRequest?
        let reply: String

        init(reply: String) {
            self.reply = reply
        }

        var api: APIClient {
            APIClient(
                baseURL: URL(string: "https://test.invalid")!, tokens: MemoryTokenStore("saved")
            ) { request in
                let isLogin = request.url!.path == "/auth/refresh"
                if !isLogin { self.last = request }
                let body = isLogin
                    ? #"{"access_token": "a", "refresh_token": "b"}"# : self.reply
                let response = HTTPURLResponse(
                    url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil)!
                return (Data(body.utf8), response)
            }
        }

        func sent() throws -> NSDictionary {
            let body = try #require(last?.httpBody)
            return try #require(JSONSerialization.jsonObject(with: body) as? NSDictionary)
        }
    }

    private static let summary = """
        "id": "6F9619FF-8B86-4D01-B42D-00CF4FC964F3", "title": "Ride", "status": "scheduled",
        "visibility": "invite_only", "start_area": "Bandra", "end_area": null,
        "starts_at": "2027-01-10T00:30:00.123456Z", "max_riders": 5, "rider_count": 1,
        "host_id": "6F9619FF-8B86-4D01-B42D-00CF4FC964FF", "host_name": "Asha",
        "my_status": "approved"
        """
    private static let details = """
        {"start": {"lat": 19.05, "lng": 72.82, "name": "Hill Road", "area": "Bandra"},
         "end": {"lat": 18.75, "lng": 73.4, "name": "Cafe", "area": null},
         "invite_code": "K7M2QX9RTP", "request_count": 2, "members": []}
        """
    private let id = UUID()

    @Test func exactPlacesAreEmptyForPeopleOutside() async throws {
        let outside = Recorder(reply: "{\(Self.summary), \"details\": null}")
        #expect(try await outside.api.ride(id).details == nil)

        let inside = Recorder(reply: "{\(Self.summary), \"details\": \(Self.details)}")
        let ride = try await inside.api.ride(id)
        #expect(ride.details?.start.name == "Hill Road")
        #expect(ride.details?.requestCount == 2)
        #expect(ride.summary.visibility == .inviteOnly)
    }

    @Test func theNextPageStartsExactlyWhereTheLastOneEnded() async throws {
        let backend = Recorder(reply: """
            {"rides": [{\(Self.summary), "distance_km": 7}],
             "next": {"starts_at": "2027-01-10T00:30:00.123456Z", "id": "abc"}}
            """)
        let point = Point(lat: 19, lng: 72)
        let page = try await backend.api.findRides(near: point, radiusKm: 50, after: nil)
        #expect(page.rides.first?.distanceKm == 7)
        #expect(try backend.sent()["after"] == nil)

        _ = try await backend.api.findRides(near: point, radiusKm: 50, after: page.next)
        let after = try #require(try backend.sent()["after"] as? NSDictionary)
        #expect(after == ["starts_at": "2027-01-10T00:30:00.123456Z", "id": "abc"])
    }

    @Test func editingSendsOnlyWhatChanged() async throws {
        let backend = Recorder(reply: "{\(Self.summary), \"details\": \(Self.details)}")
        let api = backend.api
        let ride = try await api.ride(id)
        let old = RideDraft(ride: ride.summary, details: try #require(ride.details))
        var new = old
        new.maxRiders = 8
        new.visibility = .everyone
        _ = try await api.edit(id, new.changes(from: old))
        #expect(try backend.sent() == ["max_riders": 8, "visibility": "public"])
        #expect(backend.last?.httpMethod == "PATCH")
    }

    @Test func theSearchSendsWhatSuitsTheRider() async throws {
        let backend = Recorder(reply: #"{"rides": [], "next": null}"#)
        let match = RideMatch(pace: .steady, experience: .intermediate, bikeId: id)
        _ = try await backend.api.findRides(
            near: Point(lat: 19, lng: 72), radiusKm: 50, match: match, engineCc: 373, after: nil)
        #expect(try backend.sent() == [
            "lat": 19, "lng": 72, "radius_km": 50, "pace": "steady", "experience": "some",
            "engine_cc": 373,
        ])

        let defaults = try #require(UserDefaults(suiteName: "theSearchSendsWhatSuitsTheRider"))
        match.save(to: defaults)
        #expect(RideMatch.load(from: defaults) == match)
        defaults.removePersistentDomain(forName: "theSearchSendsWhatSuitsTheRider")
    }

    @Test func aNewRideSendsEverything() async throws {
        let backend = Recorder(reply: "{\(Self.summary), \"details\": \(Self.details)}")
        var draft = RideDraft()
        #expect(!draft.isComplete)
        draft.title = "Coffee run"
        draft.start = Place(lat: 19.05, lng: 72.82, name: "Hill Road", area: "Bandra")
        draft.end = Place(lat: 18.75, lng: 73.4, name: "Cafe", area: nil)
        draft.startsAt = Date(timeIntervalSince1970: 1_799_541_000)
        #expect(draft.isComplete)
        _ = try await backend.api.create(draft)
        #expect(try backend.sent() == [
            "title": "Coffee run",
            "start": ["lat": 19.05, "lng": 72.82, "name": "Hill Road", "area": "Bandra"],
            "end": ["lat": 18.75, "lng": 73.4, "name": "Cafe"],
            "stops": [], "starts_at": "2027-01-10T00:30:00Z", "max_riders": 10,
            "visibility": "invite_only", "pace": "relaxed", "experience": "anyone",
            "min_engine_cc": 0,
        ])
    }

    @Test func aRideWithoutANameIsNamedAfterTheRoughPlace() {
        var draft = RideDraft()
        draft.end = Place(lat: 18.75, lng: 73.4, name: "Tiger Point Cafe", area: "Lonavala")
        #expect(draft.asNewRide.title == "Lonavala")
        draft.end?.area = nil
        #expect(draft.asNewRide.title?.contains("Tiger") == false, "strangers may see the name")
        draft.title = "Coffee run"
        #expect(draft.asNewRide.title == "Coffee run")
    }

    @Test func theTimeStaysOnItsDayAndInTheFuture() throws {
        let calendar = Calendar.current
        func time(_ day: Int, _ hour: Int, _ minute: Int = 0) throws -> Date {
            try #require(
                calendar.date(
                    from: DateComponents(year: 2027, month: 3, day: day, hour: hour, minute: minute)))
        }
        let now = try time(10, 9, 5)
        var draft = RideDraft()
        draft.startsAt = try time(12, 6)
        draft.moveDay(to: try time(14, 0), now: now)
        #expect(try draft.startsAt == time(14, 6))
        draft.moveDay(to: try time(10, 0), now: now)
        #expect(try draft.startsAt == time(10, 9, 15), "6:00 has passed today")
        draft.moveTime(to: try time(1, 7, 0), now: now)
        #expect(try draft.startsAt == time(10, 9, 15), "7:00 has passed too")
        draft.moveTime(to: try time(1, 9, 40), now: now)
        #expect(try draft.startsAt == time(10, 9, 40))
        draft.startsAt = try time(11, 23, 45)
        draft.moveTime(to: try time(1, 5, 30), now: now)
        #expect(try draft.startsAt == time(11, 5, 30))
    }

    @Test func datesAreWrittenTheWayRidersSayThem() {
        // At noon, so that a change to summer time doesn't matter.
        let now = Calendar.current.startOfDay(for: .now).addingTimeInterval(12 * 60 * 60)
        func date(_ days: Double) -> String {
            now.addingTimeInterval(days * 24 * 60 * 60).asRideDate(now: now)
        }
        #expect(date(0).hasPrefix("Today, "))
        #expect(date(1).hasPrefix("Tomorrow, "))
        #expect(date(4).hasSuffix(", in 4 days"))
        #expect(date(-1) == "Yesterday")
    }

    @Test func theNextRideIsTheLiveOneOrTheSoonest() {
        func ride(_ hours: Double, _ status: RideStatus, _ mine: MemberStatus) -> RideSummary {
            RideSummary(
                id: UUID(), title: "Ride", status: status, visibility: .everyone, startArea: nil,
                endArea: nil, startsAt: .now.addingTimeInterval(hours * 3600), maxRiders: 5,
                riderCount: 2, hostId: UUID(), hostName: nil, myStatus: mine)
        }
        let late = ride(48, .scheduled, .approved)
        let soon = ride(5, .scheduled, .approved)
        let asked = ride(1, .scheduled, .requested)
        let live = ride(-1, .live, .approved)
        #expect(HomeView.upcoming(of: [late, soon, asked]) == [soon, late])
        #expect(HomeView.upcoming(of: [late, soon, live]).first == live)
        #expect(HomeView.upcoming(of: [asked, ride(-5, .ended, .approved)]).isEmpty)
    }

    @Test func theJoinFormSendsOnlyWhatTheHostAsks() async throws {
        let backend = Recorder(reply: "{\(Self.summary), \"details\": null}")
        var draft = RideDraft()
        #expect(draft.joinForm.label == "Nothing")
        draft.joinForm.phone = true
        draft.joinForm[question: 2] = " Where will you meet us? "
        #expect(draft.joinForm.label == "Phone, 1 question")
        _ = try await backend.api.edit(id, draft.changes(from: RideDraft()))
        let sent = try #require(try backend.sent()["join_form"] as? NSDictionary)
        #expect(sent == [
            "phone": true, "licence": false, "questions": ["Where will you meet us?"],
        ])

        let form = draft.joinForm.cleaned
        var answers = JoinAnswers(for: form, phone: "+91 ")
        #expect(!answers.isComplete(for: form))
        answers.phone = "+91 98765-43210"
        #expect(!answers.isComplete(for: form))
        answers.questions[0].answer = "Panvel"
        #expect(answers.isComplete(for: form))
        var twice = answers
        twice.phone = "+91 98765432109876543210"
        #expect(!twice.isComplete(for: form))
        _ = try await backend.api.askToJoin(
            id, code: nil, bikeId: nil, answers: answers.forBackend)
        let answered = try #require(try backend.sent()["answers"] as? NSDictionary)
        #expect(answered == [
            "phone": "+919876543210", "has_licence": false,
            "questions": [["question": "Where will you meet us?", "answer": "Panvel"]],
        ])
        #expect(!JoinAnswers(for: JoinForm(licence: true), phone: "")
            .isComplete(for: JoinForm(licence: true)))
    }

    @Test func usernamesAreShortAndSimple() {
        for good in ["asha", "kabir_390", "a_1"] { #expect(EditProfileForm.isUsername(good)) }
        for bad in ["ab", "with space", "Asha", "énorme", String(repeating: "a", count: 21)] {
            #expect(!EditProfileForm.isUsername(bad))
        }
    }

    @Test func aLikeCountsAtOnce() {
        let post = Post(
            id: id, authorId: id, authorName: nil, text: "Hi", photoId: nil, rideTitle: nil,
            rideDistanceM: nil, likes: 3, comments: 0, iLike: false, createdAt: .now)
        #expect(post.withLike(true).likes == 4)
        #expect(post.withLike(true).withLike(true).likes == 4)
        #expect(post.withLike(true).withLike(false) == post)
    }

    @Test func searchingForOneLetterFindsNobody() async throws {
        let backend = Recorder(reply: "[]")
        #expect(try await backend.api.findRiders("@k").isEmpty)
        #expect(backend.last == nil)
        _ = try await backend.api.findRiders(" @kabir ")
        #expect(try backend.sent() == ["text": "@kabir"])
    }

    @Test func postsAskForTheNextPage() async throws {
        let backend = Recorder(reply: "[]")
        _ = try await backend.api.posts(following: true, before: id)
        let url = try #require(backend.last?.url)
        #expect(url.path == "/posts")
        #expect(url.query == "following=true&before=\(id)")
    }

    @Test func photosAreMadeSmallAndSentAsTheyAre() async throws {
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let big = UIGraphicsImageRenderer(size: CGSize(width: 3000, height: 2000), format: format)
            .image { $0.fill(CGRect(x: 0, y: 0, width: 1500, height: 2000)) }
        let original = try #require(big.pngData())
        let small = try #require(JPEG.shrink(original))
        let size = try #require(UIImage(data: small)).size
        #expect(size == CGSize(width: 1600, height: 1067))
        #expect(small.starts(with: [0xff, 0xd8]))
        #expect(JPEG.shrink(Data("not a photo".utf8)) == nil)

        let backend = Recorder(reply: "{\"id\": \"\(id)\"}")
        #expect(try await backend.api.upload(JPEG(data: small)) == id)
        #expect(backend.last?.httpBody == small)
        #expect(backend.last?.value(forHTTPHeaderField: "Content-Type") == "image/jpeg")
    }

    @Test func hostDecisionsMatchWhatTheBackendExpects() async throws {
        let backend = Recorder(reply: "{\(Self.summary), \"details\": null}")
        _ = try await backend.api.setStatus(.approved, of: id, in: id)
        #expect(try backend.sent() == ["status": "approved"])
        _ = try await backend.api.setRole(.sweep, of: id, in: id)
        #expect(try backend.sent() == ["role": "sweep"])
    }

    @Test func theDurationIsFromTheRealStartToTheEnd() async throws {
        let times = """
            "started_at": "2027-01-10T01:00:00.5Z", "ended_at": "2027-01-10T03:15:00.5Z"
            """
        let backend = Recorder(reply: "{\(Self.summary), \(times), \"details\": null}")
        let ride = try await backend.api.ride(id)
        #expect(ride.summary.duration == 2.25 * 3600)
        let planned = Recorder(reply: "{\(Self.summary), \"details\": null}")
        #expect(try await planned.api.ride(id).summary.duration == nil)
    }

    @Test func aClubRideNamesItsClub() async throws {
        let backend = Recorder(reply: "{\(Self.summary), \"details\": null}")
        var draft = RideDraft()
        draft.clubId = id
        _ = try await backend.api.create(draft)
        #expect(try backend.sent()["club_id"] as? String == id.uuidString)
    }

    @Test func inviteCodesAreForgiving() {
        #expect(InviteCode(" k7m2q-x9rtp ")?.text == "K7M2QX9RTP")
        #expect(InviteCode("short") == nil)
        #expect(InviteCode("../me/ride") == nil)
    }
}
