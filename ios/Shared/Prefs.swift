import CoreText
import UIKit

struct Shortcut: Equatable { let short, full: String }

enum SinhalaFont: String, CaseIterable {
    case phone, yaldevi, abhaya, gemunu

    private static var names: [SinhalaFont: String] = [:]

    /// The font at this size, or nil for the phone's own.
    func font(_ size: CGFloat) -> UIFont? {
        guard self != .phone else { return nil }
        if Self.names[self] == nil, let url = Bundle.main.url(forResource: rawValue, withExtension: "ttf") {
            CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
            let found = CTFontManagerCreateFontDescriptorsFromURL(url as CFURL) as? [CTFontDescriptor]
            Self.names[self] = found?.first.flatMap { CTFontDescriptorCopyAttribute($0, kCTFontNameAttribute) as? String }
        }
        return Self.names[self].flatMap { UIFont(name: $0, size: size) }
    }
}

enum Files {
    static func data(_ name: String, _ type: String) -> Data {
        Bundle.main.url(forResource: name, withExtension: type).flatMap { try? Data(contentsOf: $0) } ?? Data()
    }

    static func engine() -> SinglishEngine { SinglishEngine(rules: data("singlish_rules", "json"))! }

    /// This side's own folder, which can always be written.
    static let own = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]

    /// The folder of the app and the keyboard together. Tools that install the app without the App Store
    /// rename the group, and AltStore writes the new name into Info.plist.
    static let shared: URL? = {
        let renamed = Bundle.main.object(forInfoDictionaryKey: "ALTAppGroups") as? [String] ?? []
        for group in renamed + ["group.lk.singlish.keyboard"] {
            if let url = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group) { return url }
        }
        return nil
    }()
}

/// Everything the user can change, in the app or inside the keyboard.
final class Prefs {
    static let shared = Prefs()

    let store = Store("settings", own: Files.own, shared: Files.shared)

    private func flag(_ key: String, _ normal: Bool) -> Bool { store[key] as? Bool ?? normal }
    private func text(_ key: String) -> String? { store[key] as? String }
    private func choice<T: RawRepresentable>(_ key: String, _ normal: T) -> T where T.RawValue == String { text(key).flatMap(T.init) ?? normal }

    /// "si" or "en"; nil until the user has chosen.
    var language: String? { get { text("language") } set { store["language"] = newValue ?? "en" } }
    var setupDone: Bool { get { flag("setup_done", false) } set { store["setup_done"] = newValue } }
    var singlish: Bool { get { flag("singlish", true) } set { store["singlish"] = newValue } }
    var theme: Theme { get { choice("theme", .phone) } set { store["theme"] = newValue.rawValue } }
    var extraRow: ExtraRow { get { choice("extra_row", .none) } set { store["extra_row"] = newValue.rawValue } }
    var font: SinhalaFont { get { choice("font", .phone) } set { store["font"] = newValue.rawValue } }

    /// Kept apart for the phone held upright and lying on its side, because they suit different places.
    func arrange(lying: Bool) -> Arrange { choice(lying ? "arrange_lying" : "arrange", .full) }
    func setArrange(_ value: Arrange, lying: Bool) { store[lying ? "arrange_lying" : "arrange"] = value.rawValue }

    /// A setting that is on or off, with its name in the texts.
    struct Toggle {
        let key: String
        var note: String?
        let normal: Bool
        var needsFull = false
    }

    static let typing = [
        Toggle(key: "suggest", note: "suggest_note", normal: true),
        Toggle(key: "spelling", note: "spelling_note", normal: true),
        Toggle(key: "learn", note: "learn_note", normal: false),
        Toggle(key: "use_shortcuts", note: "use_shortcuts_note", normal: true),
    ]
    static let movements = [
        Toggle(key: "gestures", note: "gestures_note", normal: true),
        Toggle(key: "space_cursor", note: "space_cursor_note", normal: true),
        Toggle(key: "double_space", note: "double_space_note", normal: true),
    ]
    static let press = [
        Toggle(key: "vibrate", normal: true, needsFull: true),
        Toggle(key: "sound", note: "sound_note", normal: false),
        Toggle(key: "popup", note: "popup_note", normal: true),
        Toggle(key: "seasonal", note: "seasonal_note", normal: true),
    ]
    static let clipboard = Toggle(key: "clipboard", note: "clipboard_note", normal: true, needsFull: true)

    private static let normals = Dictionary(uniqueKeysWithValues: (typing + movements + press + [clipboard]).map { ($0.key, $0.normal) })

