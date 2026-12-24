import Foundation

/// Turns Singlish (English letters) into Sinhala Unicode. It follows the Android app's SinglishEngine.kt
/// and reads the same letter map, singlish_rules.json.
final class SinglishEngine {
    struct Vowel { let letter: String, sign: String }

    /// In the order of the file, for the guide.
    let vowelList: [(key: String, value: Vowel)]
    let consonantList: [(key: String, value: String)]
    let markList: [(key: String, value: String)]

    private let vowels: [String: Vowel]
    private let consonants: [String: String]
    private let marks: [String: String]
    private let maxKey: Int
    private let shBefore, shAfter, nToAnusvara, nToRetroflex, noJoinAfter, vocalicRuAfter: Set<String>

    static let separate = "|"
    static let join = "^"
    private static let hal = "\u{0dca}"
    private static let zwj = "\u{200d}"
    private static let anusvara = "\u{0d82}"

    init?(rules: Data) {
        guard let root = OrderedJSON(rules), let context = root["context_rules"] else { return nil }
        vowelList = (root["vowels"]?.pairs ?? []).compactMap { key, v in
            v.strings.count == 2 ? (key, Vowel(letter: v.strings[0], sign: v.strings[1])) : nil
        }
        consonantList = (root["consonants"]?.pairs ?? []).compactMap { key, v in v.string.map { (key, $0) } }
        markList = (root["marks"]?.pairs ?? []).compactMap { key, v in v.string.map { (key, $0) } }
        guard !vowelList.isEmpty, !consonantList.isEmpty else { return nil }
        vowels = Dictionary(uniqueKeysWithValues: vowelList.map { ($0.key, $0.value) })
        consonants = Dictionary(uniqueKeysWithValues: consonantList.map { ($0.key, $0.value) })
        marks = Dictionary(uniqueKeysWithValues: markList.map { ($0.key, $0.value) })
        func set(_ name: String) -> Set<String> { Set(context[name]?.strings ?? []) }
        shBefore = set("sh_to_Sh_before")
        shAfter = set("sh_to_Sh_after")
        nToAnusvara = set("n_to_x_before")
        nToRetroflex = set("n_to_N_before")
        noJoinAfter = set("no_join_after")
        vocalicRuAfter = set("ru_to_vocalic_after")
        maxKey = (vowelList.map(\.key) + consonantList.map(\.key) + markList.map(\.key)).map(\.count).max() ?? 1
    }

    private func isKey(_ s: String) -> Bool {
        vowels[s] != nil || consonants[s] != nil || marks[s] != nil || s == Self.separate || s == Self.join
    }

    private static func isCapital(_ s: String) -> Bool { s.count == 1 && s >= "A" && s <= "Z" && s.utf8.count == 1 }

    /// Splits a word into keys, longest match first.
    private func tokens(_ word: String) -> [String] {
        let letters = Array(word)
        var out: [String] = []
        var i = 0
        while i < letters.count {
            var key: String?
            for length in stride(from: min(maxKey, letters.count - i), to: 0, by: -1) {
                let s = String(letters[i..<(i + length)])
                if isKey(s) { key = s; break }
            }
            if key == nil {
                // A capital with no meaning of its own (M, X ...) acts as the small letter.
                let c = String(letters[i])
                let lower = Self.isCapital(c) ? c.lowercased() : ""
                key = consonants[lower] != nil || marks[lower] != nil ? lower : c
            }
            out.append(key!)
            i += key!.count
        }
        return out
    }

    func convert(_ word: String) -> String {
        var t = tokens(word)
        var out: [String] = []
        var pending: String? // last consonant, still waiting for a vowel
        var i = 0
        while i < t.count {
            let k = t[i]
            let next = i + 1 < t.count ? t[i + 1] : ""
            let previous = i > 0 ? t[i - 1] : ""
            if let consonant = consonants[k] {
                if k == "gn", !out.isEmpty || pending != nil {
                    // Inside a word gn is two letters (agni).
                    t[i] = "g"
                    t.insert("n", at: i + 1)
                    continue
                }
                var c = consonant
                let n = consonants[next] ?? ""
                if k == "sh", shBefore.contains(n) || (pending.map(shAfter.contains) ?? false && previous != Self.separate) { c = "ෂ" }
                if k == "n", nToAnusvara.contains(n), pending == nil, !out.isEmpty {
                    out.append(Self.anusvara)
                    i += 1
                    continue
                }
                if k == "n", nToRetroflex.contains(n) { c = "ණ" }
                if let before = pending {
                    out.append(Self.hal)
                    if previous == Self.join {
                        out.append(Self.zwj)
                    } else if previous != Self.separate, c == "ර" || c == "ය", !noJoinAfter.contains(before) {
                        if c == "ර", next == "u", vocalicRuAfter.contains(before) {
                            out[out.count - 1] = "ෘ"
                            pending = nil
                            i += 2
                            continue
                        }
                        out.append(Self.zwj)
                    }
                }
                out.append(c)
                pending = c
            } else if let vowel = vowels[k] {
                if pending == nil {
                    out.append(vowel.letter)
                } else if previous == Self.separate || previous == Self.join {
                    out.append(Self.hal)
                    out.append(vowel.letter)
                } else {
                    out.append(vowel.sign)
                }
                pending = nil
            } else if k == Self.separate || (k == Self.join && pending != nil) {
                // Only changes how the letters around it join.
            } else {
                if pending != nil { out.append(Self.hal) }
                pending = nil
                out.append(marks[k] ?? k)
            }
            i += 1
        }
        if pending != nil { out.append(Self.hal) }
        return out.joined()
    }

    /// The Sinhala letter to print on a key, or nil when the key has none by itself.
    func hint(_ key: String) -> String? {
        if let own = consonants[key] ?? vowels[key]?.letter ?? marks[key] { return own }
        let lower = key.lowercased()
        return lower == key ? nil : consonants[lower]
    }

    private lazy var keyOf: [Unicode.Scalar: String] = {
        var map: [Unicode.Scalar: String] = [:]
        func add(_ s: String, _ key: String) {
            if let first = s.unicodeScalars.first, map[first] == nil { map[first] = key }
        }
        for (key, v) in vowelList { add(v.letter, key); add(v.sign, key) }
        for (key, c) in consonantList { add(c, key) }
        for (key, m) in markList { add(m, key) }
        return map
    }()

    /// Roughly how a Sinhala word is typed. Good enough to compare words, not to type them exactly.
    func keys(for word: String) -> String {
        var out = ""
        for c in word.unicodeScalars {
            let sign = (0x0dcf...0x0df3).contains(c.value)
            if sign || c.value == 0x0dca, !out.isEmpty { out.removeLast() } // drop the built-in "a"
            if let key = keyOf[c] { out += key }
            if (0x0d9a...0x0dc6).contains(c.value) { out += "a" }
        }
        return out
    }
}
