import SwiftUI
import VisorCore

struct TVView: View {
    @Environment(AppModel.self) private var model
    @Environment(PacksModel.self) private var packs
    @Environment(\.horizontalSizeClass) private var width
    @AppStorage("alertsStep") private var alertsStep = 1
    @State private var mouse = false

    var body: some View {
        @Bindable var model = model
        NavigationStack(path: $model.tvPath) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Skyline()
                        .frame(height: 380)
                        .overlay(alignment: .bottom) {
                            LinearGradient(colors: [.night.opacity(0), .night], startPoint: .top, endPoint: .bottom).frame(height: 150)
                        }
                        .backgroundExtensionEffect()
                        .overlay(alignment: .bottomLeading) { headline }
                    Group {
                        if model.tv == nil { unpaired } else { paired }
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 20)
                    .frame(maxWidth: width == .regular ? 900 : 700, alignment: .leading)
                }
                .padding(.bottom, 40)
            }
            .ignoresSafeArea(edges: .top)
            .background(Color.night)
            .fullScreenCover(isPresented: $mouse) { MouseView() }
            .navigationDestination(for: TVRoute.self) { route in
                switch route {
                case .play: PlayView()
                case .spotify: SpotifyView()
                case .alerts: AlertsView()
                }
            }
            .task {
                if model.demoOpen?.hasPrefix("mouse") == true { mouse = true }
                if model.demo && model.demoOpen?.hasPrefix("alerts") == true { model.tvPath = [.alerts] }
                if model.demo && model.demoOpen == "spotify" { model.tvPath = [.spotify] }
                #if DEBUG
                if model.demo, let open = model.demoOpen, open.hasPrefix("play") {
                    model.tvPath = [.play]
                    try? await Task.sleep(for: .seconds(1))
                    model.play.pose(open, model)
                }
                #endif
            }
            .toolbar {
                if model.tv != nil {
                    ToolbarItem(placement: .primaryAction) {
                        Button("Check Again", systemImage: "arrow.clockwise") { Task { await model.check() } }
                    }
                }
            }
        }
    }

    private var headline: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.largeTitle.bold())
            Text(detail).foregroundStyle(.secondary)
        }
        .padding(.horizontal, 20)
        .frame(maxWidth: width == .regular ? 900 : 700, alignment: .leading)
        .accessibilityElement(children: .combine)
        .animation(.smooth, value: model.link)
    }

    private var title: String {
        guard model.tv != nil else { return "Pair Your TV" }
        switch model.link {
        case .checking: return "Looking for Visor"
        case .connected: return "Visor Is Ready"
        case .trouble: return "Visor Does Not Answer"
        }
    }

    private var detail: String {
        guard let tv = model.tv else { return "Visor shows a code, this app takes it." }
        if case .trouble(let why) = model.link { return why }
        return "\(tv.name), \(tv.address.host)"
    }

    private var unpaired: some View {
        VStack(alignment: .leading, spacing: 20) {
            Text("On the TV, go to Visor Setup → System → Phone Link and turn it on. Then Paired Devices → Pair New Device.")
            Button { model.sheet = .pair(nil) } label: { Text("Pair").frame(maxWidth: .infinity) }
                .buttonStyle(.glassProminent)
                .controlSize(.large)
        }
    }

    private var paired: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let wrong {
                Button { model.openSettings(wrong.page, then: wrong.path) } label: {
                    Label(wrong.words, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(.orange)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 18)
                }
                .buttonStyle(.plain)
            }
            // two columns with room, so that no row stretches across the screen
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12), count: width == .regular ? 2 : 1), spacing: 12) {
                Button { mouse = true } label: { TVRow(title: "Mouse and Keyboard", symbol: "computermouse", detail: "Trackpad, gyro and typing") }
                    .buttonStyle(.plain)
                NavigationLink(value: TVRoute.play) { TVRow(title: "Play on TV", symbol: "play.tv", detail: model.play.serving ? "Playing" : "A video or a link") }
                    .buttonStyle(.plain)
                Button { model.tab = .packs } label: { TVRow(title: "Packs", symbol: "shippingbox", detail: packs.inUse.map { "\($0) is in use" } ?? "Sounds, icons and more") }
                    .buttonStyle(.plain)
                NavigationLink(value: TVRoute.spotify) { TVRow(title: "Spotify", symbol: "music.note", detail: "Spotify on the TV") }
                    .buttonStyle(.plain)
                NavigationLink(value: TVRoute.alerts) { TVRow(title: "Notifications", symbol: "bell", detail: model.alertsState(saved: alertsStep)) }
                    .buttonStyle(.plain)
            }
        }
        .task(id: model.tv) { if packs.state == nil { await packs.load(model) } }
    }

    /// One line, only when something is wrong, and the page that fixes it.
    private var wrong: (words: String, page: SettingsRoute, path: [SettingsRoute])? {
        if case .trouble = model.link { return ("See what is wrong in Your TV", .yourTV, []) }
        for id in StepPage.checks where model.steps.results[id]?.failed == true {
            return ("The \(StepPage.of(id).title) check failed", .diagnostics, [.step(id)])
        }
        return nil
    }
}

private struct TVRow: View {
    let title: LocalizedStringKey
    let symbol: String
    let detail: String

    var body: some View {
        HStack {
            Label {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.title3.bold())
                    Text(detail).font(.footnote).foregroundStyle(.secondary).lineLimit(1)
                }
            } icon: {
                // one width for all, so that the titles line up
                Image(systemName: symbol).font(.title2).foregroundStyle(.tint).frame(width: 36)
            }
            Spacer()
            Image(systemName: "chevron.forward").font(.footnote.bold()).foregroundStyle(.tertiary)
        }
        .padding(18)
        .background(Color(red: 0.09, green: 0.063, blue: 0.122), in: .rect(cornerRadius: 26))
        .contentShape(.rect(cornerRadius: 26))
    }
}
