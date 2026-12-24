import SwiftUI

@main
struct SinglishKeyboardApp: App {
    @StateObject private var model = Model()
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            Start().environmentObject(model)
                .onChange(of: phase) { if $0 == .active { model.refresh() } }
        }
    }
}

/// The first screens (greeting and language, then turning the keyboard on), and after that the home screen.
struct Start: View {
    @EnvironmentObject var model: Model

    var body: some View {
        Group {
            if model.prefs.language == nil {
                Welcome()
            } else if !model.prefs.setupDone {
                Setup()
            } else {
                NavigationView { Home() }.navigationViewStyle(.stack)
            }
        }
        .animation(.easeInOut(duration: 0.25), value: model.prefs.setupDone)
    }
}

private struct Behind<Content: View>: View {
    @ViewBuilder let content: Content
    var body: some View {
        ZStack {
            SkyView(part: .now()).ignoresSafeArea()
            GeometryReader { space in
                ScrollView {
                    VStack(alignment: .leading, spacing: 4) { content }
                        .padding(.horizontal, 20).padding(.top, 24)
                        .frame(minHeight: space.size.height)
                }
            }
        }
    }
}

private struct Greeting: View {
    let text: String
    var size: CGFloat = 38
    var body: some View {
        Text(text).font(.system(size: size, weight: .bold)).foregroundColor(.white).shadow(color: .black.opacity(0.4), radius: 6, y: 2)
    }
}

struct Welcome: View {
    @EnvironmentObject var model: Model
    // English unless the user picks Sinhala. The greeting follows the choice at once.
    @State private var sinhala = false

    /// Texts in the language that is only being looked at.
    private func text(_ key: String) -> String { trIn(sinhala ? "si" : "en", key) }

    var body: some View {
        Behind {
            Greeting(text: text("good_" + DayPart.now().rawValue)).animation(.easeInOut(duration: 0.2), value: sinhala)
            Text(text("welcome")).foregroundColor(.white).shadow(radius: 4)
            Spacer(minLength: 40)
            VStack(spacing: 4) {
                Text(text("choose_language")).font(.subheadline.bold())
                Choice(names: ["English", "සිංහල"], chosen: sinhala ? 1 : 0) { sinhala = $0 == 1 }
                Button { model.change { $0.language = sinhala ? "si" : "en" } } label: {
                    Text(text("next")).font(.headline).foregroundColor(Color("OnAccent"))
                        .frame(maxWidth: .infinity, minHeight: 50).background(Color.accentColor).clipShape(Capsule())
                }
                .accessibilityIdentifier("next").padding(.horizontal, 12)
            }
            .padding(.vertical, 16).background(Color("Card")).clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
            HStack { Spacer(); Copyright(color: .white); Spacer() }
        }
    }
}

struct Setup: View {
    @EnvironmentObject var model: Model
    @Environment(\.openURL) private var openURL

    var body: some View {
        let on = Model.keyboardIsOn
        Behind {
            Greeting(text: tr("setup_title"), size: 28)
            Spacer(minLength: 40)
            VStack(spacing: 12) {
                Text(tr(on ? "step_2" : "step_1")).font(.footnote.bold()).foregroundColor(.accentColor)
                Text(tr(on ? "setup_choose" : "setup_enable")).multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
                if on {
                    TryBox()
                    BigButton("setup_done") { model.change { $0.setupDone = true } }
                } else {
                    BigButton("setup_open") { openSettings(openURL) }
                }
                VStack(alignment: .leading, spacing: 3) {
                    Text(tr("full_title")).font(.footnote.bold())
                    Text(tr("full_note")).font(.footnote).foregroundColor(Color("Faint")).fixedSize(horizontal: false, vertical: true)
                }
                if !on {
                    Button(tr("later")) { model.change { $0.setupDone = true } }
                        .accessibilityIdentifier("later").foregroundColor(Color("Faint")).frame(minHeight: 40)
                }
            }
            .padding(16).background(Color("Card")).clipShape(RoundedRectangle(cornerRadius: 26, style: .continuous))
            HStack { Spacer(); Copyright(color: .white); Spacer() }
        }
    }
}

/// The app's own page in Settings, which has the Keyboards line.
func openSettings(_ open: OpenURLAction) { open(URL(string: UIApplication.openSettingsURLString)!) }

struct Home: View {
    @EnvironmentObject var model: Model

    private func tile<Next: View>(_ icon: String, _ key: String, _ next: Next) -> some View {
        NavigationLink(destination: next) {
            VStack(alignment: .leading, spacing: 4) {
                Image(systemName: icon).font(.title2).frame(height: 24).foregroundColor(.accentColor).padding(.bottom, 6)
                Text(tr(key)).font(.headline)
                Text(tr(key + "_note")).font(.footnote).foregroundColor(Color("Faint"))
                Spacer(minLength: 0)
            }
            .multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading).padding(16)
            .background(Color("Card")).clipShape(RoundedRectangle(cornerRadius: 22, style: .continuous))
        }
        .accessibilityIdentifier(key)
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 0) {
                ZStack(alignment: .topLeading) {
                    SkyView(part: .now())
                    Greeting(text: DayPart.now().greeting, size: 30).padding(.leading, 20).padding(.top, 64)
                }
                .frame(height: 230)
                VStack(spacing: 10) {
                    if !Model.keyboardIsOn {
                        Card {
                            Text(tr("setup_missing")).padding(.horizontal, 16).padding(.top, 8)
                            Button { model.change { $0.setupDone = false } } label: { Line(title: tr("setup_now")) }
                        }
                    }
                    HStack(alignment: .top, spacing: 12) {
                        tile("paintpalette", "themes", Themes())
                        tile("slider.horizontal.3", "settings", SettingsPage())
                    }
                    .fixedSize(horizontal: false, vertical: true)
                    Heading("try_title")
                    TryBox()
                    Card { NavigationLink(destination: Guide()) { Line(title: tr("guide"), note: tr("guide_note")) } }
                    Copyright()
                }
                .padding(.horizontal, 16).padding(.top, 14)
            }
        }
        .ignoresSafeArea(edges: .top)
        .background(Color("Page").ignoresSafeArea())
        .foregroundColor(Color("Ink"))
        .navigationBarHidden(true)
        .navigationTitle(About.name)
    }
}
