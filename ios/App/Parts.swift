import SwiftUI

/// Tells the screens that a setting changed.
final class Model: ObservableObject {
    let prefs = Prefs.shared
    lazy var words = Words(engine: Files.engine(), store: Store("words", own: Files.own, shared: Files.shared), lists: [])
    @Published var look = 0

    func change(_ work: (Prefs) -> Void) {
        work(prefs)
        look += 1
    }

    /// The keyboard may have changed something while the app was away.
    func refresh() {
        prefs.store.refresh()
        words.refresh()
        look += 1
    }

    /// iOS lists the keyboards that are turned on under this name in every app's defaults.
    static var keyboardIsOn: Bool {
        let all = UserDefaults.standard.object(forKey: "AppleKeyboards") as? [String] ?? []
        return all.contains { $0.hasPrefix((Bundle.main.bundleIdentifier ?? "lk.singlish.keyboard") + ".") }
    }
}

struct Card<Content: View>: View {
    @ViewBuilder let content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, 6)
            .background(Color("Card"))
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
    }
}

struct Heading: View {
    let key: String
    init(_ key: String) { self.key = key }
    var body: some View {
        Text(tr(key)).font(.subheadline.bold()).foregroundColor(.accentColor)
            .frame(maxWidth: .infinity, alignment: .leading).padding(.top, 18).padding(.leading, 6)
            .accessibilityAddTraits(.isHeader)
    }
}

/// A page with a title that scrolls.
struct PageView<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content
    var body: some View {
        ScrollView {
            VStack(spacing: 8) { content }.padding(.horizontal, 16).padding(.bottom, 28)
        }
        .background(Color("Page").ignoresSafeArea())
        .navigationTitle(tr(title))
        .navigationBarTitleDisplayMode(.inline)
        .foregroundColor(Color("Ink"))
    }
}

/// One line that opens something.
struct Line: View {
    let title: String
    var note: String?
    var icon = "chevron.right"
    var body: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).foregroundColor(Color("Ink"))
                if let note = note { Text(note).font(.footnote).foregroundColor(Color("Faint")) }
            }
            Spacer(minLength: 10)
            Image(systemName: icon).font(.footnote.bold()).foregroundColor(Color("Faint"))
        }
        .multilineTextAlignment(.leading)
        .frame(minHeight: 44).padding(.horizontal, 16).padding(.vertical, 3).contentShape(Rectangle())
    }
}

struct BigButton: View {
    let key: String
    let action: () -> Void
    init(_ key: String, action: @escaping () -> Void) { (self.key, self.action) = (key, action) }
    var body: some View {
        Button(action: action) {
            Text(tr(key)).font(.headline).foregroundColor(Color("OnAccent"))
                .frame(maxWidth: .infinity, minHeight: 50).background(Color.accentColor).clipShape(Capsule())
        }
    }
}

struct SwitchLine: View {
    @EnvironmentObject var model: Model
    let toggle: Prefs.Toggle
    init(_ toggle: Prefs.Toggle) { self.toggle = toggle }
    var body: some View {
        Toggle(isOn: Binding(get: { model.prefs.on(toggle.key) }, set: { on in model.change { $0.set(toggle.key, on) } })) {
            VStack(alignment: .leading, spacing: 2) {
                Text(tr(toggle.key))
                if let note = toggle.note { Text(tr(note)).font(.footnote).foregroundColor(Color("Faint")) }
                if toggle.needsFull { Text(tr("needs_full")).font(.footnote).foregroundColor(Color("Faint")) }
            }
        }
        .tint(.accentColor).padding(.horizontal, 16).padding(.vertical, 8)
    }
}

/// Buttons of which one is chosen.
struct Choice: View {
    let names: [String]
    let chosen: Int
    var perRow = 2
    var fonts: [Font?] = []
    let pick: (Int) -> Void
    var body: some View {
        LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: perRow), spacing: 8) {
            ForEach(names.indices, id: \.self) { i in
                Button { pick(i) } label: {
                    Text(names[i]).font((i < fonts.count ? fonts[i] : nil) ?? .callout).lineLimit(1).minimumScaleFactor(0.7)
                        .frame(maxWidth: .infinity, minHeight: 44).padding(.horizontal, 4)
                        .foregroundColor(i == chosen ? Color("OnAccent") : Color("Ink"))
                        .background(i == chosen ? Color.accentColor : Color("Page"))
                        .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                .accessibilityAddTraits(i == chosen ? .isSelected : [])
            }
        }
        .padding(.horizontal, 12).padding(.vertical, 6)
    }
}

/// A place to try the keyboard.
struct TryBox: View {
    @State private var text = ""
    var body: some View {
        TextField("mama gedhara yanavaa", text: $text)
            .accessibilityIdentifier("try")
            .padding(14).background(Color("Card"))
            .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous).stroke(Color("Edge")))
    }
}

struct Copyright: View {
    var color = Color("Faint")
    var body: some View {
        Link(About.copyright, destination: About.maker).font(.footnote).foregroundColor(color).frame(minHeight: 44)
    }
}
