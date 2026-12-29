import XCTest

/// The same for the community screens.
final class CommunityScreenTests: XCTestCase {
    @MainActor func testCommunity() {
        inBothModes { mode in
            let app = launch("rider", mode)
            app.tabBars.buttons["Community"].tap()
            let club = ride("Mumbai Coast Riders", in: app)
            XCTAssert(club.waitForExistence(timeout: 20))
            capture("14-community-\(mode)")
            club.tap()
            XCTAssert(app.buttons["Approve"].waitForExistence(timeout: 10))
            capture("15-club-\(mode)")
            scroll(to: ride("Kabir", in: app), in: app)
            ride("Kabir", in: app).tap()
            XCTAssert(app.buttons["Follow"].waitForExistence(timeout: 10))
            capture("16-rider-\(mode)")
        }
    }
}
