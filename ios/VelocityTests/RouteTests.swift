import CoreImage
import Foundation
import Testing

@testable import Velocity

struct RouteTests {
    /// Straight north for about 11 km, with a point every 1.1 km.
    private let north = (0...10).map { Point(lat: 19 + Double($0) * 0.01, lng: 72.8) }

    @Test func progressIsMeasuredAlongTheRoad() throws {
        let track = try #require(RouteTrack(line: north, seconds: 1000))
        #expect(abs(track.meters - 11_119) < 20)
        let half = try #require(track.progress(of: Point(lat: 19.05, lng: 72.801)))
        #expect(abs(half - track.meters / 2) < 20)
        #expect(abs(track.secondsLeft(from: half) - 500) < 2)
        #expect(track.secondsLeft(from: track.meters + 50) == 0)
        #expect(track.progress(of: Point(lat: 19.05, lng: 72.84)) == nil, "4 km off the road")
        #expect(track.progress(of: Point(lat: 19.05, lng: 72.82)) != nil, "a parallel road")
        #expect(RouteTrack(line: [north[0]], seconds: 10) == nil)
        #expect(RouteTrack(line: [north[0], north[0]], seconds: 10) == nil)
    }

    @Test func aRoadThereAndBackIsFollowedInOrder() throws {
        let track = try #require(RouteTrack(line: north + north.reversed().dropFirst(), seconds: 2000))
        let there = [0.0, 0.03, 0.06, 0.09]
        var last: Double?
        var seen: [Double] = []
        for step in there + there.reversed() {
            last = track.progress(of: Point(lat: 19 + step, lng: 72.8), after: last)
            seen.append(try #require(last))
        }
        #expect(seen == seen.sorted())
        #expect(seen[0] < 1)
        #expect(abs(seen[7] - track.meters) < 1)
    }

    @Test func theRoadIsReadFromItsShortForm() {
        // The example in Google's description of the format.
        let points = Route.points(in: "_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        #expect(points == [
            Point(lat: 38.5, lng: -120.2), Point(lat: 40.7, lng: -120.95),
            Point(lat: 43.252, lng: -126.453),
        ])
        #expect(Route.points(in: "").isEmpty)
        #expect(Route.points(in: "not a line ✗").count < 10, "it must not crash")
    }

    /// North for 11 km, with a stop halfway and a turn 2.2 km after the start.
    private var guide: Guide? {
        let route = Route(
            line: north, meters: 11_119, seconds: 1000,
            legs: [
                .init(meters: 5560, seconds: 500, endsAt: 5),
                .init(meters: 5559, seconds: 500, endsAt: 10),
            ],
            turns: [
                .init(at: 0, kind: "start", text: "Go north.", road: nil, exit: nil),
                .init(at: 2, kind: "left", text: "Turn left onto Hill Road.", road: nil, exit: nil),
            ])
        return Guide(route: route, names: ["Chai", "Lonavala"])
    }

