import Foundation

/// Values that the app and the keyboard share.
///
/// iOS lets the keyboard read the shared folder but not write to it, unless the user allows Full Access.
/// So each side writes everywhere it may, with the time of the change, and reading takes the newest value.
final class Store {
    private struct Entry { let time: Double, value: Any }

    private let name: String
    private let own: URL
    private let shared: URL?
    private var entries: [String: Entry] = [:]
    private var stamps: [URL: Date] = [:]
    private var clock: () -> Double
    private let writing: DispatchQueue

    init(_ name: String, own: URL, shared: URL?, clock: @escaping () -> Double = { Date().timeIntervalSince1970 }) {
        self.name = name + ".json"
        self.own = own
        self.shared = shared
        self.clock = clock
        writing = DispatchQueue(label: "store." + name, qos: .utility)
        try? FileManager.default.createDirectory(at: own, withIntermediateDirectories: true)
        refresh()
    }

    private var files: [URL] { [own, shared].compactMap { $0?.appendingPathComponent(name) } }

    /// Takes in what the other side changed. Returns true when something is different.
    @discardableResult
    func refresh() -> Bool {
        var changed = false
        for file in files {
            // A new URL each time, because URLs remember the date they saw first.
            let fresh = URL(fileURLWithPath: file.path)
            guard let date = try? fresh.resourceValues(forKeys: [.contentModificationDateKey]).contentModificationDate, stamps[file] != date else { continue }
            stamps[file] = date
            guard let data = try? Data(contentsOf: fresh), let all = try? JSONSerialization.jsonObject(with: data) as? [String: [Any]] else { continue }
            for (key, pair) in all where pair.count == 2 {
                guard let time = (pair[0] as? NSNumber)?.doubleValue else { continue }
                if let mine = entries[key], mine.time >= time { continue }
                entries[key] = Entry(time: time, value: pair[1])
                changed = true
            }
        }
        return changed
    }

    var all: [String: Any] { entries.mapValues(\.value) }

    subscript(key: String) -> Any? {
        get { entries[key]?.value }
        set { set([key: newValue ?? NSNull()]) }
    }

    func set(_ values: [String: Any]) {
        guard !values.isEmpty else { return }
        let time = clock()
        for (key, value) in values { entries[key] = Entry(time: time, value: value) }
        save()
    }

    /// Forgets entries completely. The other side can still bring them back, so use it only to save room.
    func drop(_ keys: [String]) {
        for key in keys { entries[key] = nil }
    }

    private func save() {
        let all = entries.mapValues { [$0.time, $0.value] as [Any] }
        let files = self.files
        writing.async {
            guard let data = try? JSONSerialization.data(withJSONObject: all) else { return }
            // Writing to the shared folder fails without Full Access. That is expected.
            for file in files { try? data.write(to: file, options: .atomic) }
        }
    }

    /// Waits until everything is on the disk.
    func flush() { writing.sync {} }
}
