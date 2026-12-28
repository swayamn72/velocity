import XCTest

/// Opens the main screens with made-up data and takes a picture of each, in light and
/// dark mode. GitHub saves the pictures with every build.
final class ScreenTests: XCTestCase {
    @MainActor func testLogin() {
        inBothModes { mode in
            let app = launch("new")
            XCTAssert(app.buttons["Continue with Google"].waitForExistence(timeout: 20))
            capture("1-login-\(mode)")
        }
    }

    @MainActor func testSetup() {
        inBothModes { mode in
            let app = launch("setup")
            let next = app.buttons["Continue"]
            XCTAssert(next.waitForExistence(timeout: 20))
            XCTAssertFalse(next.isEnabled, "needs the age confirmation")
            capture("2-setup-\(mode)")
            app.switches["I am 18 or older"].switches.firstMatch.tap()
            XCTAssert(next.isEnabled)
        }
    }

    @MainActor func testRidesAndProfile() {
        inBothModes { mode in
            let app = launch("rider")
            XCTAssert(app.navigationBars["My rides"].waitForExistence(timeout: 20))
            XCTAssert(app.staticTexts.containing(
                NSPredicate(format: "label CONTAINS 'Sunday coffee run'")
            ).firstMatch.waitForExistence(timeout: 10))
            capture("3-rides-\(mode)")
            app.tabBars.buttons["Profile"].tap()
            XCTAssert(app.buttons["Add a bike"].waitForExistence(timeout: 10))
            capture("4-profile-\(mode)")
            app.buttons["Add a bike"].tap()
            XCTAssert(app.navigationBars["Add a bike"].waitForExistence(timeout: 10))
            capture("5-add-bike-\(mode)")
        }
    }

    @MainActor private func inBothModes(_ body: @MainActor (String) -> Void) {
        continueAfterFailure = false
        defer { XCUIDevice.shared.appearance = .light }
        for (mode, name) in [(XCUIDevice.Appearance.light, "light"), (.dark, "dark")] {
            XCUIDevice.shared.appearance = mode
            body(name)
        }
    }

    @MainActor private func launch(_ demo: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-demo", demo]
        app.launch()
        return app
    }

    @MainActor private func capture(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
