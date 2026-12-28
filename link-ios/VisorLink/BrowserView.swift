import SwiftUI
import VisorCore
import WebKit

/// The first row of Play on TV.
struct BrowserRow: View {
    private var play: BrowserPlay { .shared }

    /// A video from the browser still comes through this device.
    private var passing: Bool {
        if case .playing = play.phase { play.through } else { false }
    }

    var body: some View {
        Section {
            Button("Browser", systemImage: "safari") { BrowserModel.shared.shown = true }
            if passing {
                Button("Stop the Browser Video", systemImage: "stop.fill", role: .destructive) { play.stop() }
            }
        } footer: {
            Text(passing ? "A video from the browser is playing through this \(UIDevice.current.model). Keep Visor Link open."
                 : "Open a site and play its video on the TV.")
        }
    }
}

/// Holds the browser over Play on TV.
struct BrowserCover: ViewModifier {
    @Environment(AppModel.self) private var app
    @Environment(PlayCenter.self) private var play

    func body(content: Content) -> some View {
        @Bindable var browser = BrowserModel.shared
        content
            .fullScreenCover(isPresented: $browser.shown) { BrowserView() }
            // a file or a link from outside goes to Play on TV: show it
            .onChange(of: play.phase) { _, now in if now != .idle { browser.shown = false } }
            .onChange(of: play.offered) { _, now in if now != nil { browser.shown = false } }
            .task { if app.demo, app.demoOpen?.hasPrefix("playbrowser") == true { browser.shown = true } }
    }
}

struct BrowserView: View {
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @Environment(\.horizontalSizeClass) private var width
    @Environment(\.openURL) private var openURL
    @State private var typed = ""
    @State private var settings: BrowserSettingsStart?
    @FocusState private var typing: Bool

    private var browser: BrowserModel { .shared }
    private var wide: Bool { width == .regular }

    var body: some View {
        content
            .safeAreaBar(edge: .top) { top }
            .safeAreaInset(edge: .bottom, spacing: 0) { bottom }
            .background(Color.night)
            .sheet(item: $settings) { BrowserSettingsView(start: $0) }
            .alert("Open Another App?", isPresented: Binding(get: { browser.outside != nil }, set: { if !$0 { browser.outside = nil } }),
                   presenting: browser.outside) { target in
                Button("Open") { openURL(target) }
                Button("Cancel", role: .cancel) {}
            } message: { _ in
                Text("This page wants to leave Visor Link.")
            }
            .task { await appear() }
            .task { await browser.watch() }
            .onChange(of: browser.url) { _, now in if !typing { typed = now } }
            .onChange(of: typing) { _, now in if !now { typed = browser.url } }
            .onDisappear { browser.pause() }
    }

    private func appear() async {
        await browser.start(demo: app.demo)
        typed = browser.url
        #if DEBUG
        guard app.demo, let open = app.demoOpen else { return }
        browser.poseShelf()
        switch open {
        case "playbrowsersettings": settings = .first
        case "playbrowserproxy": settings = .proxy
        case "playbrowseraddons": settings = .addons
        case "playbrowserplaying":
            browser.pose(open)
            BrowserPlay.shared.pose()
        default: browser.pose(open)
        }
        #endif
    }

    // MARK: - The page

