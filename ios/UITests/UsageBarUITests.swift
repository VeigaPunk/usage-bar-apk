import XCTest

/// Drives the app against sample answers and takes the pictures.
final class UsageBarUITests: XCTestCase {
    private let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = false
    }

    private func launch(_ samples: String) {
        app.launchArguments = ["-samples", samples]
        app.launch()
    }

    private func see(_ text: String, _ timeout: TimeInterval = 30, file: StaticString = #filePath, line: UInt = #line) {
        let found = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
        XCTAssertTrue(found.waitForExistence(timeout: timeout), "no \"\(text)\" on screen", file: file, line: line)
    }

    private func shot(_ name: String) {
        // Meters take half a second to fill.
        Thread.sleep(forTimeInterval: 1.5)
        let picture = XCUIScreen.main.screenshot()
        if let folder = ProcessInfo.processInfo.environment["SHOTS_DIR"] {
            try? picture.pngRepresentation.write(to: URL(fileURLWithPath: folder).appendingPathComponent(name + ".png"))
        }
    }

    private func button(_ label: String) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", label)).firstMatch
    }

    func test1SevenProvidersAndOneInFull() {
        launch("seven")
        see("MiniMax, 55%, 97%")
        see("Codex, 34%, 62%")
        see("Key rejected")
        shot("1-home")
        button("Codex").tap()
        see("sample@example.com")
        shot("2-codex")
        app.navigationBars.buttons.firstMatch.tap()
        app.swipeUp()
        button("Vercel").tap()
        see("openai/gpt-5.5")
        shot("3-vercel")
    }

    func test2SignInWithACode() {
        launch("none")
        see("Nothing connected yet")
        shot("4-empty")
        button("Connect a provider").tap()
        see("Sign in, Codex")
        shot("5-sources")
        button("Sign in, Codex").tap()
        see("ABCD-EFGH")
        shot("6-code")
        // The third time the app asks, the sample answer is yes.
        see("Remove sample@example.com")
        XCTAssertFalse(button("Copy code and open").exists)
        app.navigationBars.buttons.firstMatch.tap()
        see("Codex, 48%, 62%")
        shot("7-one-provider")
    }

    func test3AKeyIsKeptInTheKeychainUntilRemoved() {
        launch("none")
        app.terminate()
        launch("keep")
        button("Connect a provider").tap()
        button("Add, OpenCode Go").tap()
        let field = app.textFields["OpenCode Go key"]
        XCTAssertTrue(field.waitForExistence(timeout: 20))
        field.typeText("short")
        button("Save key").tap()
        see("That doesn't look like a key.")
        shot("8-key")
        field.typeText("-but-long-enough")
        button("Save key").tap()
        see("Remove OpenCode Go key ending in ough")
        app.terminate()
        launch("keep")
        see("OpenCode Go, 40%")
        button("Sources").tap()
        button("Remove OpenCode Go key ending in ough").tap()
        app.alerts.buttons["Remove"].tap()
        app.navigationBars.buttons.firstMatch.tap()
        see("Nothing connected yet")
    }
}