    @Test func turnsAreSaidBeforeTheyComeAndOnlyOnce() throws {
        var guide = try #require(self.guide)
        #expect(guide.stopsLeft == 2)
        let far = guide.moved(to: north[0])
        #expect(far == nil, "the turn is still far away")
        #expect(guide.step?.kind == "left")
        #expect(abs((guide.metersToStep ?? 0) - 2224) < 5)

        let near = Point(lat: 19.0155, lng: 72.8)
        let said = [near, near, Point(lat: 19.0195, lng: 72.8)].map { guide.moved(to: $0) }
        #expect(said == [
            "In 500 metres. Turn left onto Hill Road.", nil, "Turn left onto Hill Road.",
        ])
        _ = guide.moved(to: Point(lat: 19.022, lng: 72.8))
        #expect(guide.step?.text == "Stop at Chai.")
        #expect(guide.stop?.name == "Chai")
        #expect(abs((guide.secondsToStop ?? 0) - 280) < 3)
        #expect(!guide.isOffRoad)
    }

    @Test func theGuideKnowsTheStopsAndWrongTurns() throws {
        var guide = try #require(self.guide)
        _ = guide.moved(to: Point(lat: 19.06, lng: 72.8))
        #expect(guide.stop?.name == "Lonavala")
        #expect(guide.stop?.isLast == true)
        #expect(guide.stopsLeft == 1)
        let said = guide.moved(to: Point(lat: 19.07, lng: 72.803))
        #expect(said == nil)
        #expect(guide.isOffRoad, "300 metres from the road")
    }

    @Test func theWayInGoogleMapsGoesThroughTheStops() throws {
        #expect(GoogleMaps.way(through: []) == nil)
        let link = try #require(GoogleMaps.way(through: Array(north.prefix(3))))
        let items = try #require(URLComponents(url: link, resolvingAgainstBaseURL: false)?.queryItems)
        #expect(items.first { $0.name == "destination" }?.value == "19.02,72.8")
        #expect(items.first { $0.name == "waypoints" }?.value == "19.0,72.8|19.01,72.8")
        // Google allows nine places on the way.
        let many = try #require(GoogleMaps.way(through: north + north))
        let query = try #require(URLComponents(url: many, resolvingAgainstBaseURL: false)?.queryItems)
        #expect(query.first { $0.name == "waypoints" }?.value?.split(separator: "|").count == 9)
    }

    @Test func theGapSaysWhoIsInFront() {
        #expect(Gap(mine: 100, theirs: 900, straight: 700) == .ahead(800))
        #expect(Gap(mine: 900, theirs: 100, straight: 700) == .behind(800))
        #expect(Gap(mine: nil, theirs: 100, straight: 700) == .away(700))
        #expect(Gap(mine: 100, theirs: 120, straight: 20) == .together)
    }

    @Test func onlyOurOwnQRCodesAreAccepted() throws {
        let code = try #require(InviteCode("K7M2QX9RTP"))
        #expect(InviteCode(link: code.link) == code)
        for text in [
            "https://join/K7M2QX9RTP", "velocity://ride/K7M2QX9RTP", "velocity://join/short",
            "velocity://join", "velocity://join/K7M2QX9RTP/more",
        ] {
            #expect(InviteCode(link: try #require(URL(string: text))) == nil, "\(text)")
        }
    }

    @Test func theQRPictureCanBeRead() throws {
        let code = try #require(InviteCode("K7M2QX9RTP"))
        let picture = try #require(code.picture?.cgImage)
        let detector = try #require(CIDetector(ofType: CIDetectorTypeQRCode, context: nil))
        let edge = CIImage(color: .white).cropped(to: CGRect(x: -50, y: -50, width: 700, height: 700))
        let found = detector.features(in: CIImage(cgImage: picture).composited(over: edge))
        #expect(found.compactMap { ($0 as? CIQRCodeFeature)?.messageString } == [code.link.absoluteString])
    }

    @Test func onlyRidesIAmInGetReminders() {
        let now = Date.now
        func ride(_ hours: Double, _ status: RideStatus, _ mine: MemberStatus) -> RideSummary {
            RideSummary(
                id: UUID(), title: "Coast", status: status, visibility: .everyone, startArea: nil,
                endArea: nil, startsAt: now.addingTimeInterval(hours * 3600), maxRiders: 5,
                riderCount: 2, hostId: UUID(), hostName: nil, myStatus: mine)
        }
        let far = ride(48, .scheduled, .approved)
        let soon = ride(5, .scheduled, .approved)
        let plan = RideReminders.plan(
            for: [
                far, soon, ride(48, .scheduled, .requested), ride(48, .cancelled, .approved),
                ride(0.5, .scheduled, .approved),
            ], now: now)
        #expect(plan.map(\.ride) == [soon.id, far.id, far.id])
        #expect(plan.map(\.title) == ["Ride in one hour", "Ride tomorrow", "Ride in one hour"])
        #expect(plan[1].date == far.startsAt.addingTimeInterval(-24 * 3600))
        let many = (0..<50).map { _ in ride(72, .scheduled, .approved) }
        #expect(RideReminders.plan(for: many, now: now).count == 30)
    }
}
