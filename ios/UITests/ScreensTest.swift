import XCTest

/// Opens the app and types with the real keyboard, which the build turns on in the simulator first.
/// Every step leaves a picture in /tmp/shots.
final class ScreensTest: XCTestCase {
    private let app = XCUIApplication()

    private func shot(_ name: String) {
        Thread.sleep(forTimeInterval: 0.7)
        let folder = URL(fileURLWithPath: "/tmp/shots")
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try? XCUIScreen.main.screenshot().pngRepresentation.write(to: folder.appendingPathComponent(name + ".png"))
    }

    private func key(_ name: String) -> XCUIElement { app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", name)).firstMatch }

    override func setUp() { continueAfterFailure = true }

    func test1Screens() {
        app.launch()
        if app.buttons["next"].waitForExistence(timeout: 20) {
            Thread.sleep(forTimeInterval: 2.5)
            shot("01-welcome-en")
            app.buttons["සිංහල"].tap()
            shot("02-welcome-si")
            app.buttons["next"].tap()
            shot("03-setup")
            if app.buttons["later"].exists { app.buttons["later"].tap() } else { app.buttons["හරි"].tap() }
        }
        XCTAssertTrue(app.buttons["themes"].waitForExistence(timeout: 10))
        Thread.sleep(forTimeInterval: 2)
        shot("04-home")
        app.buttons["themes"].tap()
        shot("05-themes")
        app.buttons["theme_lagoon"].tap()
        shot("06-themes-lagoon")
        app.buttons["theme_phone"].tap()
        app.navigationBars.buttons.firstMatch.tap()
        app.buttons["settings"].tap()
        shot("07-settings")
        app.swipeUp(); shot("08-settings-2")
        app.swipeUp(); shot("09-settings-3")
    }

    func test2Typing() {
        app.launch()
        let field = app.textFields["try"]
        XCTAssertTrue(field.waitForExistence(timeout: 20))
        field.tap()
        Thread.sleep(forTimeInterval: 3)
        shot("10-keyboard")
        // The phone opens the keyboard used last; the globe key goes to the next one.
        let ours = key("සිංහල සහ ඉංග්‍රීසි මාරු කරන්න")
        for _ in 0..<3 where !ours.waitForExistence(timeout: 5) {
            let globe = app.buttons["Next keyboard"].firstMatch
            guard globe.exists else { break }
            globe.tap()
            Thread.sleep(forTimeInterval: 3)
        }
        shot("10-keyboard-ours")
        try? app.debugDescription.write(toFile: "/tmp/shots/tree.txt", atomically: true, encoding: .utf8)
        guard ours.exists else { return XCTFail("our keyboard is not the one on the screen") }
        func type(_ s: String) { for c in s { key(c == " " ? "Space" : String(c)).tap() } }
        type("mama")
        shot("11-suggestions")
        type(" gedhara")
        XCTAssertEqual(field.value as? String, "මම ගෙදර")
        key("මකන්න").tap()
        XCTAssertEqual(field.value as? String, "මම ගෙදර්")
        type("a ")
        XCTAssertEqual(field.value as? String, "මම ගෙදර ")
        // Undoing a shortcut deletes finished Sinhala text again.
        type("bs ")
        XCTAssertEqual(field.value as? String, "මම ගෙදර බුදු සරණයි ")
        key("මකන්න").tap()
        XCTAssertEqual(field.value as? String, "මම ගෙදර බ්ස්")
        shot("12-typed")
        // Changing the language, choosing a suggestion and deleting a whole word keep the rest.
        for _ in 0..<40 where !((field.value as? String) ?? "").hasPrefix("mama") { key("මකන්න").tap() }
        type("mama")
        ours.tap()
        type("ok ")
        ours.tap()
        XCTAssertEqual(field.value as? String, "මමok ")
        type("ma")
        key("මකන්න").tap()
        key("මකන්න").tap()
        XCTAssertEqual(field.value as? String, "මමok ")
        type("mama")
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "මමත්")).firstMatch.tap()
        XCTAssertEqual(field.value as? String, "මමok මමත් ")
        for (name, file) in [("Tools", "13-tools"), ("Emoji", "14-emoji"), ("Clipboard", "15-clipboard"), ("Settings", "16-settings")] {
            if name == "Tools" { type(" ") }
            key(name).tap()
            Thread.sleep(forTimeInterval: 1)
            shot(file)
        }
    }
}
