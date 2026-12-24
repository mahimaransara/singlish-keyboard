import UIKit

enum Shift { case off, once, locked }
enum Gesture { case capital, deleteWord, hide }

protocol KeyboardViewListener: AnyObject {
    func onKey(_ key: Key)
    func onGesture(_ gesture: Gesture, _ key: Key)
    func onCursor(_ step: Int)
}

/// Draws the keys in one plain view, which keeps memory and start-up time low.
final class KeyboardView: UIView {
    private final class Box {
        let key: Key, touch: CGRect, face: CGRect
        init(_ key: Key, _ touch: CGRect, _ face: CGRect) { (self.key, self.touch, self.face) = (key, touch, face) }
    }

    /// Lets VoiceOver and tests find a key, although the keys are only drawn.
    private final class Spoken: UIAccessibilityElement {
        var press: () -> Void = {}
        override func accessibilityActivate() -> Bool { press(); return true }
    }

    weak var listener: KeyboardViewListener?
    var keyOpacity: Int { didSet { setNeedsDisplay() } }
    var page = Page.letters { didSet { if page != oldValue { rebuild() } } }
    var shift = Shift.off { didSet { if shift != oldValue { setNeedsDisplay(); speak() } } }
    var singlish = true { didSet { if singlish != oldValue { setNeedsDisplay() } } }

    /// Placed over the globe key by the keyboard, because only a real button can open the list of keyboards.
    var globe: UIView? { didSet { oldValue?.removeFromSuperview(); globe.map(addSubview); setNeedsLayout() } }

    private let palette: Palette, seeThrough: Bool, extraRow: ExtraRow, arrange: Arrange, lying: Bool, hasGlobe: Bool
    private let font: SinhalaFont
    private let hint: (String) -> String?
    private let prefs: Prefs
    private var boxes: [Box] = []
    private var builtFor = CGSize.zero

    // One key is down at a time: a second finger finishes the first key.
    private var down: Box?
    private weak var finger: UITouch?
    private var startKey: Key?
    private var start = CGPoint.zero
    private var downTime: TimeInterval = 0
    private var hold: Timer?
    private var repeating = false, sliding = false, swiped = false
    private var slideX: CGFloat = 0
    private var textScale: CGFloat = 1

    private let buzz = UIImpactFeedbackGenerator(style: .light)

    /// The same on every page, so the keyboard does not jump. On its side a phone keeps half of the screen free.
    let bodyHeight: CGFloat
    private static let padding: CGFloat = 4

