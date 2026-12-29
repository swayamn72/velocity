import XCTest

/// The same for the live map.
final class LiveScreenTests: XCTestCase {
    @MainActor func testLiveMap() {
        inBothModes { mode in
            let app = launch("live", mode)
            XCTAssert(ride("Sunday coffee run", in: app).waitForExistence(timeout: 20))
            ride("Sunday coffee run", in: app).tap()
            let open = app.buttons["Open live map"]
            XCTAssert(open.waitForExistence(timeout: 10))
            open.tap()
            XCTAssert(app.staticTexts["Meera needs help"].waitForExistence(timeout: 15))
            // Gives the map a moment to draw.
            _ = app.staticTexts["never there"].waitForExistence(timeout: 4)
            capture("11-live-map-\(mode)")

            app.buttons["Riders"].tap()
            XCTAssert(app.navigationBars["Riders"].waitForExistence(timeout: 10))
            capture("27-riders-\(mode)")
            app.buttons["Done"].tap()

            app.buttons["Walkie-talkie"].tap()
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
            app.buttons["Turn off walkie-talkie"].tap()

            app.buttons["Emergency contacts"].tap()
            XCTAssert(app.staticTexts["Father"].waitForExistence(timeout: 10))
            app.buttons["Done"].tap()
            app.buttons["Help"].tap()
            XCTAssert(app.buttons["Send help"].waitForExistence(timeout: 10))
            capture("12-help-\(mode)")
            app.buttons["Send help"].tap()
            XCTAssert(app.staticTexts["Help sent to the group"].waitForExistence(timeout: 10))
            capture("25-help-sent-\(mode)")
        }
    }
}
