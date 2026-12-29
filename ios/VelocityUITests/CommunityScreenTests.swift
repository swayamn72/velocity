import XCTest

/// The same for the community screens.
final class CommunityScreenTests: XCTestCase {
    @MainActor func testCommunity() {
        inBothModes { mode in
            let app = launch("rider", mode)
            app.tabBars.buttons["Community"].tap()
            app.buttons["Clubs"].tap()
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

    @MainActor func testFindingAndInvitingRiders() {
        inBothModes { mode in
            let app = launch("rider", mode)
            let invitation = ride("Breakfast at Karjat", in: app)
            XCTAssert(app.navigationBars["Hi, Asha"].waitForExistence(timeout: 20))
            scroll(to: invitation, in: app)
            invitation.tap()
            XCTAssert(app.staticTexts["Kabir invites you to this ride."].waitForExistence(timeout: 10))
            scroll(to: app.buttons["Join ride"], in: app)
            capture("37-invited-\(mode)")
            app.buttons["Join ride"].tap()
            XCTAssert(app.buttons["Leave ride"].waitForExistence(timeout: 10))
            app.navigationBars.buttons.firstMatch.tap()

            let mine = ride("Sunday coffee run", in: app)
            XCTAssert(mine.waitForExistence(timeout: 10))
            for _ in 0..<3 where !mine.isHittable { app.swipeDown() }
            mine.tap()
            XCTAssert(app.buttons["Start ride"].waitForExistence(timeout: 10))
            scroll(to: app.buttons["Invite riders"], in: app)
            app.buttons["Invite riders"].tap()
            XCTAssert(app.buttons["Invite Rohan"].waitForExistence(timeout: 10))
            XCTAssertFalse(app.buttons["Invite Zoya"].exists, "is already invited")
            capture("38-invite-riders-\(mode)")

            app.tabBars.buttons["Community"].tap()
            XCTAssert(app.buttons["Riders"].waitForExistence(timeout: 10))
            app.buttons["Riders"].tap()
            XCTAssert(ride("@rohan", in: app).waitForExistence(timeout: 10))
            capture("39-riders-\(mode)")
        }
    }

    @MainActor func testPosts() {
        inBothModes { mode in
            let app = launch("rider", mode)
            app.tabBars.buttons["Community"].tap()
            let like = app.buttons["Like, 42 likes"]
            XCTAssert(like.waitForExistence(timeout: 20))
            _ = app.staticTexts["never there"].waitForExistence(timeout: 1)
            capture("34-posts-\(mode)")
            like.tap()
            XCTAssert(app.buttons["Unlike, 43 likes"].waitForExistence(timeout: 5))

            app.buttons["New post"].tap()
            let post = app.buttons["Post"]
            XCTAssert(post.waitForExistence(timeout: 10))
            XCTAssertFalse(post.isEnabled)
            app.descendants(matching: .any)
                .matching(NSPredicate(format: "placeholderValue == 'How was the ride?'"))
                .firstMatch.tap()
            app.typeText("Chai at Khopoli")
            capture("35-new-post-\(mode)")
            waitUntilEnabled(post)
            post.tap()
            XCTAssert(app.staticTexts["Chai at Khopoli"].waitForExistence(timeout: 10))

            app.descendants(matching: .any)["Comments, 0"].firstMatch.tap()
            XCTAssert(app.staticTexts["That last bend, though!"].waitForExistence(timeout: 10))
            capture("36-comments-\(mode)")
        }
    }
}
