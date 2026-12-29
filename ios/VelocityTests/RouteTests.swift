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
