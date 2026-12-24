import Foundation

/// Reads JSON and keeps the order of the keys, which Foundation does not. The letter map depends on it:
/// the first spelling of a letter is the one shown to people.
indirect enum OrderedJSON {
    case object([(String, OrderedJSON)])
    case array([OrderedJSON])
    case string(String)
    case other(String)

    init?(_ data: Data) {
        var reader = Reader(bytes: Array(data))
        guard let value = reader.value() else { return nil }
        self = value
    }

    subscript(name: String) -> OrderedJSON? {
        if case .object(let pairs) = self { return pairs.first { $0.0 == name }?.1 }
        return nil
    }

    var pairs: [(String, OrderedJSON)] { if case .object(let p) = self { return p } else { return [] } }
    var strings: [String] { if case .array(let a) = self { return a.compactMap(\.string) } else { return [] } }
    var string: String? { if case .string(let s) = self { return s } else { return nil } }

    private struct Reader {
        let bytes: [UInt8]
        var i = 0

        init(bytes: [UInt8]) { self.bytes = bytes }

        mutating func next() -> UInt8? {
            while i < bytes.count, bytes[i] <= 32 { i += 1 }
            return i < bytes.count ? bytes[i] : nil
        }

        mutating func take(_ c: Character) -> Bool {
            guard next() == c.asciiValue else { return false }
            i += 1
            return true
        }

        mutating func text() -> String? {
            guard next() == 34 else { return nil }
            let start = i
            i += 1
            while i < bytes.count, bytes[i] != 34 { i += bytes[i] == 92 ? 2 : 1 }
            guard i < bytes.count else { return nil }
            i += 1
            // Foundation knows how to undo the escapes.
            return try? JSONSerialization.jsonObject(with: Data(bytes[start..<i]), options: .fragmentsAllowed) as? String
        }

        mutating func value() -> OrderedJSON? {
            guard let c = next() else { return nil }
            switch c {
            case 123:
                i += 1
                var pairs: [(String, OrderedJSON)] = []
                if take("}") { return .object(pairs) }
                repeat {
                    guard let key = text(), take(":"), let v = value() else { return nil }
                    pairs.append((key, v))
                } while take(",")
                return take("}") ? .object(pairs) : nil
            case 91:
                i += 1
                var items: [OrderedJSON] = []
                if take("]") { return .array(items) }
                repeat {
                    guard let v = value() else { return nil }
                    items.append(v)
                } while take(",")
                return take("]") ? .array(items) : nil
            case 34:
                return text().map { .string($0) }
            default:
                let start = i
                while i < bytes.count, !([44, 93, 125] as [UInt8]).contains(bytes[i]), bytes[i] > 32 { i += 1 }
                return i > start ? .other(String(decoding: bytes[start..<i], as: UTF8.self)) : nil
            }
        }
    }
}
