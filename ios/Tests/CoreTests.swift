import XCTest
#if canImport(UIKit)
@testable import SinglishKeyboard
#else
@testable import Core
#endif

final class CoreTests: XCTestCase {
    /// The Android app's files, two folders up from this one.
    static let android = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        .appendingPathComponent("app/src")

    static func file(_ path: String) -> Data { try! Data(contentsOf: android.appendingPathComponent(path)) }
    static let engine = SinglishEngine(rules: file("main/assets/singlish_rules.json"))!

    private func folder() -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        try! FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func words(_ store: Store? = nil) -> Words {
        let w = Words(engine: Self.engine, store: store ?? Store("words", own: folder(), shared: nil),
                      lists: [Self.file("main/assets/words.txt"), Self.file("main/assets/words-en.txt")])
        w.warmNow()
        return w
    }

    func testEveryAndroidExample() {
        let lines = String(decoding: Self.file("test/resources/singlish_tests.tsv"), as: UTF8.self).split(whereSeparator: \.isNewline).dropFirst()
        XCTAssertGreaterThan(lines.count, 40)
        for line in lines {
            let parts = line.split(separator: "\t").map(String.init)
            let got = parts[0].split(separator: " ").map { Self.engine.convert(String($0)) }.joined(separator: " ")
            XCTAssertEqual(Array(got.unicodeScalars), Array(parts[1].unicodeScalars), "\(parts[0]) gave \(got)")
        }
    }

    func testHintsAndKeys() {
        XCTAssertEqual(Self.engine.hint("k"), "ක")
        XCTAssertEqual(Self.engine.hint("M"), "ම")
        XCTAssertNil(Self.engine.hint("1"))
        XCTAssertEqual(Self.engine.keys(for: "මම"), "mama")
        XCTAssertEqual(Self.engine.keys(for: "ගෙදර"), "gedhara")
    }

    func testSuggestions() {
        let w = words()
        XCTAssertTrue(w.suggest(typed: "ama", shown: "අම", singlish: true, spelling: true).contains("අම්මා"))
        XCTAssertTrue(w.suggest(typed: "Goo", shown: "Goo", singlish: false, spelling: true).allSatisfy { $0.first == "G" })
        XCTAssertTrue(w.suggest(typed: "a", shown: "අ", singlish: true, spelling: true).isEmpty)
    }

    func testLearnsOnTheSecondTime() {
        let w = words()
        w.learn("වචනයක්")
        XCTAssertEqual(w.saved(), [])
        w.learn("වචනයක්")
        XCTAssertEqual(w.saved(), ["වචනයක්"])
        w.remove("වචනයක්")
        XCTAssertEqual(w.saved(), [])
    }

    func testOneApart() {
        func apart(_ a: String, _ b: String) -> Bool { Words.oneApart(Array(a.utf8), Array(b.utf8)) }
        XCTAssertTrue(apart("gedara", "gedra"))
        XCTAssertTrue(apart("gedara", "gedaar"))
        XCTAssertTrue(apart("mama", "mana"))
        XCTAssertFalse(apart("mama", "nana"))
    }

    /// The keyboard may read the shared folder but not write to it.
    func testStoreTakesTheNewestValue() {
        let shared = folder()
        var now = 1.0
        let app = Store("s", own: folder(), shared: shared, clock: { now })
        let keyboardOwn = folder()
        app["theme"] = "dark"; app["font"] = "abhaya"; app.flush()
        let missing = shared.appendingPathComponent("missing") // cannot be written, like without Full Access
        let keyboard = Store("s", own: keyboardOwn, shared: shared, clock: { now })
        XCTAssertEqual(keyboard["theme"] as? String, "dark")
        now = 2
        let locked = Store("s", own: keyboardOwn, shared: missing, clock: { now })
        locked["theme"] = "rose"; locked.flush()
        let again = Store("s", own: keyboardOwn, shared: shared, clock: { now })
        XCTAssertEqual(again["theme"] as? String, "rose")
        XCTAssertEqual(again["font"] as? String, "abhaya")
        now = 3
        app["theme"] = "sky"; app.flush()
        XCTAssertTrue(again.refresh())
        XCTAssertEqual(again["theme"] as? String, "sky")
    }

    // ---- typing ----

    final class Field: TextTarget {
        var text = "", marked = ""
        var before: String { text + marked }
        func mark(_ t: String) { marked = t }
        func unmark() { text += marked; marked = "" }
        func insert(_ t: String) { marked = ""; text += t } // like iOS
        func deleteBackward() {
            if !marked.isEmpty { marked = "" } else if !text.isEmpty { text.unicodeScalars.removeLast() }
        }
    }

    private func typist() -> (Typist, Field) {
        let t = Typist(engine: Self.engine), f = Field()
        t.target = f
        return (t, f)
    }

    func testTyping() {
        let (t, f) = typist()
        // The caller keeps the field alive.
        withExtendedLifetime(f) {
            var done: [String] = []
            t.onWord = { done.append($0) }
            for c in "mama gedhara" { t.type(String(c)) }
            XCTAssertEqual(f.before, "මම ගෙදර")
            XCTAssertEqual(done, ["මම"])
            XCTAssertTrue(t.backspace())
            XCTAssertEqual(f.before, "මම ගෙදර්")
            t.replace("ගෙදර")
            XCTAssertEqual(f.text, "මම ගෙදර ")
            XCTAssertTrue(t.fullStop())
            XCTAssertEqual(f.text, "මම ගෙදර. ")
            XCTAssertFalse(t.fullStop())
            t.deleteWord()
            XCTAssertEqual(f.text, "මම ")
            XCTAssertFalse(t.backspace())
        }
    }

    func testShortcutCanBeUndone() {
        let (t, f) = typist()
        withExtendedLifetime(f) {
            t.insert("x ")
            for c in "bs" { t.type(String(c)) }
            t.expand("බුදු සරණයි")
            XCTAssertEqual(f.text, "x බුදු සරණයි ")
            XCTAssertTrue(t.backspace())
            XCTAssertEqual(f.text, "x බ්ස්")
        }
    }

    func testRowsFill() {
        for globe in [false, true] {
            for page in [Page.letters, .symbols, .symbolsMore] {
                for row in Layouts.rows(page, extra: .both, globe: globe) {
                    let width = row.map(\.weight).reduce(0, +)
                    XCTAssertTrue(width > 8.9 && width < 10.01, "\(width)")
                }
            }
        }
    }
}
