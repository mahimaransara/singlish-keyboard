import UIKit

/// What is shown instead of the keys.
enum Sheet { case none, emoji, clipboard, tools, shortcuts, gestures, words, themes, settings, about }

protocol PanelActions: AnyObject {
    var hasFullAccess: Bool { get }
    func onLanguage()
    func onPaste(_ text: String)
    func onSuggestion(_ text: String)
    func onEmoji(_ emoji: String)
    func onDelete()
    /// Reads what was copied last, when iOS allows it.
    func readClipboard()
    /// A setting changed inside the keyboard.
    func onChanged()
    func savedWords() -> [String]
    func removeWord(_ text: String)
}

/// Moving colours stay still where they would cost too much.
func canAnimate() -> Bool { !UIAccessibility.isReduceMotionEnabled && !ProcessInfo.processInfo.isLowPowerModeEnabled }

/// The colours or photo behind the keyboard.
final class Backdrop: UIView {
    private let palette: Palette
    private let gradient = CAGradientLayer()
    private let photo: UIImageView?
    private let tint: UIView?

    var pictureOpacity: Int { didSet { photo?.alpha = CGFloat(pictureOpacity) / 100 } }

    init(palette: Palette, picture: UIImage?, opacity: Int) {
        self.palette = palette
        pictureOpacity = opacity
        photo = picture.map { UIImageView(image: $0) }
        tint = picture.map { _ in UIView() }
        super.init(frame: .zero)
        clipsToBounds = true
        isUserInteractionEnabled = false
        layer.addSublayer(gradient)
        if let c = palette.moving {
            // Forwards, backwards and forwards again, so it can move without a seam.
            let all = c + c.dropLast().reversed() + c.dropFirst()
            gradient.colors = all.map { UIColor(argb: $0).cgColor }
            gradient.startPoint = .zero
            gradient.endPoint = CGPoint(x: 1, y: 1)
        } else {
            gradient.colors = [palette.back, palette.back2].map { UIColor(argb: $0).cgColor }
        }
        if let p = photo, let t = tint {
            p.contentMode = .scaleAspectFill
            p.alpha = CGFloat(opacity) / 100
            // The bar has no keys behind its icons, so it needs its own tint to stay readable.
            t.backgroundColor = UIColor(argb: palette.back & 0xFF_FFFF | 0x9900_0000)
            addSubview(p)
            addSubview(t)
        }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        let (w, h) = (bounds.width, bounds.height)
        gradient.frame = palette.moving == nil ? bounds : CGRect(x: 0, y: 0, width: w * 4.8, height: h * 4.8)
        CATransaction.commit()
        photo?.frame = bounds
        tint?.frame = CGRect(x: 0, y: 0, width: w, height: 44)
        drift()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        drift()
    }

    /// The system moves the colours by itself, so this costs the keyboard nothing.
    private func drift() {
        gradient.removeAnimation(forKey: "drift")
        guard palette.moving != nil, photo == nil, window != nil, canAnimate() else { return }
        let move = CABasicAnimation(keyPath: "transform.translation")
        move.fromValue = CGSize(width: -bounds.width * 3.2, height: -bounds.height * 3.2)
        move.toValue = CGSize.zero
        move.duration = 24
        move.repeatCount = .infinity
        gradient.add(move, forKey: "drift")
    }
}

/// The whole keyboard: a small bar on top, and below it the keys or one of the sheets.
final class Panel: UIView, UIInputViewAudioFeedback {
    weak var actions: PanelActions?
    let keys: KeyboardView
    let backdrop: Backdrop
    let lying: Bool

    private let prefs: Prefs
    private let palette: Palette
    private let font: SinhalaFont
    private let list = UIStackView()
    private let scroll = UIScrollView()
    private let body = UIView()
    private let bar = UIStackView()
    private var board: EmojiBoard? // made when it is opened, and dropped when it is closed, because keyboards get little memory
    private var chips: [UIButton] = []
    private var tools: [UIView] = []
    private let language = UIButton(type: .custom)
    private var marks: [(button: UIButton, icon: String, name: String, sheets: [Sheet])] = []
    private(set) var sheet = Sheet.none

