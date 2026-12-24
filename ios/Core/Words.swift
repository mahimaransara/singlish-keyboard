import Foundation

/// Suggestions for the word being typed: common words that come with the app, and words the user
/// typed at least twice (only when learning is on). Everything stays on the phone.
final class Words {
    private struct Word { let text: String, loose: String, count: Int }

    private let engine: SinglishEngine
    private let store: Store
    private var common: [Word] = []
    private var learned: [Word] = []
    private var seenOnce: Set<String> = []
    private let lists: [Data]
    private static let max = 2000

    init(engine: SinglishEngine, store: Store, lists: [Data]) {
        self.engine = engine
        self.store = store
        self.lists = lists
        read()
    }

    private static func isLatin(_ s: String) -> Bool { (s.unicodeScalars.first?.value ?? 0) < 128 }

    private func word(_ text: String, _ count: Int) -> Word {
        Word(text: text, loose: Self.isLatin(text) ? text.lowercased() : Self.loosen(engine.keys(for: text)), count: count)
    }

    /// Prepares the common words, which takes a moment, away from the keys. `done` runs on the main queue.
    func warm(done: @escaping () -> Void = {}) {
        guard common.isEmpty else { return done() }
        let lists = self.lists
        _ = engine.keys(for: "අ") // made here once, so two threads never make it together
        DispatchQueue.global(qos: .userInitiated).async {
            let made = self.prepare(lists)
            DispatchQueue.main.async { self.common = made; done() }
        }
    }

    func warmNow() { if common.isEmpty { common = prepare(lists) } }

    private func prepare(_ lists: [Data]) -> [Word] {
        lists.flatMap { String(decoding: $0, as: UTF8.self).split(whereSeparator: \.isNewline) }
            .map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }.map { word($0, 0) }
    }

    // A deleted word stays in the store with the count 0, so the copy on the other side cannot bring it back.
    private func read() {
        learned = store.all.compactMap { text, count in
            guard let n = (count as? NSNumber)?.intValue, n > 0, !text.isEmpty else { return nil }
            return word(text, n)
        }
    }

    func refresh() { if store.refresh() { read() } }

    func saved() -> [String] { learned.sorted { ($1.count, $0.text) < ($0.count, $1.text) }.map(\.text) }
    func remove(_ text: String) { store[text] = 0; read() }
    func clear() {
        seenOnce = []
        store.set(Dictionary(uniqueKeysWithValues: learned.map { ($0.text, 0) }))
        read()
    }

    func learn(_ text: String) {
        guard (2...40).contains(text.utf16.count) else { return }
        if let i = learned.firstIndex(where: { $0.text == text }) {
            let count = learned[i].count + 1
            learned[i] = word(text, count)
            store[text] = count
            return
        }
        if seenOnce.count > Self.max { seenOnce = [] }
        if seenOnce.insert(text).inserted { return }
        seenOnce.remove(text)
        learned.append(word(text, 2))
        if learned.count > Self.max {
            let extra = learned.sorted { $0.count > $1.count }.dropFirst(Self.max * 9 / 10).map(\.text)
            store.drop(extra)
            learned.removeAll { extra.contains($0.text) }
        }
        store[text] = 2
    }

    func export() -> [(Int, String)] { learned.map { ($0.count, $0.text) } }

    /// Adds the words of a backup to the ones already here.
    func add(_ list: [(Int, String)]) {
        var changes: [String: Any] = [:]
        for (count, text) in list where (2...40).contains(text.utf16.count) && !text.contains(where: \.isWhitespace) {
            let known = learned.first { $0.text == text }?.count ?? 0
            changes[text] = Swift.max(known, count, 1)
        }
        store.set(changes)
        read()
    }

    func suggest(typed: String, shown: String, singlish: Bool, spelling: Bool) -> [String] {
        let loose = singlish ? Self.loosen(typed) : typed.lowercased()
        guard loose.utf8.count >= 2 else { return [] }
        let pool = (learned + common).filter { Self.isLatin($0.text) != singlish }
        var found = pool.enumerated().filter { $0.element.loose.hasPrefix(loose) && $0.element.text != shown }
            .sorted { a, b in
                let x = a.element, y = b.element
                if (x.loose == loose) != (y.loose == loose) { return x.loose == loose }
                if x.count != y.count { return x.count > y.count }
                if x.loose.utf8.count != y.loose.utf8.count { return x.loose.utf8.count < y.loose.utf8.count }
                return a.offset < b.offset
            }.map(\.element)
        // Nothing starts like this, so it may be misspelt: offer words that are one letter different.
        if spelling, found.isEmpty, loose.utf8.count >= 4, !pool.contains(where: { $0.text == shown }) {
            let mine = Array(loose.utf8)
            found = pool.filter { Self.oneApart(Array($0.loose.utf8), mine) }
        }
        let capital = !singlish && typed.first?.isUppercase == true
        var out: [String] = []
        for w in found {
            let text = capital ? w.text.prefix(1).uppercased() + w.text.dropFirst() : w.text
            if text != shown, !out.contains(text) { out.append(text) }
            if out.count == 3 { break }
        }
        return out
    }

    // Spellings people mix up are folded together: long and short vowels, th/t, dh/d, N/n, L/l ...
    private static let fold = [
        ("|", ""), ("^", ""), ("z", ""), ("x", "n"), ("w", "v"), ("chh", "ch"), ("gn", "n"), ("kn", "n"), ("jn", "n"),
        ("th", "t"), ("dh", "d"), ("sh", "s"), ("kh", "k"), ("gh", "g"), ("ph", "p"), ("bh", "b"), ("jh", "j"),
        ("ch", "c"), ("q", "d"),
        ("ae", "a"), ("ea", "e"), ("ie", "i"), ("oe", "o"),
    ].map { (Array($0.0.utf8), Array($0.1.utf8)) }

    /// True when one letter is wrong, missing or extra, or two neighbours are swapped.
    static func oneApart(_ a: [UInt8], _ b: [UInt8]) -> Bool {
        if a.count < b.count { return oneApart(b, a) }
        if a.count - b.count > 1 { return false }
        var i = 0
        while i < b.count, a[i] == b[i] { i += 1 }
        if a.count > b.count { return a[(i + 1)...] == b[i...] }
        if i == b.count || a[(i + 1)...] == b[(i + 1)...] { return true }
        return i + 1 < b.count && a[i] == b[i + 1] && a[i + 1] == b[i] && a[(i + 2)...] == b[(i + 2)...]
    }

    static func loosen(_ keys: String) -> String {
        var s = Array(keys.lowercased().utf8)
        for (from, to) in fold {
            var out: [UInt8] = []
            var i = 0
            while i < s.count {
                if i + from.count <= s.count, s[i..<(i + from.count)].elementsEqual(from) {
                    out += to
                    i += from.count
                } else {
                    out.append(s[i])
                    i += 1
                }
            }
            s = out
        }
        var out: [UInt8] = []
        for c in s where out.last != c { out.append(c) }
        return String(decoding: out, as: UTF8.self)
    }
}
