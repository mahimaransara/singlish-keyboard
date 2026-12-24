import Foundation

/// The text field, as far as a keyboard can reach it.
protocol TextTarget: AnyObject {
    var before: String { get }
    /// Shows the word that is still being typed. An empty text removes it.
    /// iOS puts the next inserted text in place of this word, even right after `unmark`.
    func mark(_ text: String)
    /// Keeps the marked word as it is.
    func unmark()
    func insert(_ text: String)
    func deleteBackward()
}

/// Holds the word being typed and writes it to the text field.
final class Typist {
    private let engine: SinglishEngine
    weak var target: TextTarget?
    var singlish = true

    /// Write every key straight to the field, with no current word: addresses.
    var plain = false

    /// Called with each word the user completes.
    var onWord: (String) -> Void = { _ in }

    /// The current word: as typed, and as it looks in the field.
    private(set) var typed = ""
    private(set) var shown = ""
    private var expanded: (now: String, original: String)?

    init(engine: SinglishEngine) { self.engine = engine }

    static func ends(_ text: String, with end: String) -> Bool { text.utf16.suffix(end.utf16.count).elementsEqual(end.utf16) }

    func type(_ text: String) {
        expanded = nil
        if !plain, isWordKey(text) {
            typed += text
            show()
        } else {
            let word = shown
            insert(text)
            if !word.isEmpty { onWord(word) }
        }
    }

    /// Writes text as it is, after the current word.
    func insert(_ text: String) {
        let word = shown
        forget()
        target?.insert(word + text)
    }

    /// Puts another word, and a space, in place of the current one.
    func replace(_ text: String) {
        target?.insert(text + " ")
        forget()
    }

    /// Like `replace`, but the next backspace brings back what was typed.
    func expand(_ text: String) {
        let original = shown
        replace(text)
        expanded = (text + " ", original)
    }

    private func isWordKey(_ text: String) -> Bool {
        guard text.utf8.count == 1, let c = text.utf8.first else { return false }
        if (97...122).contains(c) || (65...90).contains(c) { return true }
        return !typed.isEmpty && (singlish ? text == "|" || text == "^" : text == "'")
    }

    /// Removes the last typed key of the current word. Returns false when there is no current word.
    func backspace() -> Bool {
        guard let target = target else { return false }
        if let (now, original) = expanded {
            expanded = nil
            let text = target.before
            if Self.ends(text, with: now) {
                erase(now.utf16.count)
                target.insert(original)
                return true
            }
        }
        if typed.isEmpty { return false }
        typed.removeLast()
        show()
        return true
    }

    /// Deletes this many UTF-16 units before the cursor. One press can remove a whole Sinhala letter or a
    /// part of it, so look at what is left each time, and stop when the field does not answer.
    private func erase(_ units: Int) {
        guard let target = target else { return }
        let start = target.before.utf16.count
        var left = units
        while left > 0 {
            target.deleteBackward()
            let now = units - (start - target.before.utf16.count)
            if now >= left { break }
            left = now
        }
    }

    /// Removes the current word, or the last word before the cursor.
    func deleteWord() {
        guard let target = target else { return }
        if !typed.isEmpty {
            target.mark("")
            target.unmark()
            return forget()
        }
        expanded = nil
        let before = target.before
        var rest = Substring(before)
        while rest.last?.isWhitespace == true { rest.removeLast() }
        while let c = rest.last, !c.isWhitespace { rest.removeLast() }
        if before.isEmpty { return target.deleteBackward() } // the start of a line
        erase(before.utf16.count - rest.utf16.count)
    }

    private func show() {
        shown = singlish ? engine.convert(typed) : typed
        target?.mark(shown)
        if shown.isEmpty { target?.unmark() }
    }

    /// Turns the space after a word into a full stop. Returns false when there is nothing to turn.
    func fullStop() -> Bool {
        guard let target = target, typed.isEmpty else { return false }
        // Sinhala vowel signs are marks, not letters, so only rule out what cannot end a word.
        let last = Array(target.before.unicodeScalars.suffix(2))
        guard last.count == 2, last[1] == " ", !last[0].properties.isWhitespace, !".,!?:;".unicodeScalars.contains(last[0]) else { return false }
        target.deleteBackward()
        target.insert(". ")
        return true
    }

    /// Keeps the current word as it is and starts a new one.
    func finish() {
        guard !typed.isEmpty else { return }
        insert("")
    }

    func forget() {
        typed = ""
        shown = ""
        expanded = nil
    }

    /// True while the field still ends with our word at the cursor.
    var inPlace: Bool { typed.isEmpty || Self.ends(target?.before ?? "", with: shown) }
}
