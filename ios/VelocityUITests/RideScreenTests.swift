import XCTest

/// The same for the ride screens.
final class RideScreenTests: XCTestCase {
    @MainActor func testExplore() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("Explore", in: app)
            waitFor("Ask to join", in: app)
            waitForMap()
            capture("6-explore-\(mode)")
            tap("Filter", in: app)
            waitFor("How far away", in: app)
            capture("44-filter-\(mode)")
            tap("Show rides", in: app)
            tap("Fuel, food and repair", in: app)
            waitFor("Hill Road Fuel", in: app)
            waitForMap()
            capture("22-nearby-\(mode)")
        }
    }

    @MainActor func testRide() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("Lonavala", in: app)
            waitFor("Start ride", in: app)
            waitFor("88 km", in: app)
            waitForMap()
            capture("7-ride-\(mode)")
            tap("Share invite", in: app)
            waitFor("Send the code", in: app)
            capture("28-qr-code-\(mode)")
            tap("Close", in: app)
            tap("Open the map", in: app)
            waitForMap()
            capture("53-ride-map-\(mode)")
            tap("Close", in: app)
            scrollDown(app)
            waitForMap()
            capture("54-ride-below-\(mode)")
            tapRow("riders", in: app)
            tap("Kabir", in: app)
            waitFor("Remove from ride", in: app)
            capture("45-rider-options-\(mode)")
            tap("Cancel", in: app)
            tap("Back", in: app)
            tap("want to join", in: app)
            tap("Approve", in: app)
            capture("8-requests-\(mode)")
            XCTAssert(app.staticTexts["Rohan"].waitForNonExistence(timeout: 5))
        }
    }

    @MainActor func testJoinForm() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("Explore", in: app)
            tap("Ask to join", in: app)
            // A rider with more than one bike says which one.
            tap("Royal Enfield Himalayan", in: app)
            let send = app.buttons["Send"]
            XCTAssert(send.waitForExistence(timeout: 10))
            XCTAssertFalse(send.isEnabled)
            let phone = field("Phone with country code", in: app)
            // The app remembers it from the first time.
            if !((phone.value as? String) ?? "").contains("9876543210") {
                phone.tap()
                phone.typeText("9876543210")
            }
            app.switches["I have a valid licence"].tap()
            let answer = field("Your answer", in: app)
            answer.tap()
            answer.typeText("Panvel")
            capture("31-join-form-\(mode)")
            waitUntilEnabled(send)
            send.tap()
            waitFor("Waiting for host", in: app)
        }
    }

    @MainActor func testPlanning() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("Plan or join a ride", in: app)
            waitFor("12 Hill Road", in: app)
            let create = app.buttons["Create ride"]
            XCTAssertFalse(create.isEnabled)
            tap("I have a code", in: app)
            waitFor("Scan a QR code", in: app)
            capture("46-code-\(mode)")
            tap("Close", in: app)

            app.buttons["destination"].tap()
            let use = app.buttons["Use this place"]
            waitUntilEnabled(use)
            waitForMap()
            // The tip of the pin must touch the spot that is saved.
            let pin = app.descendants(matching: .any)["pin"].frame
            let spot = app.descendants(matching: .any)["spot"].frame
            XCTAssertEqual(pin.midX, spot.midX, accuracy: 4)
            XCTAssertEqual(pin.maxY, spot.midY, accuracy: 6)
            let search = field("Where to?", in: app)
            search.tap()
            search.typeText("Lonavala")
            tap("Pune District", in: app)
            waitUntilEnabled(use)
            waitForMap()
            capture("10-place-\(mode)")
            use.tap()

            waitFor("88 km", in: app)
            waitForMap()
            waitFor("You'd reach Lonavala", in: app)
            capture("9-plan-\(mode)")
            tap("More riders", in: app)
            tapRow("time", in: app)
            waitFor("When do you leave?", in: app)
            capture("47-time-\(mode)")
            tap("Done", in: app)
            tap("Who can join", in: app)
            waitFor("Everyone nearby", in: app)
            capture("48-who-\(mode)")
            tap("What you ask riders", in: app)
            app.switches["Phone number"].tap()
            capture("32-join-form-host-\(mode)")
            tap("Done", in: app)
            waitFor("Phone", in: app)
            tap("Done", in: app)
            waitUntilEnabled(create)
            tap("Create ride", in: app)
            waitFor("Start ride", in: app)
        }
    }

    @MainActor func testFinishedRide() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("All my rides", in: app)
            tap("Lavasa loop", in: app)
            waitFor("you rode", in: app)
            waitForMap()
            capture("13-finished-\(mode)")
            tap("Share your ride", in: app)
            waitFor("Add a photo", in: app)
            capture("21-recap-\(mode)")
            tap("Close", in: app)
            tap("Split the costs", in: app)
            waitFor("You pay", in: app)
            capture("17-costs-\(mode)")
        }
    }
}
