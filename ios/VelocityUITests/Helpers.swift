import XCTest

extension XCTestCase {
    @MainActor func ride(_ title: String, in app: XCUIApplication) -> XCUIElement {
        app.buttons.containing(NSPredicate(format: "label CONTAINS %@", title)).firstMatch
    }

    @MainActor func inBothModes(_ body: @MainActor (String) -> Void) {
        continueAfterFailure = false
        for mode in ["light", "dark"] {
            body(mode)
        }
    }

    @MainActor func launch(_ demo: String, _ mode: String) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments = ["-demo", demo] + (mode == "dark" ? ["-dark"] : [])
        app.launch()
        return app
    }

    /// Scrolls down until the element can be tapped. Lists don't have rows that are far away.
    @MainActor func scroll(to element: XCUIElement, in app: XCUIApplication) {
        for _ in 0..<6 {
            if element.exists && element.isHittable { return }
            app.swipeUp()
        }
        XCTAssert(element.exists && element.isHittable, "can't scroll to \(element)")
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

    @MainActor func capture(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
