import XCTest

/// Opens the main screens with made-up data and takes a picture of each, in light and
/// dark mode. GitHub saves the pictures with every build.
final class ScreenTests: XCTestCase {
    @MainActor func testLogin() {
        inBothModes { mode in
            let app = launch("new", mode)
            XCTAssert(app.buttons["Continue with Google"].waitForExistence(timeout: 20))
            XCTAssert(app.buttons["Continue with Apple"].exists)
            capture("1-login-\(mode)")
        }
    }

    @MainActor func testServerAddress() {
        continueAfterFailure = false
        let app = launch("new", "light")
        let title = app.staticTexts["Velocity"]
        XCTAssert(title.waitForExistence(timeout: 20))
        title.press(forDuration: 2)
        XCTAssert(app.alerts["Test server"].waitForExistence(timeout: 10))
        capture("24-server-light")
        // Not saved, because the next tests need the normal address.
        app.alerts.buttons["Cancel"].tap()
        XCTAssert(app.buttons["Continue with Google"].exists)
    }

    /// The real app, up to Google's own page. Logging in needs a person.
    @MainActor func testGoogleLoginOpens() {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launch()
        let google = app.buttons["Continue with Google"]
        XCTAssert(google.waitForExistence(timeout: 20))
        XCTAssertFalse(app.buttons["Continue with Apple"].exists, "needs a paid account first")
        google.tap()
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
            app.switches["I am 18 or older"].switches.firstMatch.tap()
            XCTAssert(next.isEnabled)
        }
    }

    @MainActor func testRidesAndProfile() {
        inBothModes { mode in
            let app = launch("rider", mode)
            XCTAssert(app.navigationBars["Hi, Asha"].waitForExistence(timeout: 20))
            XCTAssert(ride("Sunday coffee run", in: app).waitForExistence(timeout: 10))
            capture("3-rides-\(mode)")
            app.tabBars.buttons["Profile"].tap()
            XCTAssert(app.navigationBars["Profile"].waitForExistence(timeout: 10))
            capture("4-profile-\(mode)")
            app.buttons["Edit profile"].tap()
            let save = app.buttons["Save"]
            XCTAssert(save.waitForExistence(timeout: 10))
            waitUntilEnabled(save)
            capture("40-edit-profile-\(mode)")
            app.textFields["Username"].tap()
            app.typeText("!")
            XCTAssertFalse(save.isEnabled)
            app.buttons["Cancel"].tap()
            scroll(to: app.buttons["Add a bike"], in: app)
            app.buttons["Add a bike"].tap()
            XCTAssert(app.navigationBars["Add a bike"].waitForExistence(timeout: 10))
            capture("5-add-bike-\(mode)")
        }
    }

    @MainActor func testBadgesRemindersAndReports() {
        inBothModes { mode in
            let app = launch("moderator", mode)
            XCTAssert(app.tabBars.buttons["Profile"].waitForExistence(timeout: 20))
            app.tabBars.buttons["Profile"].tap()
            open("Level and XP", title: "Level", in: app)
            // The card at the top is read out as one thing.
            let card = app.descendants(matching: .any)
                .matching(NSPredicate(format: "label CONTAINS 'Road regular'")).firstMatch
            XCTAssert(card.waitForExistence(timeout: 10))
            capture("33-level-\(mode)")
            app.navigationBars.buttons.firstMatch.tap()
            open("Badges", title: "Badges", in: app)
            capture("18-badges-\(mode)")
            app.navigationBars.buttons.firstMatch.tap()
            open("Himalayan", title: "Royal Enfield Himalayan", in: app)
            XCTAssert(app.buttons["Service, Feb 14, 2027"].waitForExistence(timeout: 10))
            capture("19-reminders-\(mode)")
            app.navigationBars.buttons.firstMatch.tap()
            open("Notifications", title: "Notifications", in: app)
            XCTAssert(app.switches["Likes and comments"].waitForExistence(timeout: 10))
            capture("41-notifications-\(mode)")
            app.navigationBars.buttons.firstMatch.tap()
            open("Review reports", title: "Reports", in: app)
            XCTAssert(app.buttons["No action"].waitForExistence(timeout: 10))
            capture("20-reports-\(mode)")
        }
    }

    @MainActor private func open(_ row: String, title: String, in app: XCUIApplication) {
        let button = ride(row, in: app)
        XCTAssert(app.navigationBars["Profile"].waitForExistence(timeout: 10))
        scroll(to: button, in: app)
        button.tap()
        XCTAssert(app.navigationBars[title].waitForExistence(timeout: 10))
    }
}
