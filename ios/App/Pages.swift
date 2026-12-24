import PhotosUI
import SwiftUI
import UniformTypeIdentifiers

/// The real keyboard, only to look at.
struct Preview: UIViewRepresentable {
    let prefs: Prefs
    let dark: Bool

    func makeUIView(context: Context) -> UIView {
        let box = UIView()
        box.isUserInteractionEnabled = false
        box.accessibilityElementsHidden = true
        return box
    }

    func updateUIView(_ box: UIView, context: Context) {
        let screen = UIScreen.main.bounds
        let look = prefs.look(dark: dark, lying: screen.width > screen.height)
        guard context.coordinator.look != look else { return }
        context.coordinator.look = look
        box.subviews.forEach { $0.removeFromSuperview() }
        let panel = Self.panel(prefs, dark: dark)
        panel.frame = box.bounds
        panel.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        panel.showLanguage(prefs.singlish)
        box.addSubview(panel)
    }

    static let engine = Files.engine()
    static func panel(_ prefs: Prefs, dark: Bool) -> Panel {
        let screen = UIScreen.main.bounds
        return Panel(prefs: prefs, dark: dark, lying: screen.width > screen.height, screenHeight: screen.height, globe: false, hint: engine.hint)
    }

    static func height(_ prefs: Prefs) -> CGFloat { panel(prefs, dark: false).panelHeight }

    final class Coordinator { var look = "" }
    func makeCoordinator() -> Coordinator { Coordinator() }
}

/// Colours and photo of the keyboard, with a live keyboard below that shows each change at once.
struct Themes: View {
    @EnvironmentObject var model: Model
    @Environment(\.colorScheme) private var scheme
    @State private var picking = false
    @State private var working = false
    @State private var failed = false

    var body: some View {
        VStack(spacing: 0) {
            PageView(title: "themes") {
                ForEach(Theme.Group.allCases, id: \.self) { group in
                    Heading("theme_\(group.rawValue)_group")
                    LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 10), count: 3), spacing: 10) {
                        ForEach(Theme.allCases.filter { $0.group == group }, id: \.self) { t in
                            Button { model.change { $0.theme = t } } label: {
                                VStack(spacing: 5) {
                                    Image(uiImage: Panel.swatch(t)).resizable().scaledToFit()
                                        .padding(3)
                                        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color.accentColor, lineWidth: model.prefs.theme == t ? 2.5 : 0))
                                    Text(tr("theme_" + t.rawValue)).font(.footnote).lineLimit(1).minimumScaleFactor(0.7)
                                }
                            }
                            .accessibilityIdentifier("theme_" + t.rawValue)
                            .accessibilityAddTraits(model.prefs.theme == t ? .isSelected : [])
                        }
                    }
                }
                Heading("picture_title")
                Card {
                    if working { Text(tr("picture_working")).padding(16) } else {
                        Button { picking = true } label: { Line(title: tr(model.prefs.pictureFile == nil ? "picture" : "picture_change"), icon: "photo") }
                        if model.prefs.pictureFile != nil {
                            slider("picture_opacity", 10, model.prefs.pictureOpacity) { v in model.change { $0.pictureOpacity = v } }
                            slider("key_opacity", 0, model.prefs.keyOpacity) { v in model.change { $0.keyOpacity = v } }
                            Button { model.change { $0.setPicture(nil) } } label: { Line(title: tr("picture_remove"), icon: "trash") }
                        }
                    }
                }
            }
            Preview(prefs: model.prefs, dark: scheme == .dark).frame(height: Preview.height(model.prefs))
        }
        .background(Color("Page").ignoresSafeArea())
        .sheet(isPresented: $picking) {
            PhotoPicker { provider in
                picking = false
                guard let provider = provider else { return }
                working = true
                provider.loadObject(ofClass: UIImage.self) { image, _ in
                    DispatchQueue.main.async {
                        working = false
                        if let image = image as? UIImage { model.change { $0.setPicture(image) } } else { failed = true }
                    }
                }
            }
        }
        .alert(tr("picture_failed"), isPresented: $failed) { Button(tr("close")) {} }
    }

    private func slider(_ key: String, _ low: Int, _ value: Int, _ change: @escaping (Int) -> Void) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("\(tr(key))  \(value)%").font(.footnote).foregroundColor(Color("Faint"))
            Slider(value: Binding(get: { Double(value) }, set: { change(Int($0)) }), in: Double(low)...100, step: 5).accessibilityLabel(tr(key))
        }
        .padding(.horizontal, 16).padding(.vertical, 4)
    }
}