    var enableInputClicksWhenVisible: Bool { true }

    static func height(_ keys: KeyboardView) -> CGFloat { keys.bodyHeight + 44 }
    var panelHeight: CGFloat { Self.height(keys) }

    init(prefs: Prefs, dark: Bool, lying: Bool, screenHeight: CGFloat, globe: Bool, hint: @escaping (String) -> String?) {
        self.prefs = prefs
        self.lying = lying
        palette = prefs.palette(dark: dark)
        font = prefs.font
        let picture = prefs.pictureFile.flatMap { UIImage(contentsOfFile: $0.path) }
        backdrop = Backdrop(palette: palette, picture: picture, opacity: prefs.pictureOpacity)
        keys = KeyboardView(prefs: prefs, palette: palette, seeThrough: picture != nil, lying: lying, screenHeight: screenHeight, globe: globe, hint: hint)
        super.init(frame: .zero)

        let logo = button("MR") { [weak self] in self?.toggle(.about) }
        logo.titleLabel?.font = .boldSystemFont(ofSize: 12)
        logo.setTitleColor(color(palette.onAccent), for: .normal)
        logo.backgroundColor = color(palette.accent)
        logo.layer.cornerRadius = 9
        logo.accessibilityLabel = tr("about")
        language.layer.cornerRadius = 14
        language.layer.borderWidth = 1.2
        language.layer.borderColor = color(palette.faint).cgColor
        language.setTitleColor(color(palette.ink), for: .normal)
        language.accessibilityLabel = tr("switch_language")
        language.addAction(UIAction { [weak self] _ in self?.actions?.onLanguage() }, for: .touchUpInside)

        func mark(_ icon: String, _ name: String, _ sheets: [Sheet]) -> UIButton {
            let b = button(nil) { [weak self] in self?.toggle(sheets[0], or: sheets) }
            marks.append((b, icon, name, sheets))
            return b
        }
        let emoji = mark("face.smiling", "emoji", [.emoji])
        let clipboard = mark("doc.on.clipboard", "clipboard", [.clipboard])
        clipboard.isHidden = !prefs.on("clipboard")
        let more = mark("square.grid.2x2", "tools", [.tools, .shortcuts, .gestures, .words, .themes])
        let settings = mark("slider.horizontal.3", "settings", [.settings])
        let space = UIView()
        tools = [language, emoji, clipboard, more, space, settings]
        chips = (0..<3).map { _ in
            let b = button("") {}
            b.addAction(UIAction { [weak self, weak b] _ in
                if let text = b?.title(for: .normal) { self?.actions?.onSuggestion(text) }
            }, for: .touchUpInside)
            b.titleLabel?.font = font.font(18) ?? .systemFont(ofSize: 17)
            b.titleLabel?.lineBreakMode = .byTruncatingTail
            b.isHidden = true
            return b
        }
        let words = UIStackView(arrangedSubviews: chips)
        words.distribution = .fillEqually
        words.spacing = 4
        words.isHidden = true
        suggestions = words

        bar.alignment = .center
        bar.isLayoutMarginsRelativeArrangement = true
        bar.directionalLayoutMargins = .init(top: 0, leading: 7, bottom: 0, trailing: 4)
        for v in [logo] + tools + [words] { bar.addArrangedSubview(v) }
        bar.setCustomSpacing(6, after: logo)
        func size(_ v: UIView, _ w: CGFloat, _ h: CGFloat) {
            // Narrow phones may squeeze the buttons a little.
            let wide = v.widthAnchor.constraint(equalToConstant: w)
            wide.priority = .init(900)
            NSLayoutConstraint.activate([wide, v.heightAnchor.constraint(equalToConstant: h)])
        }
        size(logo, 34, 28)
        size(language, 62, 28)
        for b in [emoji, clipboard, more, settings] { size(b, 46, 44) }
        words.heightAnchor.constraint(equalToConstant: 44).isActive = true
        space.setContentHuggingPriority(.init(1), for: .horizontal)

        list.axis = .vertical
        scroll.addSubview(list)
        scroll.isHidden = true
        scroll.alwaysBounceVertical = true
        for v in [backdrop, bar, body] as [UIView] { pin(v, to: self) }
        body.addSubview(keys)
        body.addSubview(scroll)
        for v in [keys, scroll, list] as [UIView] { v.translatesAutoresizingMaskIntoConstraints = false }
        let guide = safeAreaLayoutGuide // lying on its side, a phone can have the camera beside the keys
        NSLayoutConstraint.activate([
            backdrop.topAnchor.constraint(equalTo: topAnchor), backdrop.bottomAnchor.constraint(equalTo: bottomAnchor),
            backdrop.leadingAnchor.constraint(equalTo: leadingAnchor), backdrop.trailingAnchor.constraint(equalTo: trailingAnchor),
            bar.topAnchor.constraint(equalTo: topAnchor), bar.heightAnchor.constraint(equalToConstant: 44),
            bar.leadingAnchor.constraint(equalTo: guide.leadingAnchor), bar.trailingAnchor.constraint(equalTo: guide.trailingAnchor),
            body.topAnchor.constraint(equalTo: bar.bottomAnchor), body.heightAnchor.constraint(equalToConstant: keys.bodyHeight),
            body.leadingAnchor.constraint(equalTo: guide.leadingAnchor), body.trailingAnchor.constraint(equalTo: guide.trailingAnchor),
            keys.topAnchor.constraint(equalTo: body.topAnchor), keys.bottomAnchor.constraint(equalTo: body.bottomAnchor),
            keys.leadingAnchor.constraint(equalTo: body.leadingAnchor), keys.trailingAnchor.constraint(equalTo: body.trailingAnchor),
            scroll.topAnchor.constraint(equalTo: body.topAnchor), scroll.bottomAnchor.constraint(equalTo: body.bottomAnchor),
            scroll.leadingAnchor.constraint(equalTo: body.leadingAnchor), scroll.trailingAnchor.constraint(equalTo: body.trailingAnchor),
            list.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor), list.bottomAnchor.constraint(equalTo: scroll.contentLayoutGuide.bottomAnchor),
            list.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor), list.trailingAnchor.constraint(equalTo: scroll.contentLayoutGuide.trailingAnchor),
            list.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor),
        ])
        refreshMarks()
        showLanguage(true)
    }

    private var suggestions = UIStackView()

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    private func pin(_ v: UIView, to parent: UIView) {
        v.translatesAutoresizingMaskIntoConstraints = false
        parent.addSubview(v)
    }

    private func color(_ c: UInt32) -> UIColor { UIColor(argb: c) }

    private func button(_ title: String?, _ action: @escaping () -> Void) -> UIButton {
        let b = UIButton(type: .system)
        b.setTitle(title, for: .normal)
        b.tintColor = color(palette.ink)
        b.setTitleColor(color(palette.ink), for: .normal)
        b.addAction(UIAction { _ in action() }, for: .touchUpInside)
        return b
    }

    private func label(_ text: String, _ size: CGFloat, _ c: UInt32, bold: Bool = false, lines: Int = 0) -> UILabel {
        let l = UILabel()
        l.text = text
        l.font = .systemFont(ofSize: size, weight: bold ? .bold : .regular)
        l.textColor = color(c)
        l.numberOfLines = lines
        return l
    }

    func playSeason() {
        guard canAnimate(), let season = Season.now() else { return }
        let v = SeasonView(season)
        v.frame = body.bounds
        v.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        body.addSubview(v)
    }

    func showLanguage(_ singlish: Bool) {
        keys.singlish = singlish
        language.setTitle(singlish ? "සිංහල" : "English", for: .normal)
        language.titleLabel?.font = (singlish ? font.font(15) : nil) ?? .systemFont(ofSize: 14, weight: .semibold)
    }

    /// While a word is being typed the suggestions take the place of the buttons.
    func showSuggestions(_ words: [String]) {
        let show = !words.isEmpty && sheet == .none
        for (i, chip) in chips.enumerated() {
            let visible = show && i < words.count
            if visible, chip.title(for: .normal) != words[i] {
                UIView.performWithoutAnimation { chip.setTitle(words[i], for: .normal); chip.layoutIfNeeded() }
            }
            chip.isHidden = !visible
        }
        guard suggestions.isHidden == show else { return }
        suggestions.isHidden = !show
        for v in tools { v.isHidden = show }
        if !show { marks[1].button.isHidden = !prefs.on("clipboard") }
    }

    private func toggle(_ next: Sheet, or same: [Sheet]? = nil) { show((same ?? [next]).contains(sheet) ? .none : next) }

    private func refreshMarks() {
        let look = UIImage.SymbolConfiguration(pointSize: 18)
        for m in marks {
            let on = m.sheets.contains(sheet)
            m.button.setImage(UIImage(systemName: on ? "keyboard" : m.icon, withConfiguration: look), for: .normal)
            m.button.accessibilityLabel = tr(on ? "back_to_keys" : m.name)
        }
    }

    func show(_ next: Sheet) {
        sheet = next
        keys.releaseAll()
        keys.isHidden = next != .none
        scroll.isHidden = next == .none || next == .emoji
        board?.removeFromSuperview()
        board = nil
        refreshMarks()
        for v in list.arrangedSubviews { v.removeFromSuperview() }
        if next == .none { return }
        showSuggestions([])
        switch next {
        case .emoji: openBoard()
        case .clipboard: actions?.readClipboard(); fillClipboard()
        case .shortcuts: fillShortcuts()
        case .gestures: title("gestures_short"); Prefs.movements.forEach(addToggle)
        case .words: fillWords()
        case .themes: fillThemes()
        case .settings: fillSettings()
        case .about: fillAbout()
        case .tools, .none: fillTools()
        }
        scroll.setContentOffset(.zero, animated: false)
        let v: UIView = board ?? scroll
        v.alpha = 0
        UIView.animate(withDuration: 0.14) { v.alpha = 1 }
    }

    private func openBoard() {
        let b = EmojiBoard(palette: palette) { [prefs] in prefs.recentEmojis }
        b.onEmoji = { [weak self] in self?.actions?.onEmoji($0) }
        b.onDelete = { [weak self] in self?.actions?.onDelete() }
        b.onLetters = { [weak self] in self?.show(.none) }
        b.frame = body.bounds
        b.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        body.addSubview(b)
        board = b
    }

    // ---- the parts of a sheet ----

    private func title(_ key: String) { add(label(tr(key), 13, palette.faint, bold: true), top: 8, bottom: 2) }
    private func note(_ key: String) { add(label(tr(key), 14, palette.ink), top: 10, bottom: 8) }

    private func add(_ v: UIView, top: CGFloat, bottom: CGFloat, side: CGFloat = 14) {
        let box = UIStackView(arrangedSubviews: [v])
        box.isLayoutMarginsRelativeArrangement = true
        box.directionalLayoutMargins = .init(top: top, leading: side, bottom: bottom, trailing: side)
        list.addArrangedSubview(box)
    }

    private func tile(_ image: UIImage?, _ name: String, chosen: Bool = false, _ action: @escaping () -> Void) -> UIView {
        let picture = UIImageView(image: image)
        picture.contentMode = .scaleAspectFit
        picture.tintColor = color(palette.ink)
        picture.heightAnchor.constraint(equalToConstant: 24).isActive = true
        let text = label(name, 12, palette.ink, lines: 1)
        text.textAlignment = .center
        text.adjustsFontSizeToFitWidth = true
        text.minimumScaleFactor = 0.7
        let stack = UIStackView(arrangedSubviews: [picture, text])
        stack.axis = .vertical
        stack.spacing = 4
        let b = UIButton(type: .custom)
        b.backgroundColor = color(palette.key)
        b.layer.cornerRadius = 12
        b.layer.borderWidth = chosen ? 2 : 0
        b.layer.borderColor = color(palette.accent).cgColor
        b.accessibilityLabel = name
        b.accessibilityTraits = chosen ? [.button, .selected] : .button
        b.addAction(UIAction { _ in action() }, for: .touchUpInside)
        stack.isUserInteractionEnabled = false
        pin(stack, to: b)
        NSLayoutConstraint.activate([
            stack.topAnchor.constraint(equalTo: b.topAnchor, constant: 8), stack.bottomAnchor.constraint(equalTo: b.bottomAnchor, constant: -7),
            stack.leadingAnchor.constraint(equalTo: b.leadingAnchor, constant: 3), stack.trailingAnchor.constraint(equalTo: b.trailingAnchor, constant: -3),
        ])
        return b
    }

    private func tiles(_ perRow: Int, _ all: [UIView]) {
        for start in stride(from: 0, to: all.count, by: perRow) {
            var row = Array(all[start..<min(start + perRow, all.count)])
            while row.count < perRow { row.append(UIView()) }
            let line = UIStackView(arrangedSubviews: row)
            line.distribution = .fillEqually
            line.spacing = 8
            add(line, top: 4, bottom: 4, side: 8)
        }
    }

    private func choice(_ names: [String], _ chosen: Int, _ change: @escaping (Int) -> Void) {
        let c = UISegmentedControl(items: names)
        c.selectedSegmentIndex = chosen
        c.selectedSegmentTintColor = color(palette.accent)
        c.setTitleTextAttributes([.foregroundColor: color(palette.ink)], for: .normal)
        c.setTitleTextAttributes([.foregroundColor: color(palette.onAccent)], for: .selected)
        c.apportionsSegmentWidthsByContent = true
        c.addAction(UIAction { [weak self, weak c] _ in
            guard let i = c?.selectedSegmentIndex else { return }
            change(i)
            self?.actions?.onChanged()
        }, for: .valueChanged)
        add(c, top: 4, bottom: 6)
    }

    private func addToggle(_ t: Prefs.Toggle) {
        let blocked = t.needsFull && actions?.hasFullAccess == false
        let about = blocked ? tr("needs_full") : t.note.map(tr)
        let words = UIStackView(arrangedSubviews: [label(tr(t.key), 16, palette.ink)] + (about.map { [label($0, 13, palette.faint)] } ?? []))
        words.axis = .vertical
        let s = UISwitch()
        s.isOn = prefs.on(t.key)
        s.onTintColor = color(palette.accent)
        s.accessibilityLabel = tr(t.key)
        s.setContentHuggingPriority(.required, for: .horizontal)
        s.setContentCompressionResistancePriority(.required, for: .horizontal)
        s.addAction(UIAction { [weak self, weak s] _ in
            guard let self = self, let s = s else { return }
            self.prefs.set(t.key, s.isOn)
            self.actions?.onChanged()
        }, for: .valueChanged)
        let row = UIStackView(arrangedSubviews: [words, s])
        row.alignment = .center
        row.spacing = 10
        add(row, top: 7, bottom: 7)
    }

    /// One line of a sheet.
    private func entry(_ text: String, note: String? = nil, remove: (() -> Void)? = nil, _ action: @escaping () -> Void) {
        let b = UIButton(type: .custom)
        b.accessibilityLabel = note.map { text + ", " + $0 } ?? text
        b.addAction(UIAction { _ in action() }, for: .touchUpInside)
        let first = label(text, 16, palette.ink, bold: note != nil, lines: note == nil ? 2 : 1)
        let line = UIStackView(arrangedSubviews: [first])
        line.isUserInteractionEnabled = false
        if let note = note {
            first.widthAnchor.constraint(equalToConstant: 84).isActive = true
            line.addArrangedSubview(label(note, 16, palette.ink, lines: 1))
        }
        pin(line, to: b)
        NSLayoutConstraint.activate([
            b.heightAnchor.constraint(greaterThanOrEqualToConstant: 46),
            line.topAnchor.constraint(equalTo: b.topAnchor, constant: 4), line.bottomAnchor.constraint(equalTo: b.bottomAnchor, constant: -4),
            line.leadingAnchor.constraint(equalTo: b.leadingAnchor), line.trailingAnchor.constraint(equalTo: b.trailingAnchor),
        ])
        guard let remove = remove else { return add(b, top: 0, bottom: 0) }
        let x = button(nil, remove)
        x.setImage(UIImage(systemName: "xmark"), for: .normal)
        x.accessibilityLabel = tr("delete") + " " + text
        x.widthAnchor.constraint(equalToConstant: 46).isActive = true
        add(UIStackView(arrangedSubviews: [b, x]), top: 0, bottom: 0)
    }

    private func wideButton(_ key: String, _ action: @escaping () -> Void) {
        let b = button(tr(key), action)
        b.setTitleColor(color(palette.accent), for: .normal)
        b.heightAnchor.constraint(equalToConstant: 46).isActive = true
        add(b, top: 0, bottom: 0)
    }

    // ---- the sheets ----

    private func fillTools() {
        title("arrange")
        let now = prefs.arrange(lying: lying)
        tiles(5, Arrange.allCases.map { a in
            tile(Self.picture(of: a), tr("arrange_" + a.rawValue), chosen: a == now) { [weak self] in
                guard let self = self else { return }
                self.prefs.setArrange(a, lying: self.lying)
                self.show(.none)
                self.actions?.onChanged()
            }
        })
        title("tools")
        func tool(_ icon: String, _ name: String, _ sheet: Sheet) -> UIView {
            tile(UIImage(systemName: icon), tr(name)) { [weak self] in self?.show(sheet) }
        }
        tiles(5, [
            tool("bolt", "use_shortcuts", .shortcuts), tool("hand.draw", "gestures_short", .gestures), tool("text.book.closed", "words_short", .words),
            tool("paintpalette", "themes", .themes), tool("slider.horizontal.3", "settings", .settings),
        ])
    }

    /// A tiny keyboard that shows where the keys go.
    private static func picture(of a: Arrange) -> UIImage {
        let (w, h): (CGFloat, CGFloat) = (34, 24)
        return UIGraphicsImageRenderer(size: CGSize(width: w, height: h)).image { _ in
            let gap: CGFloat = a == .split ? w * 0.28 : 0
            let span: CGFloat = a == .full || a == .split ? w : w * 0.58
            let start: CGFloat = a == .right ? w - span : a == .middle ? (w - span) / 2 : 0
            let cell = (span - gap) / 6
            for y in 0..<3 {
                for x in 0..<6 {
                    let left: CGFloat = start + CGFloat(x) * cell + (x >= 3 ? gap : 0)
                    let r = CGRect(x: left + 0.6, y: CGFloat(y) * h / 3 + 1, width: cell - 1.2, height: h / 3 - 2)
                    UIBezierPath(roundedRect: r, cornerRadius: 1).fill()
                }
            }
        }.withRenderingMode(.alwaysTemplate)
    }

    private func fillShortcuts() {
        title("shortcuts")
        if prefs.shortcuts.isEmpty { note("shortcuts_empty") }
        for s in prefs.shortcuts {
            entry(s.short, note: s.full) { [weak self] in self?.actions?.onPaste(s.full); self?.show(.none) }
        }
        note("in_app")
    }

    private func fillWords() {
        title("words")
        let words = actions?.savedWords() ?? []
        if words.isEmpty { note("words_empty") }
        for w in words.prefix(60) {
            entry(w, remove: { [weak self] in self?.actions?.removeWord(w); self?.show(.words) }, { [weak self] in
                self?.actions?.onPaste(w + " ")
                self?.show(.none)
            })
        }
        note("in_app")
    }

    private func fillThemes() {
        for group in Theme.Group.allCases {
            title("theme_\(group.rawValue)_group")
            tiles(4, Theme.allCases.filter { $0.group == group }.map { t in
                tile(Self.swatch(t), tr("theme_" + t.rawValue), chosen: t == prefs.theme) { [weak self] in
                    self?.prefs.theme = t
                    self?.actions?.onChanged()
                }
            })
        }
    }

    static func swatch(_ t: Theme) -> UIImage {
        let size = CGSize(width: 52, height: 24)
        return UIGraphicsImageRenderer(size: size).image { c in
            let p = t.palette ?? .light
            UIBezierPath(roundedRect: CGRect(origin: .zero, size: size), cornerRadius: 7).addClip()
            let colors = (p.moving ?? [p.back, p.back2]).map { UIColor(argb: $0).cgColor }
            if let g = CGGradient(colorsSpace: nil, colors: colors as CFArray, locations: nil) {
                c.cgContext.drawLinearGradient(g, start: .zero, end: CGPoint(x: p.moving == nil ? 0 : 52, y: 24), options: [])
            }
            if t == .phone { // half light, half dark
                UIColor(argb: Palette.darkOne.back).setFill()
                c.fill(CGRect(x: 26, y: 0, width: 26, height: 24))
            }
            for i in 0..<4 {
                let q = t == .phone && i > 1 ? .darkOne : p
                UIColor(argb: i == 3 ? q.accent : q.key).setFill()
                UIBezierPath(roundedRect: CGRect(x: 6 + CGFloat(i) * 10.5, y: 8, width: 8.5, height: 9), cornerRadius: 2).fill()
            }
        }.withRenderingMode(.alwaysOriginal)
    }

    private func fillSettings() {
        title("extra_row")
        choice(ExtraRow.allCases.map { tr("row_" + $0.rawValue) }, ExtraRow.allCases.firstIndex(of: prefs.extraRow) ?? 0) { [prefs] in prefs.extraRow = ExtraRow.allCases[$0] }
        title("sinhala_font")
        choice(["iOS", "යල්දෙවි", "අභය", "ගැමුණු"], SinhalaFont.allCases.firstIndex(of: prefs.font) ?? 0) { [prefs] in prefs.font = SinhalaFont.allCases[$0] }
        title("typing")
        (Prefs.typing + Prefs.movements + [Prefs.clipboard]).forEach(addToggle)
        title("key_press")
        Prefs.press.forEach(addToggle)
        note("in_app")
    }

    private func fillClipboard() {
        if actions?.hasFullAccess == false { note("needs_full") }
        let clips = prefs.clips
        if clips.isEmpty { return note("clipboard_empty") }
        for text in clips {
            entry(text, remove: { [weak self] in
                guard let self = self else { return }
                self.prefs.clips = self.prefs.clips.filter { $0 != text }
                self.show(.clipboard)
            }, { [weak self] in self?.actions?.onPaste(text); self?.show(.none) })
        }
        wideButton("clear_all") { [weak self] in self?.prefs.clips = []; self?.show(.clipboard) }
    }

    private func fillAbout() {
        add(label(About.name + " " + About.version, 18, palette.ink, bold: true), top: 12, bottom: 0)
        add(label(About.copyright + "\ngithub.com/mahimaransara", 14, palette.faint), top: 2, bottom: 6)
        note("privacy")
        note("in_app")
    }
}
