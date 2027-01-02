import XCTest

extension XCTestCase {
    @MainActor func inBothModes(_ body: @MainActor (String) -> Void) {
        continueAfterFailure = false
        for mode in ["light", "dark"] {
            body(mode)
        }
    }

    @MainActor func launch(_ demo: String, _ mode: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-demo", demo] + (mode == "dark" ? ["-dark"] : [])
            // The pictures should look like on a phone in Mumbai, with kilometres.
            + ["-AppleLocale", "en_IN", "-AppleLanguages", "(en-IN)"]
        app.launchEnvironment["TZ"] = "Asia/Kolkata"
        app.launch()
        return app
    }

    /// The button with this text somewhere in it, such as a row with a name and a date.
    @MainActor func button(_ text: String, in app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    /// Scrolls to the button with this identifier and taps it.
    @MainActor func tapRow(_ id: String, in app: XCUIApplication) {
        let button = app.buttons[id]
        XCTAssert(button.waitForExistence(timeout: 20), "no \(id)")
        for _ in 0..<6 where !button.isHittable { scrollDown(app) }
        button.tap()
    }

    /// For the end of the first page of a tab. The tabs float over it, and would get the tap.
    @MainActor func tapAboveTabs(_ text: String, in app: XCUIApplication) {
        let row = button(text, in: app)
        XCTAssert(row.waitForExistence(timeout: 20), "no \(text)")
        for _ in 0..<4 where row.frame.maxY > app.frame.maxY - 110 { scrollDown(app) }
        row.tap()
    }

    /// Waits for a button and taps it. A page under a sheet can have a button with the same
    /// name, so it takes the one that can be tapped.
    @MainActor func tap(_ text: String, in app: XCUIApplication) {
        let all = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", text))
        if !all.firstMatch.waitForExistence(timeout: 20) {
            capture("0-stuck")
            XCTFail("no button \(text)")
        }
        // It may also be above, when the page was already scrolled.
        for attempt in 0..<12 {
            if let button = all.allElementsBoundByIndex.first(where: \.isHittable) {
                button.tap()
                return
            }
            if attempt < 5 { scrollDown(app) } else { scrollUp(app) }
        }
        capture("0-stuck")
        XCTFail("can't tap \(text)")
    }

    @MainActor func waitFor(_ text: String, in app: XCUIApplication) {
        let found = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
        if !found.waitForExistence(timeout: 20) {
            capture("0-stuck")
            XCTFail("\(text) isn't there")
        }
    }

    /// Text can be typed into it. One with several lines is not a text field for the test.
    @MainActor func field(_ placeholder: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)
            .matching(NSPredicate(format: "placeholderValue == %@", placeholder)).firstMatch
    }

    /// Moves the card and not the map, which is above it.
    @MainActor func scrollDown(_ app: XCUIApplication) {
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
        let to = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.42))
        from.press(forDuration: 0.05, thenDragTo: to)
    }

    @MainActor func scrollUp(_ app: XCUIApplication) {
        let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.42))
        let to = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
        from.press(forDuration: 0.05, thenDragTo: to)
    }

    /// Takes a picture if it never happens, because the log doesn't show why.
    @MainActor func waitUntilEnabled(_ element: XCUIElement) {
        let enabled = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "isEnabled == true"), object: element)
        if XCTWaiter().wait(for: [enabled], timeout: 30) != .completed {
            capture("0-stuck")
            XCTFail("\(element) stays disabled")
        }
    }

    /// The map loads from the internet and moves for a moment. Nothing fails without it.
    @MainActor func waitForMap() { Thread.sleep(forTimeInterval: 7) }

    @MainActor func capture(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