/// The system's photo list. The app sees only the photo that is chosen, so it needs no permission.
struct PhotoPicker: UIViewControllerRepresentable {
    let done: (NSItemProvider?) -> Void

    func makeUIViewController(context: Context) -> PHPickerViewController {
        var config = PHPickerConfiguration()
        config.filter = .images
        let picker = PHPickerViewController(configuration: config)
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ picker: PHPickerViewController, context: Context) {}
    func makeCoordinator() -> Coordinator { Coordinator(done) }

    final class Coordinator: PHPickerViewControllerDelegate {
        let done: (NSItemProvider?) -> Void
        init(_ done: @escaping (NSItemProvider?) -> Void) { self.done = done }
        func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
            let provider = results.first?.itemProvider
            done(provider?.canLoadObject(ofClass: UIImage.self) == true ? provider : nil)
        }
    }
}

struct SettingsPage: View {
    @EnvironmentObject var model: Model
    @Environment(\.openURL) private var openURL

    private func pick<T: CaseIterable & Equatable>(_ all: T.Type, _ now: T) -> Int { Array(T.allCases).firstIndex(of: now) ?? 0 }

    var body: some View {
        let p = model.prefs
        let places = Arrange.allCases.map { tr("arrange_" + $0.rawValue) }
        PageView(title: "settings") {
            Group {
                Heading("languages")
                Card { Choice(names: ["English", "සිංහල"], chosen: p.language == "si" ? 1 : 0) { i in model.change { $0.language = i == 1 ? "si" : "en" } } }
                Heading("extra_row")
                Card { Choice(names: ExtraRow.allCases.map { tr("row_" + $0.rawValue) }, chosen: pick(ExtraRow.self, p.extraRow)) { i in model.change { $0.extraRow = ExtraRow.allCases[i] } } }
                Heading("arrange_upright")
                Card { Choice(names: places, chosen: pick(Arrange.self, p.arrange(lying: false)), perRow: 3) { i in model.change { $0.setArrange(Arrange.allCases[i], lying: false) } } }
                Heading("arrange_lying")
                Card { Choice(names: places, chosen: pick(Arrange.self, p.arrange(lying: true)), perRow: 3) { i in model.change { $0.setArrange(Arrange.allCases[i], lying: true) } } }
            }
            Heading("sinhala_font")
            Card {
                Choice(names: [tr("font_phone"), "යල්දෙවි", "අභය", "ගැමුණු"], chosen: pick(SinhalaFont.self, p.font),
                       fonts: SinhalaFont.allCases.map { $0.font(18).map { Font($0 as CTFont) } }) { i in model.change { $0.font = SinhalaFont.allCases[i] } }
                Text(tr("font_note")).font(.footnote).foregroundColor(Color("Faint")).padding(.horizontal, 16).padding(.bottom, 8)
            }
            Heading("typing")
            Card {
                SwitchLine(Prefs.typing[0])
                SwitchLine(Prefs.typing[1])
                SwitchLine(Prefs.typing[2])
                NavigationLink(destination: WordsPage()) { Line(title: tr("words")) }
                SwitchLine(Prefs.typing[3])
                NavigationLink(destination: ShortcutsPage()) { Line(title: tr("shortcuts")) }
                ForEach(Prefs.movements, id: \.key) { SwitchLine($0) }
                SwitchLine(Prefs.clipboard)
            }
            Heading("key_press")
            Card { ForEach(Prefs.press, id: \.key) { SwitchLine($0) } }
            Group {
                Heading("full_title")
                Card {
                    Text(tr("full_note")).font(.footnote).padding(.horizontal, 16).padding(.top, 8)
                    Button { openSettings(openURL) } label: { Line(title: tr("setup_open"), icon: "arrow.up.right") }
                }
                Heading("about")
                Card {
                    NavigationLink(destination: Guide()) { Line(title: tr("guide"), note: tr("guide_note")) }
                    NavigationLink(destination: AboutPage()) { Line(title: tr("about")) }
                }
                Copyright()
            }
        }
    }
}

struct ShortcutsPage: View {
    @EnvironmentObject var model: Model
    @State private var editing = false
    @State private var old: Shortcut?
    @State private var short = ""
    @State private var full = ""
    @State private var wrong = false

    private func edit(_ s: Shortcut?) {
        (old, short, full, wrong) = (s, s?.short ?? "", s?.full ?? "", false)
        editing = true
    }

