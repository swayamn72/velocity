import XCTest

/// The same for the riding screen.
final class LiveScreenTests: XCTestCase {
    @MainActor private func openMap(_ demo: String, _ mode: String) -> XCUIApplication {
        let app = launch(demo, mode)
        tap("Open ride", in: app)
        tap("Open live map", in: app)
        waitFor("Turn left", in: app)
        return app
    }

    @MainActor func testRiding() {
        inBothModes { mode in
            let app = openMap("live", mode)
            waitFor("Meera is", in: app)
            waitForMap()
            capture("11-live-\(mode)")

            app.buttons["riders"].tap()
            waitFor("ahead of you", in: app)
            capture("27-riders-\(mode)")
            tap("Close", in: app)

            tap("Walkie-talkie", in: app)
            let talk = app.buttons["Hold to talk"]
            XCTAssert(talk.waitForExistence(timeout: 10))
            capture("29-walkie-\(mode)")
            // A short tap keeps the microphone on, and the next one turns it off.
            talk.tap()
            let talking = app.buttons["You're talking"]
            let isTalking = talking.waitForExistence(timeout: 10)
            if !isTalking { capture("0-not-talking") }
            XCTAssert(isTalking)
            capture("30-talking-\(mode)")
            talking.tap()
            XCTAssert(talk.waitForExistence(timeout: 10))
            tap("Turn off walkie-talkie", in: app)

            tap("More", in: app)
            waitFor("End the ride", in: app)
            capture("50-live-more-\(mode)")
            tap("Back to the map", in: app)
        }
    }

    @MainActor func testHelp() {
        inBothModes { mode in
            let app = openMap("help", mode)
            waitFor("Meera needs help", in: app)
            waitForMap()
            capture("51-someone-needs-help-\(mode)")
            tap("Contacts", in: app)
            waitFor("Father", in: app)
            tap("Close", in: app)

            app.buttons["Help"].tap()
            waitFor("Send help", in: app)
            capture("12-help-\(mode)")
            tap("Send help", in: app)
            waitFor("Help is asked for", in: app)
            waitForMap()
            capture("25-help-asked-\(mode)")
            tap("I'm OK now", in: app)
            waitFor("Turn left", in: app)
        }
    }
}
