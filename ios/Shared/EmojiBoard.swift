import CoreText
import UIKit

/// The emojis of each group that this phone can draw. Read once, away from the keys, because the list is long.
enum Emojis {
    struct Emoji { let text: String, tones: Bool }

    private(set) static var groups: [[Emoji]]?

    static func load(done: @escaping () -> Void) {
        DispatchQueue.global(qos: .userInitiated).async {
            let font = CTFontCreateWithName("AppleColorEmoji" as CFString, 20, nil)
            let all = String(decoding: Files.data("emoji", "txt"), as: UTF8.self).split(whereSeparator: \.isNewline).map { line in
                line.split(separator: " ").compactMap { item -> Emoji? in
                    let tones = item.hasSuffix("+")
                    let text = String(tones ? item.dropLast() : item)
                    return drawable(text, font) ? Emoji(text: text, tones: tones) : nil
                }
            }
            DispatchQueue.main.async { groups = all; done() }
        }
    }

    /// Newer emojis are empty boxes, or fall apart into several pictures, on older versions of iOS.
    private static func drawable(_ s: String, _ font: CTFont) -> Bool {
        let line = CTLineCreateWithAttributedString(NSAttributedString(string: s, attributes: [.init(kCTFontAttributeName as String): font]))
        guard CTLineGetGlyphCount(line) == 1, let run = (CTLineGetGlyphRuns(line) as? [CTRun])?.first else { return false }
        let used = (CTRunGetAttributes(run) as NSDictionary)[kCTFontAttributeName as String]
        guard let used = used else { return false }
        return (CTFontCopyPostScriptName(used as! CTFont) as String).contains("AppleColorEmoji")
    }

    /// The emoji itself and its five skin tones.
    static func tones(_ emoji: String) -> [Emoji] {
        let parts = Array(emoji.unicodeScalars)
        var rest = parts.dropFirst()
        if rest.first?.value == 0xFE0F { rest = rest.dropFirst() }
        return [Emoji(text: emoji, tones: false)] + (0x1F3FB...0x1F3FF).map { (tone: UInt32) in
            var s = String.UnicodeScalarView()
            s.append(parts[0])
            s.append(Unicode.Scalar(tone)!)
            s.append(contentsOf: rest)
            return Emoji(text: String(s), tones: false)
        }
    }
}