    private func save() {
        let key = short.trimmingCharacters(in: .whitespaces), text = full.trimmingCharacters(in: .whitespacesAndNewlines)
        // Only letters: that is what the keyboard treats as one word.
        guard !key.isEmpty, !text.isEmpty, key.allSatisfy({ $0.isASCII && $0.isLetter }) else { return wrong = true }
        model.change { p in
            p.shortcuts = p.shortcuts.filter { $0.short != old?.short && $0.short.lowercased() != key.lowercased() } + [Shortcut(short: key, full: text)]
        }
        editing = false
    }

    var body: some View {
        PageView(title: "shortcuts") {
            Text(tr("shortcuts_note")).font(.footnote).foregroundColor(Color("Faint")).padding(.vertical, 10)
            BigButton("shortcut_add") { edit(nil) }
            Card {
                if model.prefs.shortcuts.isEmpty { Text(tr("shortcuts_empty")).padding(16) }
                ForEach(model.prefs.shortcuts, id: \.short) { s in
                    HStack(spacing: 0) {
                        Button { edit(s) } label: { Line(title: s.short, note: s.full, icon: "pencil") }
                        Button { model.change { $0.shortcuts.removeAll { $0 == s } } } label: { Image(systemName: "trash").frame(width: 48, height: 48) }
                            .foregroundColor(Color("Faint")).accessibilityLabel(tr("delete") + " " + s.short)
                    }
                }
            }
        }
        .sheet(isPresented: $editing) {
            NavigationView {
                Form {
                    TextField(tr("shortcut_short"), text: $short).disableAutocorrection(true)
                    TextField(tr("shortcut_full"), text: $full)
                    if wrong { Text(tr("shortcut_wrong")).font(.footnote).foregroundColor(.red) }
                }
                .navigationTitle(tr("shortcut_add")).navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button(tr("cancel")) { editing = false } }
                    ToolbarItem(placement: .confirmationAction) { Button(tr("save")) { save() } }
                }
            }
            .navigationViewStyle(.stack)
        }
    }
}

/// The learned words and shortcuts in one file. The Android app reads and writes the same kind.
struct Backup: FileDocument {
    static let readableContentTypes = [UTType.json]
    var data: Data

    init(_ model: Model) {
        let all: [String: Any] = ["words": model.words.export().map { [$0.0, $0.1] as [Any] }, "shortcuts": model.prefs.shortcuts.map { [$0.short, $0.full] }]
        data = (try? JSONSerialization.data(withJSONObject: all)) ?? Data()
    }

    init(configuration: ReadConfiguration) throws { data = configuration.file.regularFileContents ?? Data() }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }

    /// Adds to what is already on the phone and never removes anything. False when the file is not a backup.
    static func restore(_ data: Data, into model: Model) -> Bool {
        guard let all = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              let words = all["words"] as? [[Any]], let shortcuts = all["shortcuts"] as? [[String]] else { return false }
        model.words.add(words.compactMap { pair in
            guard pair.count == 2, let n = pair[0] as? Int, let text = pair[1] as? String else { return nil }
            return (n, text)
        })
        model.change { p in
            let mine = p.shortcuts
            let new = shortcuts.filter { s in s.count == 2 && !mine.contains { $0.short.lowercased() == s[0].lowercased() } }
            if !new.isEmpty { p.shortcuts = mine + new.map { Shortcut(short: $0[0], full: $0[1]) } }
        }
        return true
    }
}

struct WordsPage: View {
    @EnvironmentObject var model: Model
    @State private var saving = false
    @State private var opening = false
    @State private var asking = false
    @State private var message: String?

