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
