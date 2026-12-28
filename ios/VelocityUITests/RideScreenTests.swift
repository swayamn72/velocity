import XCTest

/// The same for the ride screens.
final class RideScreenTests: XCTestCase {
    @MainActor func testRideScreens() {
        inBothModes { mode in
            let app = launch("rider", mode)
            app.tabBars.buttons["Find"].tap()
            XCTAssert(ride("Coast road", in: app).waitForExistence(timeout: 10))
            capture("6-find-\(mode)")

            app.tabBars.buttons["Rides"].tap()
            ride("Sunday coffee run", in: app).tap()
            XCTAssert(app.staticTexts["Requests to join"].waitForExistence(timeout: 10))
            capture("7-ride-\(mode)")
            app.staticTexts["Requests to join"].tap()
            let approve = app.buttons["Approve"].firstMatch
            XCTAssert(approve.waitForExistence(timeout: 10))
            capture("8-requests-\(mode)")
            approve.tap()
            XCTAssert(app.staticTexts["Rohan"].waitForNonExistence(timeout: 5))
        }
    }

    @MainActor func testFinishedRide() {
        inBothModes { mode in
            let app = launch("rider", mode)
            XCTAssert(ride("Lavasa loop", in: app).waitForExistence(timeout: 20))
            ride("Lavasa loop", in: app).tap()
            XCTAssert(app.staticTexts["You rode"].waitForExistence(timeout: 10))
            capture("13-finished-\(mode)")
        }
    }

    @MainActor func testNewRide() {
        inBothModes { mode in
            let app = launch("rider", mode)
            app.buttons["Add"].tap()
            app.buttons["New ride"].tap()
            let start = app.buttons.containing(
                NSPredicate(format: "label BEGINSWITH 'Start,'")
            ).firstMatch
            XCTAssert(start.waitForExistence(timeout: 10))
            XCTAssertFalse(app.buttons["Save"].isEnabled)
            capture("9-new-ride-\(mode)")
            start.tap()
            let use = app.buttons["Use this place"]
            XCTAssert(use.waitForExistence(timeout: 10))
            wait(
                for: [expectation(for: NSPredicate(format: "isEnabled == true"), evaluatedWith: use)],
                timeout: 30)
            capture("10-place-\(mode)")
            // The tip of the pin must touch the spot that is saved.
            let pin = app.descendants(matching: .any)["pin"].frame
            let spot = app.descendants(matching: .any)["spot"].frame
            XCTAssertEqual(pin.midX, spot.midX, accuracy: 4)
            XCTAssertEqual(pin.maxY, spot.midY, accuracy: 6)
            use.tap()
            XCTAssert(start.waitForExistence(timeout: 10))
            XCTAssertFalse(start.label.contains("Choose"), start.label)

            // Opening it again must land on the same place. Otherwise the pin is off.
            let chosen = start.label
            start.tap()
            XCTAssert(use.waitForExistence(timeout: 10))
            wait(
                for: [expectation(for: NSPredicate(format: "isEnabled == true"), evaluatedWith: use)],
                timeout: 30)
            use.tap()
            XCTAssert(start.waitForExistence(timeout: 10))
            XCTAssertEqual(start.label, chosen)
        }
    }
}
