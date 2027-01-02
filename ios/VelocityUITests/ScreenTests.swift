import XCTest

/// Opens the main screens with made-up data and takes a picture of each, in light and
/// dark mode. GitHub saves the pictures with every build.
final class ScreenTests: XCTestCase {
    @MainActor func testLogin() {
        inBothModes { mode in
            let app = launch("new", mode)
            waitFor("Continue with Google", in: app)
            capture("1-login-\(mode)")
        }
    }

    @MainActor func testServerAddress() {
        continueAfterFailure = false
        let app = launch("new", "light")
        let title = app.staticTexts["Velocity"]
        XCTAssert(title.waitForExistence(timeout: 20))
        title.press(forDuration: 2)
        waitFor("Test server", in: app)
        capture("24-server-light")
        // Not saved, because the next tests need the normal address.
        tap("Close", in: app)
        waitFor("Continue with Google", in: app)
    }

    /// The real app, up to Google's own page. Logging in needs a person.
    @MainActor func testGoogleLoginOpens() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launch()
        waitFor("Continue with Google", in: app)
        XCTAssertFalse(app.buttons["Continue with Apple"].exists, "needs a paid account first")
        tap("Continue with Google", in: app)
        // iOS asks whether Velocity may use google.com.
        let system = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let allow = system.alerts.buttons["Continue"]
        XCTAssert(allow.waitForExistence(timeout: 20))
        allow.tap()
        // The page comes from Google, so the test doesn't depend on it.
        _ = app.webViews.textFields.firstMatch.waitForExistence(timeout: 20)
        capture("23-google-light")
    }

    @MainActor func testSetup() {
        inBothModes { mode in
            let app = launch("setup", mode)
            let next = app.buttons["Continue"]
            XCTAssert(next.waitForExistence(timeout: 20))
            XCTAssertFalse(next.isEnabled, "needs the age confirmation")
            capture("2-setup-\(mode)")
            app.switches["I am 18 or older"].tap()
            waitUntilEnabled(next)
        }
    }

    @MainActor func testHomeAndProfile() {
        inBothModes { mode in
            let app = launch("rider", mode)
            waitFor("2 riders want to join", in: app)
            capture("3-home-\(mode)")
            tap("1 invitation", in: app)
            waitFor("Kabir invites you", in: app)
            capture("52-invitation-\(mode)")
            tap("All my rides", in: app)
            waitFor("Lavasa loop", in: app)
            capture("26-my-rides-\(mode)")
            tap("Back", in: app)

            tap("Profile", in: app)
            waitFor("Level 7", in: app)
            capture("4-profile-\(mode)")
            tap("Edit profile", in: app)
            let save = app.buttons["Save"]
            XCTAssert(save.waitForExistence(timeout: 10))
            waitUntilEnabled(save)
            capture("40-edit-profile-\(mode)")
            field("Username", in: app).tap()
            app.typeText("!")
            XCTAssertFalse(save.isEnabled)
            tap("Close", in: app)
            tapAboveTabs("Add a bike", in: app)
            waitFor("Engine size", in: app)
            capture("5-add-bike-\(mode)")
        }
    }

    @MainActor func testLevelBadgesAndBike() {
        inBothModes { mode in
            let app = launch("rider", mode)
            tap("Profile", in: app)
            tap("Himalayan", in: app)
            waitFor("Service, 14 Feb 2027", orIn: "Service, Feb 14, 2027", app)
            capture("19-reminders-\(mode)")
            tap("Back", in: app)
            tap("Level 7", in: app)
            waitFor("Road regular", in: app)
            capture("33-level-\(mode)")
            tap("Back", in: app)
            scrollDown(app)
            capture("55-profile-below-\(mode)")
            tapAboveTabs("Badges", in: app)
            waitFor("50 rides", in: app)
            capture("18-badges-\(mode)")
            tap("Back", in: app)
            tapAboveTabs("Emergency contacts", in: app)
            waitFor("Mother", in: app)
            capture("42-contacts-\(mode)")
        }
    }

    @MainActor func testSettings() {
        inBothModes { mode in
            let app = launch("moderator", mode)
            tap("Profile", in: app)
            tap("Settings", in: app)
            waitFor("Crash detection", in: app)
            capture("43-settings-\(mode)")
            tap("Notifications", in: app)
            waitFor("Likes and comments", in: app)
            capture("41-notifications-\(mode)")
            tap("Back", in: app)
            tap("Review reports", in: app)
            tap("Decide", in: app)
            waitFor("No action", in: app)
            capture("20-reports-\(mode)")
        }
    }

    /// The date depends on the language of the simulator.
    @MainActor private func waitFor(_ text: String, orIn other: String, _ app: XCUIApplication) {
        let either = NSPredicate(format: "label CONTAINS %@ OR label CONTAINS %@", text, other)
        XCTAssert(app.buttons.matching(either).firstMatch.waitForExistence(timeout: 20))
    }
}