    func on(_ key: String) -> Bool { flag(key, Self.normals[key] ?? false) }
    func set(_ key: String, _ value: Bool) {
        store[key] = value
        if key == "clipboard", !value { clips = [] }
    }

    /// How strongly the photo shows over the theme colour, and how solid the keys on it are, in percent.
    var pictureOpacity: Int { get { store["picture_opacity"] as? Int ?? 70 } set { store["picture_opacity"] = newValue } }
    var keyOpacity: Int { get { store["key_opacity"] as? Int ?? 75 } set { store["key_opacity"] = newValue } }

    /// The newest first.
    var recentEmojis: [String] { get { store["emojis"] as? [String] ?? [] } set { store["emojis"] = newValue } }

    /// The last copied texts, newest first. They stay on the phone.
    var clips: [String] { get { store["clips"] as? [String] ?? [] } set { store["clips"] = Array(newValue.prefix(20)) } }

    var shortcuts: [Shortcut] {
        get {
            guard let saved = store["shortcuts"] as? [[String]] else {
                return [
                    Shortcut(short: "GM", full: "Good morning"), Shortcut(short: "GN", full: "Good night"),
                    Shortcut(short: "BS", full: "බුදු සරණයි"), Shortcut(short: "TS", full: "තෙරුවන් සරණයි"),
                ]
            }
            return saved.filter { $0.count == 2 }.map { Shortcut(short: $0[0], full: $0[1]) }
        }
        set { store["shortcuts"] = newValue.map { [$0.short, $0.full] } }
    }

    // ---- photo ----

    /// Only the app writes it.
    private var pictureFolder: URL { Files.shared ?? Files.own }
    var pictureFile: URL? {
        guard let name = text("picture"), !name.isEmpty else { return nil }
        let url = pictureFolder.appendingPathComponent(name)
        return FileManager.default.fileExists(atPath: url.path) ? url : nil
    }

    /// Keeps a small copy, so the keyboard opens quickly and needs little memory. nil removes the photo.
    func setPicture(_ image: UIImage?) {
        let old = pictureFile
        defer { if let old = old { try? FileManager.default.removeItem(at: old) } }
        guard let image = image, image.size.width > 0, image.size.height > 0 else { return store["picture"] = "" }
        let scale = min(1, 1080 / min(image.size.width, image.size.height))
        let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let data = UIGraphicsImageRenderer(size: size, format: format).jpegData(withCompressionQuality: 0.85) { _ in
            image.draw(in: CGRect(origin: .zero, size: size))
        }
        // A new name each time tells the keyboard that the photo changed.
        let name = "picture-\(UUID().uuidString).jpg"
        do {
            try data.write(to: pictureFolder.appendingPathComponent(name), options: .atomic)
            store["picture"] = name
        } catch {
            store["picture"] = ""
        }
    }

    func palette(dark: Bool) -> Palette { theme.palette ?? (dark ? .darkOne : .light) }

    /// Changes whenever the keyboard has to be drawn again from the start.
    func look(dark: Bool, lying: Bool) -> String {
        "\(theme) \(dark) \(lying) \(extraRow) \(arrange(lying: lying)) \(font) \(language ?? "") \(on("clipboard")) \(pictureOpacity) \(keyOpacity) \(text("picture") ?? "")"
    }
}

private let texts = (try? JSONSerialization.jsonObject(with: Files.data("texts", "json"))) as? [String: [String]] ?? [:]

/// A text in the language chosen in the app, not the phone's.
func tr(_ key: String) -> String { trIn(Prefs.shared.language ?? "en", key) }

func trIn(_ language: String, _ key: String) -> String {
    let both = texts[key] ?? [key, key]
    return both[language == "si" ? 1 : 0]
}

/// The part of the day, from the phone's clock.
enum DayPart: String {
    case morning, afternoon, evening, night

    static func now(_ hour: Int = Calendar.current.component(.hour, from: Date())) -> DayPart {
        switch hour {
        case 5...11: return .morning
        case 12...15: return .afternoon
        case 16...18: return .evening
        default: return .night
        }
    }

    var greeting: String { tr("good_" + rawValue) }
}

enum About {
    static let maker = URL(string: "https://github.com/mahimaransara")!
    static let source = URL(string: "https://github.com/mahimaransara/singlish-keyboard")!
    static let copyright = "© 2026 MR digital"
    static let name = "Singlish Keyboard"
    static var version: String { Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "" }
}
