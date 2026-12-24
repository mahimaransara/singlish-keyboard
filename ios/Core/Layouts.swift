import Foundation

enum Code { case text, shift, delete, enter, space, language, globe, letters, symbols, symbolsMore, toLeft, toRight, full }

struct Key: Equatable {
    var code: Code
    var text = ""
    var weight = 1.0

    init(_ code: Code, _ text: String = "", weight: Double = 1) {
        self.code = code
        self.text = text
        self.weight = weight
    }
}

enum Page { case letters, symbols, symbolsMore }

enum ExtraRow: String, CaseIterable {
    case none, numbers, emoji, both
    var rows: Double { self == .none ? 0 : self == .both ? 2 : 1 }
}

/// Where the keys sit: across the whole width, gathered in one place, or in two halves.
enum Arrange: String, CaseIterable { case full, left, middle, right, split }

enum Layouts {
    private static func row(_ chars: String) -> [Key] { chars.map { Key(.text, String($0)) } }

    private static func bottom(_ first: Key, globe: Bool) -> [Key] {
        [first] + (globe ? [Key(.globe, weight: 1.1)] : []) + [
            Key(.language, weight: globe ? 1.2 : 1.3),
            Key(.text, ","),
            Key(.space, " ", weight: globe ? 2.9 : 3.9),
            Key(.text, "."),
            Key(.enter, weight: 1.4),
        ]
    }

    private static let delete = Key(.delete, weight: 1.5)
    private static let numbers = row("1234567890")
    private static let emoji = ["😂", "❤️", "😍", "🙏", "😊", "👍", "😭", "🔥", "🥰", "🎉"].map { Key(.text, $0) }

    /// `globe` adds the key for the next keyboard, which iPhones with a home button need.
    /// The symbol pages already have the numbers, so the extra rows are only for the letters.
    static func rows(_ page: Page, extra: ExtraRow, globe: Bool) -> [[Key]] {
        switch page {
        case .letters:
            let above: [[Key]]
            switch extra {
            case .none: above = []
            case .numbers: above = [numbers]
            case .emoji: above = [emoji]
            case .both: above = [emoji, numbers]
            }
            return above + [
                row("qwertyuiop"), row("asdfghjkl"),
                [Key(.shift, weight: 1.5)] + row("zxcvbnm") + [delete],
                bottom(Key(.symbols, "?123", weight: 1.4), globe: globe),
            ]
        case .symbols:
            return [
                row("1234567890"), row("@#%&-+()/_"),
                [Key(.symbolsMore, "=\\<", weight: 1.5)] + row("*\"':;!?") + [delete],
                bottom(Key(.letters, "abc", weight: 1.4), globe: globe),
            ]
        case .symbolsMore:
            return [
                row("~`|^•°÷×={"), row("$€£¥©®[]<>"),
                [Key(.symbols, "?123", weight: 1.5)] + row("}\\…“”‘’") + [delete],
                bottom(Key(.letters, "abc", weight: 1.4), globe: globe),
            ]
        }
    }
}
