import SwiftUI
import VisorCore

/// Every page of Settings. The first ones are its rows, the others open from a page.
enum SettingsRoute: Hashable {
    case yourTV, notifications, deckSetup, diagnostics, icon, updates, about, developer
    /// A check, the TV Picture or the TV Report, by Visor's id.
    case step(String)
    case log, alerts, deckADB, adb, connection, setupHere
}

/// A list with a page per row, as the Settings app does it: side by side with room, one after the other without.
struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @Environment(Updates.self) private var updates
    @Environment(\.horizontalSizeClass) private var width
    @AppStorage("alertsStep") private var alertsStep = 1
    private var steps: StepsModel { model.steps }

    var body: some View {
        @Bindable var model = model
        NavigationSplitView {
            list
        } detail: {
            NavigationStack(path: $model.settingsPath) {
                Group {
                    if let p = model.settingsPage { page(p).id(p) }
                    else { ContentUnavailableView("Settings", systemImage: "gear") }
                }
                .navigationDestination(for: SettingsRoute.self) { page($0) }
            }
            .modifier(Narrow())
        }
        .navigationSplitViewStyle(.balanced)
        // the picture and the report go when their page is left
        .onChange(of: trail) { old, new in
            if StepPage.shares.contains(where: { old.contains(.step($0)) && !new.contains(.step($0)) }) { steps.leave() }
        }
        .onChange(of: width, initial: true) { _, now in
            if now == .regular && model.settingsPage == nil { model.settingsPage = .yourTV }
        }
        .onAppear(perform: pose)
        .task(id: model.tv) { await steps.load(model, quiet: true) }
    }

    private var trail: [SettingsRoute] { (model.settingsPage.map { [$0] } ?? []) + model.settingsPath }

    private var selection: Binding<SettingsRoute?> {
        Binding(get: { model.settingsPage }, set: { new in
            if new != model.settingsPage { model.settingsPath = [] }
            model.settingsPage = new
        })
    }

    private var list: some View {
        List(selection: selection) {
            Section {
                row(.yourTV, "Your TV", tvState, "tv", .blue)
                row(.notifications, "Notifications", model.alertsState(saved: alertsStep), "bell.badge.fill", .red)
                row(.deckSetup, "Visor Setup", MenuState.deckSetup(list: steps.list, ranAll: steps.ranAll), "wrench.and.screwdriver.fill", .orange)
                row(.diagnostics, "Diagnostics", diagnostics, "stethoscope", .green)
            }
            Section {
                if UIApplication.shared.supportsAlternateIcons { row(.icon, "App Icon", AppIconView.name(model.iconName), "app.fill", .indigo) }
                row(.updates, "Updates", updates.newer.map { "\($0.version) is ready" } ?? "Version \(Updates.version)", "arrow.down.circle.fill", .gray)
                row(.about, "About", "Visor Link \(Updates.version)", "info.circle.fill", .gray)
                row(.developer, "Developer Tools", "ADB and connection", "hammer.fill", .gray)
            }
        }
        .navigationTitle("Settings")
    }

    private func row(_ route: SettingsRoute, _ title: LocalizedStringKey, _ state: String, _ symbol: String, _ color: Color) -> some View {
        NavigationLink(value: route) {
            Label {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                    Text(state).font(.footnote).foregroundStyle(.secondary)
                }
            } icon: {
                Image(systemName: symbol)
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 29, height: 29)
                    .background(color.gradient, in: .rect(cornerRadius: 7))
            }
        }
    }

    private var tvState: String {
        guard let tv = model.tv else { return "Not paired" }
        switch model.link {
        case .checking: return "\(tv.name), looking"
        case .connected: return "\(tv.name), connected"
        case .trouble: return "\(tv.name), not connected"
        }
    }

    private var diagnostics: String {
        let ids = StepPage.checks + (steps.list?.steps(in: .check).map(\.id).filter { !StepPage.checks.contains($0) } ?? [])
        return MenuState.diagnostics(outcomes: ids.compactMap { steps.results[$0]?.failed }, kept: ids.compactMap { steps.step($0)?.tv })
    }

    @ViewBuilder private func page(_ r: SettingsRoute) -> some View {
        switch r {
        case .yourTV: YourTVPage()
        case .notifications: NotificationsPage()
        case .deckSetup: DeckSetupPage()
        case .diagnostics: DiagnosticsPage()
        case .icon: AppIconView()
        case .updates: UpdatesView()
        case .about: AboutPage()
        case .developer: DeveloperView()
        case .step(let id): StepDetail(id: id)
        case .log: LogView()
        case .alerts: AlertsView()
        case .deckADB: DeckADBPage()
        case .adb: AdbView()
        case .connection: ConnectionView()
        case .setupHere: SetupView()
        }
    }

    /// For the pictures.
    private func pose() {
        guard model.demo, model.settingsPath.isEmpty, let name = model.demoOpen else { return }
        let open: [String: (SettingsRoute, [SettingsRoute])] = [
            "tvpage": (.yourTV, []), "notifications": (.notifications, []), "deckSetup": (.deckSetup, []), "stepsfix": (.deckSetup, []),
            "diagnostics": (.diagnostics, []), "check": (.diagnostics, [.step("test.mouse")]), "picture": (.diagnostics, [.step("tv.picture")]),
            "report": (.diagnostics, [.step("tv.report")]), "about": (.about, []), "connection": (.developer, [.connection]),
            "icon": (.icon, []), "adb": (.developer, [.adb]), "setup": (.deckSetup, [.setupHere]), "updates": (.updates, []),
        ]
        guard let to = open[name] else { return }
        model.settingsPage = to.0
        model.settingsPath = to.1
    }
}

/// On a wide page the rows stay in the middle, they do not stretch across the screen.
private struct Narrow: ViewModifier {
    @State private var width: CGFloat = 0

    func body(content: Content) -> some View {
        content
            .contentMargins(.horizontal, width > 740 ? (width - 700) / 2 : nil, for: .scrollContent)
            .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
    }
}