    var body: some View {
        let words = model.words.saved()
        PageView(title: "words") {
            Text(tr("words_note")).font(.footnote).foregroundColor(Color("Faint")).padding(.vertical, 10)
            Card {
                Button { saving = true } label: { Line(title: tr("backup"), note: tr("backup_note"), icon: "square.and.arrow.up") }
                    .fileExporter(isPresented: $saving, document: Backup(model), contentType: .json, defaultFilename: "singlish-keyboard-backup") { result in
                        if case .success = result { message = tr("backup_done") } else { message = tr("backup_failed") }
                    }
                Button { opening = true } label: { Line(title: tr("restore"), note: tr("restore_note"), icon: "square.and.arrow.down") }
                    .fileImporter(isPresented: $opening, allowedContentTypes: [.json]) { result in
                        guard case .success(let url) = result else { return }
                        let mine = url.startAccessingSecurityScopedResource()
                        defer { if mine { url.stopAccessingSecurityScopedResource() } }
                        let done = (try? Data(contentsOf: url)).map { Backup.restore($0, into: model) } ?? false
                        message = tr(done ? "restore_done" : "backup_failed")
                    }
            }
            Card {
                if words.isEmpty { Text(tr("words_app_empty")).padding(16) }
                ForEach(words.prefix(300), id: \.self) { w in
                    HStack {
                        Text(w).padding(.leading, 16)
                        Spacer()
                        Button { model.change { _ in model.words.remove(w) } } label: { Image(systemName: "trash").frame(width: 48, height: 44) }
                            .foregroundColor(Color("Faint")).accessibilityLabel(tr("delete") + " " + w)
                    }
                }
                if !words.isEmpty { Button { asking = true } label: { Line(title: tr("clear_all"), icon: "trash") } }
            }
        }
        .alert(tr("words_clear_ask"), isPresented: $asking) {
            Button(tr("clear_all"), role: .destructive) { model.change { _ in model.words.clear() } }
            Button(tr("cancel"), role: .cancel) {}
        }
        .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) { Button(tr("close")) {} }
    }
}

/// Shows how to type each Sinhala letter, read from the same rules the keyboard uses.
struct Guide: View {
    private func lines(_ pairs: [(String, String)]) -> [(String, String)] {
        var order: [String] = [], keys: [String: [String]] = [:]
        for (letter, key) in pairs {
            if keys[letter] == nil { order.append(letter) }
            keys[letter, default: []].append(key)
        }
        return order.map { ($0, keys[$0]!.joined(separator: ",  ")) }
    }

    private func table(_ title: String, _ rows: [(String, String)]) -> some View {
        VStack(spacing: 8) {
            Heading(title)
            Card {
                ForEach(rows, id: \.0) { row in
                    HStack {
                        Text(row.0).font(.title3).frame(width: 130, alignment: .leading)
                        Text(row.1).font(.body.monospaced())
                        Spacer(minLength: 0)
                    }
                    .padding(.horizontal, 16).padding(.vertical, 5)
                }
            }
        }
    }

    var body: some View {
        let e = Preview.engine
        PageView(title: "guide") {
            table("examples_title", ["mama", "ammaa", "gedhara", "sixhala", "laxkaava"].map { (e.convert($0), $0) })
            table("vowels", lines(e.vowelList.map { ($0.value.letter, $0.key) }))
            table("consonants", lines(e.consonantList.map { ($0.value, $0.key + "a") }))
            table("marks", lines(e.markList.map { ($0.value, $0.key) }))
        }
    }
}

struct AboutPage: View {
    @State private var licence: (name: String, text: String)?

    var body: some View {
        PageView(title: "about") {
            Card {
                Text(About.name).font(.title3.bold()).padding(.horizontal, 16).padding(.top, 10)
                Text("\(tr("version")) \(About.version)").font(.footnote).foregroundColor(Color("Faint")).padding(.horizontal, 16)
                Link(destination: About.maker) { Line(title: About.copyright, note: "github.com/mahimaransara", icon: "arrow.up.right") }
                Link(destination: About.source) { Line(title: tr("source_code"), note: tr("source_note"), icon: "arrow.up.right") }
            }
            Heading("privacy_title")
            Card { Text(tr("privacy")).padding(.horizontal, 16).padding(.vertical, 10) }
            Heading("licences")
            Card {
                ForEach([("Yaldevi", "yaldevi"), ("Abhaya Libre", "abhayalibre"), ("Gemunu Libre", "gemunulibre"), ("Unicode emoji list", "unicode")], id: \.1) { name, file in
                    Button { licence = (name, String(decoding: Files.data(file, "txt"), as: UTF8.self)) } label: {
                        Line(title: name, note: file == "unicode" ? "Unicode License 3.0" : "SIL Open Font License 1.1")
                    }
                }
            }
        }
        .sheet(isPresented: Binding(get: { licence != nil }, set: { if !$0 { licence = nil } })) {
            NavigationView {
                ScrollView { Text(licence?.text ?? "").font(.footnote).padding() }
                    .navigationTitle(licence?.name ?? "").navigationBarTitleDisplayMode(.inline)
                    .toolbar { ToolbarItem(placement: .confirmationAction) { Button(tr("close")) { licence = nil } } }
            }
            .navigationViewStyle(.stack)
        }
    }
}
