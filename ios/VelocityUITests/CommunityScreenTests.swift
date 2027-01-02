import XCTest

/// The same for the Crew tab.
final class CommunityScreenTests: XCTestCase {
    @MainActor func testClubs() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("Crew", in: app)
            tap("Clubs", in: app)
            waitFor("Mumbai Coast Riders", in: app)
            capture("14-clubs-\(mode)")
            tap("Mumbai Coast Riders", in: app)
            waitFor("Approve", in: app)
            capture("15-club-\(mode)")
            tap("Kabir", in: app)
            tap("View profile", in: app)
            waitFor("@kabir_390", in: app)
            capture("16-rider-\(mode)")
        }
    }

    @MainActor func testInvitations() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("1 invitation", in: app)
            tap("Kabir invites you", in: app)
            waitFor("Join ride", in: app)
            waitForMap()
            capture("37-invited-\(mode)")
            tap("Join ride", in: app)
            tap("Not decided", in: app)
            XCTAssert(app.buttons["Join ride"].waitForNonExistence(timeout: 10))
            tap("Back", in: app)

            tap("Upcoming", in: app)
            tap("Lonavala", in: app)
            tap("Invite riders", in: app)
            waitFor("Invite Rohan", in: app)
            XCTAssertFalse(app.buttons["Invite Zoya"].exists, "is already invited")
            capture("38-invite-riders-\(mode)")
            tap("Close", in: app)
            tap("Back", in: app)

            tap("Crew", in: app)
            tap("Friends", in: app)
            waitFor("@rohan", in: app)
            capture("39-friends-\(mode)")
        }
    }

    @MainActor func testPosts() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("Crew", in: app)
            waitFor("Like, 42 likes", in: app)
            Thread.sleep(forTimeInterval: 1)
            capture("34-crew-\(mode)")
            tap("Like, 42 likes", in: app)
            waitFor("Unlike, 43 likes", in: app)
            tap("Comments, 2", in: app)
            waitFor("That last bend, though!", in: app)
            capture("36-comments-\(mode)")
            tap("Back", in: app)

            tap("New post", in: app)
            let post = app.buttons["Post"]
            XCTAssert(post.waitForExistence(timeout: 10))
            XCTAssertFalse(post.isEnabled)
            field("How was the ride?", in: app).tap()
            app.typeText("Chai at Khopoli")
            capture("35-new-post-\(mode)")
            waitUntilEnabled(post)
            post.tap()
            XCTAssert(post.waitForNonExistence(timeout: 10))
        }
    }
}
