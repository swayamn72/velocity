import XCTest

/// The same for the ride screens.
final class RideScreenTests: XCTestCase {
    @MainActor func testRideScreens() {
        inBothModes { mode in
            let app = launch("rider", mode)
            app.tabBars.buttons["Find"].tap()
            XCTAssert(ride("Coast road", in: app).waitForExistence(timeout: 10))
            capture("6-find-\(mode)")
            app.buttons["Nearby"].tap()
            // The places come from Apple, so the test doesn't depend on them.
            XCTAssert(app.navigationBars["Nearby"].waitForExistence(timeout: 10))
            _ = app.buttons["Directions"].firstMatch.waitForExistence(timeout: 15)
            capture("22-nearby-\(mode)")

            app.tabBars.buttons["Rides"].tap()
            ride("Sunday coffee run", in: app).tap()
            XCTAssert(app.buttons["Start ride"].waitForExistence(timeout: 10))
            // The route comes from Apple. Without it the picture has no line, but nothing fails.
            _ = app.staticTexts["By road"].waitForExistence(timeout: 10)
            Thread.sleep(forTimeInterval: 2)
            capture("7-ride-\(mode)")
            let requests = app.staticTexts["Requests to join"]
            scroll(to: requests, in: app)
            let code = app.buttons["Show QR code"]
            scroll(to: code, in: app)
            code.tap()
            XCTAssert(app.navigationBars["Invite"].waitForExistence(timeout: 10))
            _ = app.staticTexts["never there"].waitForExistence(timeout: 1)
            capture("28-qr-code-\(mode)")
            app.buttons["Done"].tap()
            requests.tap()
            let approve = app.buttons["Approve"].firstMatch
            XCTAssert(approve.waitForExistence(timeout: 10))
            capture("8-requests-\(mode)")
            approve.tap()
            XCTAssert(app.staticTexts["Rohan"].waitForNonExistence(timeout: 5))
        }
    }

    @MainActor func testJoinForm() {
        inBothModes { mode in
            var app = launch("rider", mode)
            app.tabBars.buttons["Find"].tap()
            let found = ride("Matheran morning", in: app)
            XCTAssert(found.waitForExistence(timeout: 20))
            scroll(to: found, in: app)
            found.tap()
            let ask = app.buttons["Ask to join"]
            XCTAssert(app.staticTexts["Matheran morning"].waitForExistence(timeout: 10))
            scroll(to: ask, in: app)
            ask.tap()
            let send = app.buttons["Send"]
            XCTAssert(send.waitForExistence(timeout: 10))
            XCTAssertFalse(send.isEnabled)
            app.switches["I have a valid licence"].switches.firstMatch.tap()
            let phone = app.textFields["Phone with country code"]
            // The app remembers it from the first time.
            if !((phone.value as? String) ?? "").contains("9876543210") {
                phone.tap()
                phone.typeText("9876543210")
            }
            // A text field with several lines is a text view for the test.
            let answer = app.descendants(matching: .any)
                .matching(NSPredicate(format: "placeholderValue == 'Your answer'")).firstMatch
            answer.tap()
            answer.typeText("Panvel")
            capture("31-join-form-\(mode)")
            waitUntilEnabled(send)
            send.tap()
            let waiting = app.staticTexts["Waiting for the host to answer"]
            XCTAssert(waiting.waitForExistence(timeout: 10))

            // The host chooses what to ask.
            app = launch("rider", mode)
            XCTAssert(app.buttons["New ride"].waitForExistence(timeout: 20))
            app.buttons["New ride"].tap()
            XCTAssert(app.navigationBars["New ride"].waitForExistence(timeout: 10))
            let form = ride("Join form", in: app)
            scroll(to: form, in: app)
            form.tap()
            XCTAssert(app.navigationBars["Join form"].waitForExistence(timeout: 10))
            app.switches["Phone number"].switches.firstMatch.tap()
            capture("32-join-form-host-\(mode)")
            app.navigationBars.buttons.firstMatch.tap()
            XCTAssert(ride("Phone", in: app).waitForExistence(timeout: 10))
        }
    }

    @MainActor func testFinishedRide() {
        inBothModes { mode in
            let app = launch("rider", mode)
            XCTAssert(ride("Sunday coffee run", in: app).waitForExistence(timeout: 20))
            scroll(to: ride("Lavasa loop", in: app), in: app)
            capture("26-past-rides-\(mode)")
            ride("Lavasa loop", in: app).tap()
            XCTAssert(app.staticTexts["You rode"].waitForExistence(timeout: 10))
            capture("13-finished-\(mode)")
            app.buttons["Share recap"].tap()
            XCTAssert(app.buttons["Share"].waitForExistence(timeout: 10))
            capture("21-recap-\(mode)")
            app.buttons["Done"].tap()
            let costs = app.buttons["Split costs"]
            scroll(to: costs, in: app)
            costs.tap()
            XCTAssert(app.buttons["Add what you paid"].waitForExistence(timeout: 10))
            capture("17-costs-\(mode)")
        }
    }

    @MainActor func testNewRide() {
        inBothModes { mode in
            let app = launch("rider", mode)
            XCTAssert(app.buttons["New ride"].waitForExistence(timeout: 20))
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
            waitUntilEnabled(use)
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
            waitUntilEnabled(use)
            use.tap()
            XCTAssert(start.waitForExistence(timeout: 10))
            XCTAssertEqual(start.label, chosen)
        }
    }
}
