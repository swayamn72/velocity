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

    @MainActor func capture(_ name: String) {
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