    private var content: some View {
        ZStack {
            if let web = browser.web {
                BrowserPageView(web: web)
                    .id(browser.generation)
                    .ignoresSafeArea(.container, edges: .bottom)
                    .opacity(browser.atStart ? 0 : 1)
                    .accessibilityHidden(browser.atStart)
            }
            if browser.atStart {
                BrowserStart()
                    .transition(.opacity)
            } else if let problem = browser.problem {
                ContentUnavailableView("Page Not Opened", systemImage: "exclamationmark.triangle", description: Text(problem))
                    .background(Color.night)
                    .transition(.opacity)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .animation(.smooth, value: browser.atStart)
        .animation(.smooth, value: browser.problem)
    }

    // MARK: - The bars

    private var top: some View {
        GlassEffectContainer(spacing: 8) {
            HStack(spacing: 8) {
                circle("Close", "xmark") { dismiss() }
                if wide { steps }
                address
                if wide {
                    share
                    more
                }
            }
        }
        .padding(.horizontal, 12)
        .padding(.bottom, 8)
    }

    private var address: some View {
        HStack(spacing: 8) {
            TextField("Search or type a site", text: $typed)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .keyboardType(.webSearch)
                .submitLabel(.go)
                .focused($typing)
                .onSubmit { browser.go(typed) }
            if typing && !typed.isEmpty {
                Button("Clear Text", systemImage: "xmark.circle.fill") { typed = "" }
                    .labelStyle(.iconOnly)
                    .foregroundStyle(.secondary)
            }
        }
        .padding(.horizontal, 16)
        .frame(minHeight: 46)
        .glassEffect(.regular.interactive(), in: .capsule)
        .overlay(alignment: .bottom) {
            if browser.loading && !browser.atStart {
                ProgressView(value: min(1, max(0, browser.progress))).padding(.horizontal, 18)
            }
        }
    }

    @ViewBuilder private var steps: some View {
        circle("Back", "chevron.backward") { browser.back() }
            .disabled(!browser.canGoBack)
        circle("Forward", "chevron.forward") { browser.forward() }
            .disabled(!browser.canGoForward)
        circle(browser.loading ? "Stop Loading" : "Reload", browser.loading ? "xmark.circle" : "arrow.clockwise") { browser.reload() }
            .disabled(browser.url.isEmpty || browser.atStart)
    }

    @ViewBuilder private var share: some View {
        if let link = URL(string: browser.url), !browser.atStart {
            ShareLink(item: link) { Image(systemName: "square.and.arrow.up").frame(width: 24, height: 30) }
                .buttonStyle(.glass)
                .buttonBorderShape(.circle)
                .accessibilityLabel("Share")
        }
    }

    private var more: some View {
        Menu {
            if !browser.atStart {
                Button(browser.isFavorite ? "Remove from Favorites" : "Add to Favorites",
                       systemImage: browser.isFavorite ? "star.fill" : "star") { browser.favorite() }
                Button("Start Page", systemImage: "square.grid.2x2") { browser.showStart() }
                if browser.shelf.adBlock {
                    Toggle(isOn: Binding(get: { browser.blocksHere }, set: { browser.setAdBlockHere($0) })) {
                        Label("Block Ads on This Site", systemImage: "shield")
                    }
                }
            } else if !browser.url.isEmpty {
                Button("Back to Page", systemImage: "arrow.uturn.backward") { browser.leaveStart() }
            }
            Button("Browser Settings", systemImage: "gearshape") { settings = .first }
        } label: {
            Image(systemName: "ellipsis").frame(width: 24, height: 30)
        }
        .buttonStyle(.glass)
        .buttonBorderShape(.circle)
        .accessibilityLabel("More")
    }

    private func circle(_ name: LocalizedStringKey, _ symbol: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { Image(systemName: symbol).frame(width: 24, height: 30) }
            .buttonStyle(.glass)
            .buttonBorderShape(.circle)
            .accessibilityLabel(name)
    }

    private var bottom: some View {
        VStack(spacing: 8) {
            BrowserPanel(close: { dismiss() })
            if !wide && !typing {
                GlassEffectContainer(spacing: 8) {
                    HStack {
                        steps
                        Spacer()
                        share
                        more
                    }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 4)
            }
        }
    }
}

/// The web view, made and kept by BrowserModel.
private struct BrowserPageView: UIViewRepresentable {
    let web: WKWebView

    func makeUIView(context: Context) -> WKWebView { web }
    func updateUIView(_ view: WKWebView, context: Context) {}
}

/// Favorites and recent sites.
private struct BrowserStart: View {
    private var browser: BrowserModel { .shared }
    private let columns = [GridItem(.adaptive(minimum: 140), spacing: 12)]

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 24) {
                Text("Browser").font(.largeTitle.bold())
                if !browser.shelf.favorites.isEmpty { group("Favorites", browser.shelf.favorites, symbol: "star", removable: true) }
                if !browser.shelf.recent.isEmpty { group("Recent Sites", browser.shelf.recent, symbol: "clock", removable: false) }
                VStack(alignment: .leading, spacing: 8) {
                    Text("How It Works").font(.headline)
                    Text("Open a site and start its video. When Visor Link finds it, Play on TV shows up below.")
                    Text("Videos that a site locks cannot be sent.")
                }
                .foregroundStyle(.secondary)
            }
            .padding(20)
            .frame(maxWidth: 800, alignment: .leading)
            .frame(maxWidth: .infinity)
        }
        .background(Color.night)
    }

    private func group(_ head: LocalizedStringKey, _ sites: [String], symbol: String, removable: Bool) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(head).font(.title3.bold())
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(sites, id: \.self) { address in
                    Button { browser.load(address) } label: { tile(address, symbol) }
                        .buttonStyle(.plain)
                        .contextMenu {
                            if removable {
                                Button("Remove", systemImage: "trash", role: .destructive) { browser.removeFavorite(address) }
                            }
                        }
                }
            }
        }
    }

    private func tile(_ address: String, _ symbol: String) -> some View {
        VStack(spacing: 8) {
            Image(systemName: symbol).font(.title2).foregroundStyle(.tint)
            Text(WebAddress.name(address)).font(.footnote).lineLimit(1).minimumScaleFactor(0.8)
        }
        .frame(maxWidth: .infinity, minHeight: 84)
        .padding(.horizontal, 8)
        .background(Color(red: 0.09, green: 0.063, blue: 0.122), in: .rect(cornerRadius: 22))
        .contentShape(.rect(cornerRadius: 22))
    }
}