/// All emojis in groups, in the place of the keys.
final class EmojiBoard: UIView, UICollectionViewDataSource, UICollectionViewDelegateFlowLayout {
    private final class Cell: UICollectionViewCell {
        let label = UILabel()
        override init(frame: CGRect) {
            super.init(frame: frame)
            label.font = .systemFont(ofSize: 29)
            label.textAlignment = .center
            label.frame = contentView.bounds
            label.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            contentView.addSubview(label)
            let back = UIView()
            back.layer.cornerRadius = 9
            selectedBackgroundView = back
        }
        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError() }
    }

    var onEmoji: (String) -> Void = { _ in }
    var onDelete: () -> Void = {}
    var onLetters: () -> Void = {}

    private let palette: Palette
    private let recent: () -> [String]
    private var shown: [Emojis.Emoji] = []
    /// 0 is the group of the emojis used last, the others are the lines of the list.
    private var group: Int
    private var backTo: CGPoint? // where the group was, while skin tones are shown
    private var tabs: [UIButton] = []
    private var again: Timer?
    private let empty = UILabel()
    private let grid: UICollectionView

    init(palette: Palette, recent: @escaping () -> [String]) {
        self.palette = palette
        self.recent = recent
        group = recent().isEmpty ? 1 : 0
        let layout = UICollectionViewFlowLayout()
        layout.minimumLineSpacing = 0
        layout.minimumInteritemSpacing = 0
        grid = UICollectionView(frame: .zero, collectionViewLayout: layout)
        super.init(frame: .zero)
        grid.backgroundColor = .clear
        grid.showsVerticalScrollIndicator = false
        grid.register(Cell.self, forCellWithReuseIdentifier: "e")
        grid.dataSource = self
        grid.delegate = self
        grid.addGestureRecognizer(UILongPressGestureRecognizer(target: self, action: #selector(long)))
        empty.text = tr("emoji_none")
        empty.font = .systemFont(ofSize: 14)
        empty.textColor = UIColor(argb: palette.faint)
        empty.textAlignment = .center

        func wide(_ b: UIButton) {
            b.backgroundColor = UIColor(argb: palette.special)
            b.layer.cornerRadius = 9
            b.tintColor = UIColor(argb: palette.ink)
            b.setTitleColor(UIColor(argb: palette.ink), for: .normal)
        }
        let letters = UIButton(type: .system)
        letters.setTitle("ABC", for: .normal)
        letters.titleLabel?.font = .boldSystemFont(ofSize: 14)
        letters.accessibilityLabel = tr("back_to_keys")
        letters.addAction(UIAction { [weak self] _ in self?.onLetters() }, for: .touchUpInside)
        wide(letters)
        let delete = UIButton(type: .system)
        delete.setImage(UIImage(systemName: "delete.left"), for: .normal)
        delete.accessibilityLabel = tr("delete")
        // Deletes at once, and goes on while it is held.
        delete.addAction(UIAction { [weak self] _ in
            self?.onDelete()
            self?.wait(0.4)
        }, for: .touchDown)
        delete.addAction(UIAction { [weak self] _ in self?.again?.invalidate() }, for: [.touchUpInside, .touchUpOutside, .touchCancel])
        wide(delete)

        let names = tr("emoji_groups").split(separator: ",").map(String.init)
        tabs = ["🕘", "😀", "🐻", "🍔", "🚗", "⚽", "💡", "❤️", "🏁"].enumerated().map { i, icon in
            let b = UIButton(type: .custom)
            b.setTitle(icon, for: .normal)
            b.titleLabel?.font = .systemFont(ofSize: 17)
            b.layer.cornerRadius = 9
            b.accessibilityLabel = i < names.count ? names[i] : icon
            b.addAction(UIAction { [weak self] _ in self?.open(i) }, for: .touchUpInside)
            return b
        }
        let middle = UIStackView(arrangedSubviews: tabs)
        middle.distribution = .fillEqually
        let bar = UIStackView(arrangedSubviews: [letters, middle, delete])
        bar.spacing = 4
        for v in [grid, empty, bar] as [UIView] { v.translatesAutoresizingMaskIntoConstraints = false; addSubview(v) }
        NSLayoutConstraint.activate([
            grid.topAnchor.constraint(equalTo: topAnchor), grid.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 4),
            grid.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -4), grid.bottomAnchor.constraint(equalTo: bar.topAnchor, constant: -2),
            empty.centerXAnchor.constraint(equalTo: grid.centerXAnchor), empty.centerYAnchor.constraint(equalTo: grid.centerYAnchor),
            bar.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 4), bar.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -4),
            bar.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -4), bar.heightAnchor.constraint(equalToConstant: 34),
            letters.widthAnchor.constraint(equalToConstant: 48), delete.widthAnchor.constraint(equalToConstant: 48),
        ])
        open(group)
        if Emojis.groups == nil { Emojis.load { [weak self] in self.map { $0.open($0.group) } } }
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError() }

    private func wait(_ seconds: TimeInterval) {
        again?.invalidate()
        again = Timer.scheduledTimer(withTimeInterval: seconds, repeats: false) { [weak self] _ in
            guard let self = self, self.window != nil else { return }
            self.onDelete()
            self.wait(0.06)
        }
    }

    private func open(_ next: Int, at offset: CGPoint = .zero) {
        group = next
        backTo = nil
        for (i, tab) in tabs.enumerated() {
            tab.backgroundColor = i == next ? UIColor(argb: palette.pressed) : .clear
            tab.isSelected = i == next
        }
        show(next == 0 ? recent().map { Emojis.Emoji(text: $0, tones: false) } : Emojis.groups.flatMap { next - 1 < $0.count ? $0[next - 1] : nil } ?? [])
        grid.layoutIfNeeded()
        grid.setContentOffset(offset, animated: false)
    }

    private func show(_ list: [Emojis.Emoji]) {
        shown = list
        grid.reloadData()
        empty.isHidden = !(group == 0 && list.isEmpty)
    }

    @objc private func long(_ press: UILongPressGestureRecognizer) {
        guard press.state == .began, let i = grid.indexPathForItem(at: press.location(in: grid)), shown[i.item].tones else { return }
        let offset = grid.contentOffset
        show(Emojis.tones(shown[i.item].text))
        backTo = offset
        grid.setContentOffset(.zero, animated: false)
    }

    func collectionView(_ v: UICollectionView, numberOfItemsInSection section: Int) -> Int { shown.count }

    func collectionView(_ v: UICollectionView, cellForItemAt i: IndexPath) -> UICollectionViewCell {
        let cell = v.dequeueReusableCell(withReuseIdentifier: "e", for: i) as! Cell
        cell.label.text = shown[i.item].text
        cell.selectedBackgroundView?.backgroundColor = UIColor(argb: palette.pressed)
        cell.isAccessibilityElement = true
        cell.accessibilityLabel = shown[i.item].text
        cell.accessibilityTraits = .keyboardKey
        return cell
    }

    func collectionView(_ v: UICollectionView, layout: UICollectionViewLayout, sizeForItemAt i: IndexPath) -> CGSize {
        CGSize(width: floor(v.bounds.width / max(1, floor(v.bounds.width / 43)) * 100) / 100, height: 44)
    }

    func collectionView(_ v: UICollectionView, didSelectItemAt i: IndexPath) {
        v.deselectItem(at: i, animated: true)
        onEmoji(shown[i.item].text)
        if let offset = backTo { open(group, at: offset) }
    }
}
