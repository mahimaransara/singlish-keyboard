import UIKit

/// The keyboard itself.
final class KeyboardViewController: UIInputViewController, KeyboardViewListener, PanelActions, TextTarget {
    private let prefs = Prefs.shared
    private let engine = Files.engine()
    private lazy var typist: Typist = {
        let t = Typist(engine: engine)
        t.target = self
        t.onWord = { [weak self] word in if self?.learn == true { self?.words.learn(word) } }
        return t
    }()
    private lazy var words = Words(engine: engine, store: Store("words", own: Files.own, shared: Files.shared),
                                   lists: [Files.data("words", "txt"), Files.data("words-en", "txt")])
    private var panel: Panel?
    private var look = ""
    private var height: NSLayoutConstraint?
    private var suggestedFor: String?
    private var lastShift = Date.distantPast, lastSpace = Date.distantPast
    private var autoShift = false
    private var shownField = -1

    // Settings read once per field, so typing never waits for them.
    private var suggest = false, learn = false, spelling = false, doubleSpace = false
    private var shortcuts: [Shortcut] = []

    override func loadView() {
        // Clicks need an input view that says it makes them.
        let v = ClickingInputView(frame: .zero, inputViewStyle: .keyboard)
        v.allowsSelfSizing = true
        inputView = v
        view = v
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        height = view.heightAnchor.constraint(equalToConstant: 260)
        height?.priority = .init(999) // the system wants the last word while it animates
        hasDictationKey = false
        words.warm { [weak self] in self?.suggestedFor = nil }
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        prefs.store.refresh()
        words.refresh()
        height?.isActive = true
        begin()
        if prefs.on("seasonal") { panel?.playSeason() }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        unmark() // the word stays; inserting is too late here
        typist.forget()
        prefs.store.flush()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        // Turned on its side, or the phone went dark.
        if view.window != nil { redraw() }
    }

    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if view.window != nil { redraw() }
    }

    override var preferredScreenEdgesDeferringSystemGestures: UIRectEdge { [.left, .right, .bottom] }

    private var lying: Bool {
        let screen = view.window?.windowScene?.screen.bounds ?? UIScreen.main.bounds
        return screen.width > screen.height
    }

    private var dark: Bool { textDocumentProxy.keyboardAppearance == .dark || traitCollection.userInterfaceStyle == .dark }

    /// Makes the keyboard again when something about its look changed.
    private func redraw() {
        let now = prefs.look(dark: dark, lying: lying) + " \(needsInputModeSwitchKey)"
        guard now != look || panel == nil else { return }
        look = now
        let old = panel
        let screen = view.window?.windowScene?.screen.bounds ?? UIScreen.main.bounds
        let p = Panel(prefs: prefs, dark: dark, lying: lying, screenHeight: screen.height, globe: needsInputModeSwitchKey, hint: engine.hint)
        p.actions = self
        p.keys.listener = self
        if needsInputModeSwitchKey {
            let globe = UIButton(type: .custom)
            globe.accessibilityLabel = tr("next_keyboard")
            globe.addTarget(self, action: #selector(handleInputModeList(from:with:)), for: .allTouchEvents)
            p.keys.globe = globe
        }
        p.showLanguage(typist.singlish)
        p.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(p)
        NSLayoutConstraint.activate([
            p.topAnchor.constraint(equalTo: view.topAnchor), p.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            p.leadingAnchor.constraint(equalTo: view.leadingAnchor), p.trailingAnchor.constraint(equalTo: view.trailingAnchor),
        ])
        height?.constant = p.panelHeight
        panel = p
        if let old = old {
            p.keys.page = old.keys.page
            if old.sheet != .none { p.show(old.sheet) } // the user is choosing, so keep the list open
            old.removeFromSuperview()
        }
        suggestedFor = nil
    }

    /// A new text field, or the keyboard was opened again.
    private func begin() {
        shownField = fieldKind
        typist.forget()
        let kind = textDocumentProxy.keyboardType ?? .default
        let address = [.emailAddress, .URL, .asciiCapable].contains(kind) // never Sinhala
        typist.plain = address || isNumbers
        typist.singlish = prefs.singlish && !typist.plain
        let open = !typist.plain && textDocumentProxy.autocorrectionType != .no
        suggest = open && prefs.on("suggest")
        spelling = prefs.on("spelling")
        learn = open && prefs.on("learn")
        doubleSpace = prefs.on("double_space") && !typist.plain
        shortcuts = !typist.plain && prefs.on("use_shortcuts") ? prefs.shortcuts : []
        redraw()
        guard let p = panel else { return }
        p.show(.none)
        p.showLanguage(typist.singlish)
        p.keys.page = isNumbers ? .symbols : .letters
        p.keys.shift = .off
        autoCapital()
        updateSuggestions()
    }

    private var isNumbers: Bool {
        [.numberPad, .phonePad, .decimalPad, .numbersAndPunctuation, .asciiCapableNumberPad].contains(textDocumentProxy.keyboardType ?? .default)
    }

    private var fieldKind: Int { textDocumentProxy.keyboardType?.rawValue ?? 0 }

    // ---- the text field ----

    var before: String { textDocumentProxy.documentContextBeforeInput ?? "" }
    func mark(_ text: String) { textDocumentProxy.setMarkedText(text, selectedRange: NSRange(location: text.utf16.count, length: 0)) }
    func unmark() { textDocumentProxy.unmarkText() }
    func insert(_ text: String) { textDocumentProxy.insertText(text) }
    func deleteBackward() { textDocumentProxy.deleteBackward() }

    override func textDidChange(_ textInput: UITextInput?) {
        super.textDidChange(textInput)
        guard panel != nil else { return }
        if fieldKind != shownField { return begin() }
        checkWord()
        autoCapital()
        updateSuggestions()
        if view.window != nil { redraw() } // the field can ask for a dark keyboard
    }

    /// The app removed our word (message sent), or the user tapped somewhere else. Reports of our own
    /// changes can come late, so look again a moment later before giving the word up.
    private func checkWord() {
        guard !typist.inPlace else { return }
        let typed = typist.typed
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.12) { [weak self] in
            guard let self = self, self.typist.typed == typed, !self.typist.inPlace else { return }
            self.typist.forget()
            self.autoCapital()
            self.updateSuggestions()
        }
    }

    // ---- keys ----

    func onKey(_ key: Key) {
        guard let v = panel?.keys else { return }
        switch key.code {
        case .text:
            typist.type(v.output(key))
            if v.shift == .once { v.shift = .off }
        case .space:
            space()
            if v.page != .letters, !isNumbers { v.page = .letters }
        case .delete: if !typist.backspace() { deleteBackward() }
        case .enter: enter()
        case .shift: shift(v)
        case .language: onLanguage()
        case .toLeft: arrange(.left)
        case .toRight: arrange(.right)
        case .full: arrange(.full)
        case .letters: v.page = .letters
        case .symbols: v.page = .symbols
        case .symbolsMore: v.page = .symbolsMore
        case .globe: advanceToNextInputMode()
        }
        autoCapital()
        updateSuggestions()
    }

    private func arrange(_ value: Arrange) {
        prefs.setArrange(value, lying: lying)
        onChanged()
    }

    func onLanguage() {
        guard let p = panel else { return }
        typist.finish()
        typist.plain = false
        typist.singlish.toggle()
        prefs.singlish = typist.singlish
        p.showLanguage(typist.singlish)
        p.keys.shift = .off
        p.keys.page = .letters
        p.show(.none)
        autoCapital()
        updateSuggestions()
    }

    private var shortcut: Shortcut? {
        let typed = typist.typed.lowercased()
        return typed.isEmpty ? nil : shortcuts.first { $0.short.lowercased() == typed }
    }

    private func space() {
        let now = Date()
        let twice = now.timeIntervalSince(lastSpace) < 0.6
        lastSpace = now
        if let s = shortcut {
            typist.expand(s.full)
        } else if twice, doubleSpace, typist.fullStop() {
            lastSpace = .distantPast
        } else {
            typist.type(" ")
        }
    }

    private func enter() {
        let word = typist.shown
        typist.finish()
        if !word.isEmpty { typist.onWord(word) }
        insert("\n") // runs the field's own action (send, search ...)
    }

    private func shift(_ v: KeyboardView) {
        let now = Date()
        if v.shift == .locked {
            v.shift = .off
        } else if now.timeIntervalSince(lastShift) < 0.35 {
            v.shift = .locked
        } else {
            v.shift = v.shift == .once ? .off : .once
        }
        autoShift = false
        lastShift = now
        shiftPressed = true
    }

    private var shiftPressed = false

    /// English starts sentences with a capital. In Singlish a capital is a different letter, so never there.
    private func autoCapital() {
        defer { shiftPressed = false }
        guard let v = panel?.keys, !shiftPressed, !typist.singlish, !typist.plain, v.shift != .locked else { return }
        let start: Bool
        let text = before
        switch textDocumentProxy.autocapitalizationType ?? .sentences {
        case .none: start = false
        case .allCharacters: start = true
        case .words: start = text.isEmpty || text.last?.isWhitespace == true
        default:
            let trimmed = text.trimmingCharacters(in: .whitespaces)
            start = trimmed.isEmpty || trimmed.last == "\n" || (text.last == " " && ".!?".contains(trimmed.last!))
        }
        // Never undo a shift the user pressed.
        if start { v.shift = .once } else if autoShift { v.shift = .off }
        autoShift = start
    }

    func onGesture(_ gesture: Gesture, _ key: Key) {
        switch gesture {
        case .capital: typist.type(key.text.uppercased())
        case .deleteWord: typist.deleteWord()
        case .hide: typist.finish(); dismissKeyboard()
        }
        autoCapital()
        updateSuggestions()
    }

    /// Moves over whole letters, also where a Sinhala letter is several characters.
    func onCursor(_ step: Int) {
        typist.finish()
        let next = step < 0 ? before.last : textDocumentProxy.documentContextAfterInput?.first
        // Nothing beside the cursor can also mean the end of a line.
        textDocumentProxy.adjustTextPosition(byCharacterOffset: step * max(1, next.map { String($0).utf16.count } ?? 1))
        updateSuggestions()
    }

    // ---- the bar and the sheets ----

    private func updateSuggestions() {
        guard let p = panel, typist.typed != suggestedFor else { return }
        let typed = typist.typed
        suggestedFor = typed
        if typed.isEmpty { return p.showSuggestions([]) }
        let list = suggest ? words.suggest(typed: typed, shown: typist.shown, singlish: typist.singlish, spelling: spelling) : []
        p.showSuggestions(Array(((shortcut.map { [$0.full] } ?? []) + list).prefix(3)))
    }

    func onSuggestion(_ text: String) {
        typist.replace(text)
        if !shortcuts.contains(where: { $0.full == text }) { typist.onWord(text) }
        updateSuggestions()
        autoCapital()
    }

    func onEmoji(_ emoji: String) {
        panel?.keys.feedback()
        typist.type(emoji)
        prefs.recentEmojis = Array(([emoji] + prefs.recentEmojis.filter { $0 != emoji }).prefix(40))
    }

    func onDelete() {
        panel?.keys.feedback()
        onKey(Key(.delete))
    }

    func onPaste(_ text: String) {
        typist.insert(text)
        updateSuggestions()
    }

    func onChanged() {
        spelling = prefs.on("spelling")
        doubleSpace = prefs.on("double_space") && !typist.plain
        suggest = !typist.plain && textDocumentProxy.autocorrectionType != .no && prefs.on("suggest")
        learn = !typist.plain && textDocumentProxy.autocorrectionType != .no && prefs.on("learn")
        shortcuts = !typist.plain && prefs.on("use_shortcuts") ? prefs.shortcuts : []
        // Not at once: the button that asked for it is still being let go.
        DispatchQueue.main.async { [weak self] in self?.redraw() }
    }

    func savedWords() -> [String] { words.saved() }
    func removeWord(_ text: String) { words.remove(text) }

    /// Only when the user opens the list, because iOS tells them each time a keyboard looks.
    func readClipboard() {
        guard hasFullAccess, prefs.on("clipboard") else { return }
        let board = UIPasteboard.general
        guard board.changeCount != prefs.store["clip_count"] as? Int, board.hasStrings else { return }
        prefs.store["clip_count"] = board.changeCount
        // Password managers mark what they copy; never keep that.
        if board.contains(pasteboardTypes: ["org.nspasteboard.ConcealedType"]) { return }
        guard let text = board.string, text.utf16.count <= 5000, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        prefs.clips = [text] + prefs.clips.filter { $0 != text }
    }
}

private final class ClickingInputView: UIInputView, UIInputViewAudioFeedback {
    var enableInputClicksWhenVisible: Bool { true }
}