    init(prefs: Prefs, palette: Palette, seeThrough: Bool, lying: Bool, screenHeight: CGFloat, globe: Bool, hint: @escaping (String) -> String?) {
        self.prefs = prefs
        self.palette = palette
        self.seeThrough = seeThrough
        self.lying = lying
        self.hint = hint
        hasGlobe = globe
        font = prefs.font
        arrange = prefs.arrange(lying: lying)
        keyOpacity = prefs.keyOpacity
        // A phone on its side has room for one extra row only.
        extraRow = lying && prefs.extraRow == .both ? .numbers : prefs.extraRow
        let rows = 4 + 0.8 * extraRow.rows
        let room = (screenHeight * (lying ? 0.52 : 0.56) - 44) / rows
        bodyHeight = min(lying ? 42 : 54, max(room, 30)) * rows + 2 * Self.padding
        super.init(frame: .zero)
        isOpaque = false
        isMultipleTouchEnabled = true
        contentMode = .redraw
        clipsToBounds = false
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    override var intrinsicContentSize: CGSize { CGSize(width: UIView.noIntrinsicMetric, height: bodyHeight) }

    override func layoutSubviews() {
        super.layoutSubviews()
        if bounds.size != builtFor { rebuild() }
        if let box = boxes.first(where: { $0.key.code == .globe }) { globe?.frame = box.touch }
    }

    private func rebuild() {
        releaseAll()
        build()
        speak()
        setNeedsLayout()
        setNeedsDisplay()
    }

    private func build() {
        boxes = []
        builtFor = bounds.size
        let width = bounds.width
        guard width > 0 else { return }
        let rows = Layouts.rows(page, extra: extraRow, globe: hasGlobe)
        let rowHeight = (bodyHeight - 2 * Self.padding) / CGFloat(rows.count)
        let gap: CGFloat = arrange == .split ? width * (lying ? 0.3 : 0.14) : 0
        // Gathered keys are as wide as on a phone held upright, or a bit narrower than the screen.
        let span: CGFloat = arrange == .full || arrange == .split ? width : min(width * 0.82, 400)
        let left: CGFloat = arrange == .right ? width - span : arrange == .middle ? (width - span) / 2 : 0
        let unit = (span - gap) / 10
        let gapX = min(2.5, unit * 0.08), gapY: CGFloat = 4
        textScale = min(1, max(0.75, unit / 31))

        func add(_ key: Key, _ r: Int, _ from: CGFloat, _ to: CGFloat, _ first: Bool, _ last: Bool) {
            let top = Self.padding + CGFloat(r) * rowHeight
            // Edge keys also take the empty space beside them.
            let x0 = first ? left : from, x1 = last ? left + span : to
            boxes.append(Box(key, CGRect(x: x0, y: top, width: x1 - x0, height: rowHeight),
                             CGRect(x: from + gapX, y: top + gapY, width: to - from - 2 * gapX, height: rowHeight - 2 * gapY)))
        }
        for (r, keys) in rows.enumerated() {
            var weights: CGFloat = 0
            for key in keys { weights += CGFloat(key.weight) }
            var x: CGFloat = left + (span - gap - weights * unit) / 2
            let middle = left + 5 * unit
            for (i, key) in keys.enumerated() {
                let right: CGFloat = x + CGFloat(key.weight) * unit
                let first = i == 0, last = i == keys.count - 1
                if gap == 0 {
                    add(key, r, x, right, first, last)
                } else if key.code == .space { // one for each thumb
                    add(key, r, x, middle, first, false)
                    add(key, r, middle + gap, right + gap, false, last)
                } else {
                    let move: CGFloat = (x + right) / 2 > middle + 1 ? gap : 0
                    add(key, r, x + move, right + move, first, last)
                }
                x = right
            }
        }
        switch arrange {
        case .left: side(span, width, [.full, .toRight])
        case .right: side(0, left, [.full, .toLeft])
        case .middle: side(0, left, [.toLeft]); side(left + span, width, [.toRight])
        default: break
        }
    }

    /// Buttons in the empty space beside gathered keys, one above the other.
    private func side(_ left: CGFloat, _ right: CGFloat, _ codes: [Code]) {
        guard right - left >= 32 else { return }
        let x = (left + right) / 2
        let half = min((right - left) / 2 - 3, 24)
        let part = bodyHeight / CGFloat(codes.count)
        for (i, code) in codes.enumerated() {
            let y = part * (CGFloat(i) + 0.5)
            boxes.append(Box(Key(code), CGRect(x: left, y: part * CGFloat(i), width: right - left, height: part),
                             CGRect(x: x - half, y: y - 22, width: half * 2, height: 44)))
        }
    }

    /// The character this key types right now.
    func output(_ key: Key) -> String {
        page == .letters && shift != .off && key.code == .text ? key.text.uppercased() : key.text
    }

    // ---- drawing ----

    override func draw(_ rect: CGRect) {
        guard let g = UIGraphicsGetCurrentContext() else { return }
        for box in boxes { draw(box, g) }
        if let box = down, prefs.on("popup"), box.key.code == .text { drawPopup(box) }
    }

    private func drawPopup(_ box: Box) {
        let half = max(box.face.width * 0.7, 24)
        let cx = min(max(box.face.midX, half + 2), bounds.width - half - 2)
        // A view cannot draw above itself, so on the top row the letter stands as high as there is room.
        let bottom = max(box.face.minY - 3, 0)
        guard bottom > 40 else { return topPopup(output(box.key), cx, half, bottom) }
        let r = CGRect(x: cx - half, y: bottom - 52, width: half * 2, height: 52)
        UIColor(argb: palette.accent).setFill()
        UIBezierPath(roundedRect: r, cornerRadius: 12).fill()
        label(output(box.key), r.midX, r.midY, 28, palette.onAccent)
    }

    /// The pop-up of the top row is its own view, over the bar.
    private lazy var bubble: UILabel = {
        let l = UILabel()
        l.textAlignment = .center
        l.backgroundColor = UIColor(argb: palette.accent)
        l.textColor = UIColor(argb: palette.onAccent)
        l.layer.cornerRadius = 12
        l.clipsToBounds = true
        l.isAccessibilityElement = false
        addSubview(l)
        return l
    }()

    private func topPopup(_ text: String, _ cx: CGFloat, _ half: CGFloat, _ bottom: CGFloat) {
        let show = { [weak self] in
            guard let self = self, self.down != nil else { return }
            self.bubble.font = .systemFont(ofSize: 28 * self.textScale)
            self.bubble.text = text
            self.bubble.frame = CGRect(x: cx - half, y: bottom - 48, width: half * 2, height: 48)
            self.bubble.isHidden = false
        }
        DispatchQueue.main.async(execute: show) // views may not change while drawing
    }

    private func draw(_ box: Box, _ g: CGContext) {
        let key = box.key, face = box.face
        let pressed = down === box, enter = key.code == .enter
        var color = palette.special
        if pressed { color = palette.pressed } else if enter { color = palette.accent } else if key.code == .text || key.code == .space { color = palette.key }
        if seeThrough, !enter {
            // On a photo every key gets a solid colour first, so letters stay readable on bright pictures.
            let solid = Palette.blend(palette.back, color | 0xFF00_0000, Double(color >> 24) / 255)
            color = solid & 0xFF_FFFF | UInt32(255 * keyOpacity / 100) << 24
        } else if color >> 24 == 255 {
            UIColor(argb: 0x2600_0000).setFill()
            UIBezierPath(roundedRect: CGRect(x: face.minX, y: face.minY + 1, width: face.width, height: face.height + 0.5), cornerRadius: 9).fill()
        }
        UIColor(argb: color).setFill()
        UIBezierPath(roundedRect: face, cornerRadius: 9).fill()
        let ink = enter && !pressed ? palette.onAccent : palette.ink
        let c = CGPoint(x: face.midX, y: face.midY)
        switch key.code {
        case .shift: symbol(shift == .off ? "shift" : shift == .once ? "shift.fill" : "capslock.fill", c, ink)
        case .delete: symbol("delete.left", c, ink)
        case .enter: symbol("return", c, ink)
        case .globe: symbol("globe", c, ink)
        case .toLeft: symbol("chevron.left", c, ink)
        case .toRight: symbol("chevron.right", c, ink)
        case .full: symbol("arrow.left.and.right", c, ink)
        case .language: label(singlish ? "සිං" : "EN", c.x, c.y, 16, palette.ink, bold: true)
        case .space:
            if face.width > 56 { label(sliding ? "◀︎    ▶︎" : singlish ? "සිංහල" : "English", c.x, c.y, 14, palette.faint) }
        case .text:
            let out = output(key)
            let sinhala = singlish && page == .letters ? hint(out) : nil
            if let s = sinhala, face.height < 38 { // a low key: side by side
                label(out, c.x - 5, c.y, 20, palette.ink)
                label(s, c.x + min(face.width * 0.32, 14), c.y - 5, 11, palette.faint)
            } else if let s = sinhala {
                label(out, c.x, c.y + 5, 21, palette.ink)
                label(s, face.maxX - 10, face.minY + 10, 12, palette.faint)
            } else {
                label(out, c.x, c.y, 22, palette.ink)
            }
        default: label(key.text, c.x, c.y, 15, palette.ink)
        }
    }

    private func symbol(_ name: String, _ c: CGPoint, _ color: UInt32) {
        let look = UIImage.SymbolConfiguration(pointSize: 18 * textScale, weight: .regular)
        guard let image = UIImage(systemName: name, withConfiguration: look)?.withTintColor(UIColor(argb: color), renderingMode: .alwaysOriginal) else { return }
        image.draw(at: CGPoint(x: c.x - image.size.width / 2, y: c.y - image.size.height / 2))
    }

    private func label(_ s: String, _ cx: CGFloat, _ cy: CGFloat, _ size: CGFloat, _ color: UInt32, bold: Bool = false) {
        let points = size * textScale
        let sinhala = (0xD80...0xDFF).contains(s.unicodeScalars.first?.value ?? 0)
        let face = (sinhala ? font.font(points) : nil) ?? .systemFont(ofSize: points, weight: bold ? .bold : .regular)
        let text = NSAttributedString(string: s, attributes: [.font: face, .foregroundColor: UIColor(argb: color)])
        let box = text.size()
        text.draw(at: CGPoint(x: cx - box.width / 2, y: cy - box.height / 2))
    }

    // ---- touch ----

    /// The vibration and sound of a key, also for the emojis.
    func feedback() {
        if prefs.on("vibrate") { buzz.impactOccurred(); buzz.prepare() }
        if prefs.on("sound") { UIDevice.current.playInputClick() }
    }

    private func find(_ p: CGPoint) -> Box? {
        let q = CGPoint(x: min(max(p.x, 0), bounds.width - 1), y: min(max(p.y, Self.padding), bodyHeight - Self.padding - 1))
        return boxes.first { $0.touch.contains(q) }
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        for touch in touches.sorted(by: { $0.timestamp < $1.timestamp }) {
            // Fast typing: a second finger finishes the key under the first one.
            if down != nil { release(start, downTime) }
            start = touch.location(in: self)
            downTime = touch.timestamp
            guard let box = find(start) else { continue }
            down = box
            startKey = box.key
            finger = touch
            feedback()
            wait(0.4)
            setNeedsDisplay()
        }
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        if let t = finger, touches.contains(t) { move(t.location(in: self)) }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        if let t = finger, touches.contains(t) { release(t.location(in: self), t.timestamp) }
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        if let t = finger, touches.contains(t) { releaseAll() }
    }

    private func wait(_ seconds: TimeInterval) {
        hold?.invalidate()
        hold = Timer.scheduledTimer(withTimeInterval: seconds, repeats: false) { [weak self] _ in
            guard let self = self, let box = self.down, box.key.code == .delete else { return }
            self.repeating = true
            self.feedback()
            self.listener?.onKey(box.key)
            self.wait(0.05)
        }
    }

    private func move(_ p: CGPoint) {
        guard let old = down else { return }
        if startKey?.code == .space, prefs.on("space_cursor") {
            if !sliding, abs(p.x - start.x) > 14 {
                sliding = true
                slideX = p.x
                hold?.invalidate()
                setNeedsDisplay()
            }
            while sliding, abs(p.x - slideX) > 9 {
                let step = p.x > slideX ? 1 : -1
                slideX += CGFloat(step) * 9
                listener?.onCursor(step)
            }
            return
        }
        if startKey?.code == .delete, prefs.on("gestures") {
            if !repeating, p.x - start.x < -28 {
                swiped = true
                hold?.invalidate()
            }
            return
        }
        if let now = find(p), now !== old, !repeating {
            down = now
            wait(0.4)
            setNeedsDisplay()
        }
    }

    /// A quick straight movement that means something else than the key under the finger.
    private func gesture(_ p: CGPoint, _ time: TimeInterval) -> Gesture? {
        if swiped { return .deleteWord }
        guard prefs.on("gestures"), let key = startKey, time - downTime <= 0.35, let row = boxes.first?.touch.height else { return nil }
        let dx = p.x - start.x, dy = p.y - start.y
        if dy > 1.6 * row, abs(dx) < dy / 2 { return .hide }
        let letter = page == .letters && key.code == .text && ("a"..."z").contains(key.text)
        return letter && dy < -0.5 * row && abs(dx) < -dy / 2 ? .capital : nil
    }

    private func release(_ p: CGPoint, _ time: TimeInterval) {
        guard let box = down, let key = startKey else { return }
        let typed = !repeating && !sliding
        let g = typed ? gesture(p, time) : nil
        releaseAll()
        if let g = g { listener?.onGesture(g, key) } else if typed { listener?.onKey(box.key) }
    }

    func releaseAll() {
        down = nil
        startKey = nil
        finger = nil
        hold?.invalidate()
        hold = nil
        repeating = false
        sliding = false
        swiped = false
        if subviews.contains(where: { $0 is UILabel }) { bubble.isHidden = true }
        setNeedsDisplay()
    }

    // ---- VoiceOver ----

    private func speak() {
        accessibilityElements = boxes.filter { $0.key.code != .globe }.map { box in
            let e = Spoken(accessibilityContainer: self)
            e.accessibilityFrameInContainerSpace = box.touch
            e.accessibilityTraits = .keyboardKey
            e.accessibilityLabel = name(box.key)
            e.press = { [weak self] in self?.listener?.onKey(box.key) }
            return e
        } + (globe.map { [$0] } ?? [])
    }

    private func name(_ key: Key) -> String {
        switch key.code {
        case .text: return output(key)
        case .shift: return tr("shift")
        case .delete: return tr("delete")
        case .enter: return tr("enter")
        case .space: return tr("space")
        case .language: return tr("switch_language")
        case .globe: return tr("next_keyboard")
        case .letters: return tr("letters")
        case .symbols, .symbolsMore: return tr("symbols")
        case .toLeft: return tr("arrange_left")
        case .toRight: return tr("arrange_right")
        case .full: return tr("arrange_full")
        }
    }
}
