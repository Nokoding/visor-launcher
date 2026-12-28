import SwiftUI
import VisorCore

// The pages behind the rows of Settings.

/// Everything about the one TV.
struct YourTVPage: View {
    @Environment(AppModel.self) private var app
    @State private var asks = false
    @State private var checking = false

    var body: some View {
        StepHost { setUp in
            Form {
                if let tv = app.tv {
                    Section {
                        LabeledContent("Name", value: tv.name)
                        LabeledContent("Address", value: "\(tv.address.host):\(tv.address.port)")
                        LabeledContent("Status", value: status)
                        if let deck = app.steps.list?.deck, !deck.isEmpty { LabeledContent("Visor Version", value: deck) }
                        Button { check() } label: { HStack { Text("Check Again"); Spacer(); if checking { ProgressView() } } }.disabled(checking)
                        NavigationLink("Change Address", value: SettingsRoute.connection)
                    } footer: {
                        if case .trouble(let why) = app.link { Text(why).foregroundStyle(.orange) }
                    }
                    StepState()
                    if let list = app.steps.list, !list.steps(in: .yourTV).isEmpty {
                        Section("On the TV") { ForEach(list.steps(in: .yourTV)) { StepRow(step: $0, setUp: setUp) } }
                    }
                    Section {
                        Button("Pair Another TV") { app.sheet = .pair(nil) }
                        Button("Unpair", role: .destructive) { asks = true }
                            .confirmationDialog("Unpair \(tv.name)?", isPresented: $asks, titleVisibility: .visible) {
                                Button("Unpair", role: .destructive) { app.unpair() }
                            } message: {
                                Text("This device forgets the TV. To remove it on the TV too, use Paired Devices in Visor.")
                            }
                    }
                } else {
                    Section { Button("Pair a TV", systemImage: "link") { app.sheet = .pair(nil) } }
                }
            }
        }
        .navigationTitle("Your TV")
    }

    private var status: String {
        switch app.link {
        case .checking: "Looking"
        case .connected: "Connected"
        case .trouble: "Not connected"
        }
    }

    private func check() {
        checking = true
        Task {
            await app.check()
            await app.steps.load(app)
            checking = false
        }
    }
}

/// Set Up Everything, then the single lines.
struct DeckSetupPage: View {
    @Environment(AppModel.self) private var app
    private var steps: StepsModel { app.steps }

    var body: some View {
        StepHost { setUp in
            Form {
                StepState()
                if let list = steps.list {
                    let lines = list.steps(in: .deckSetup)
                    if let all = lines.first(where: { $0.id == "setup.all" }) { everything(all, setUp) }
                    Section("One at a Time") { ForEach(lines.filter { $0.id != "setup.all" }) { StepRow(step: $0, setUp: setUp) } }
                }
                Section {
                    NavigationLink("Setup from This Device", value: SettingsRoute.setupHere)
                } footer: {
                    Text("Without Visor's help, over this device's own ADB. It can also install an APK on the TV.")
                }
            }
        }
        .navigationTitle("Visor Setup")
    }

    private func everything(_ all: TVStep, _ setUp: @escaping (String) -> Void) -> some View {
        Section {
            Button {
                if TVGuide.opens(why: all.why) { setUp(all.id) } else { steps.run(all.id, app) }
            } label: {
                HStack(spacing: 10) {
                    if steps.running == all.id { ProgressView() }
                    Text(steps.running == all.id ? "Setting Up" : "Set Up Everything")
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
            .disabled((!all.ok && !TVGuide.opens(why: all.why)) || steps.running != nil)
            .listRowInsets(EdgeInsets())
            .listRowBackground(Color.clear)
        } footer: {
            if let r = steps.results[all.id] {
                Text(r.failed ? "\(r.text) Code: \(r.code)" : r.text).foregroundStyle(r.failed ? .orange : .green)
            } else {
                Text("One tap. If the TV needs you, it shows one step at a time.")
            }
        }
    }
}

struct DiagnosticsPage: View {
    @Environment(AppModel.self) private var app
    private var steps: StepsModel { app.steps }

    /// The known ones, then any this app does not know yet.
    private func ids(_ known: [String], _ place: StepPlace) -> [String] {
        known + (steps.list?.steps(in: place).map(\.id).filter { !known.contains($0) } ?? [])
    }

    var body: some View {
        StepHost { setUp in
            Form {
                StepState()
                Section("Checks") {
                    ForEach(ids(StepPage.checks, .check), id: \.self) { row($0, state: last($0)) }
                }
                Section("Share") {
                    ForEach(ids(StepPage.shares, .share), id: \.self) { row($0, state: steps.files[$0] == nil ? nil : "Ready to share") }
                }
                Section {
                    NavigationLink(value: SettingsRoute.log) { Label("Activity", systemImage: "list.bullet.rectangle") }
                } footer: {
                    Text("What this app sent to the TV.")
                }
                if let more = steps.list?.steps(in: .more), !more.isEmpty {
                    Section("More") { ForEach(more) { StepRow(step: $0, setUp: setUp) } }
                }
            }
        }
        .navigationTitle("Diagnostics")
    }

    private func row(_ id: String, state: String?) -> some View {
        let step = steps.step(id)
        let page = StepPage.of(id, title: step?.title ?? "", about: step?.about ?? "")
        return NavigationLink(value: SettingsRoute.step(id)) {
            Label {
                VStack(alignment: .leading, spacing: 2) {
                    Text(page.title)
                    if let state { Text(state).font(.footnote).foregroundStyle(.secondary) }
                }
            } icon: {
                Image(systemName: page.symbol)
            }
        }
    }

    private func last(_ id: String) -> String {
        if steps.running == id { return "Running" }
        if let r = steps.results[id] { return r.failed ? "Failed" : "Passed" }
        let kept = steps.step(id)?.tv ?? ""
        return kept.isEmpty ? "Never run" : kept
    }
}

/// Visor's own connection to its TV.
struct DeckADBPage: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        StepHost { setUp in
            Form {
                StepState()
                if let list = app.steps.list {
                    Section {
                        ForEach(list.steps(in: .deckADB)) { StepRow(step: $0, setUp: setUp) }
                    } footer: {
                        Text("Visor uses this connection to set itself up. It is not the ADB Terminal of this device.")
                    }
                }
            }
        }
        .navigationTitle("Visor's ADB")
    }
}

/// What goes to the TV.
struct NotificationsPage: View {
    @Environment(AppModel.self) private var app
    @AppStorage("alertsStep") private var saved = 1
    @State private var sending = false
    @State private var said: String?
    private var device: String { UIDevice.current.model }

    var body: some View {
        Form {
            Section {
                NavigationLink(value: SettingsRoute.alerts) {
                    LabeledContent("\(device) Alerts", value: app.alertsState(saved: saved))
                }
            } footer: {
                Text("The TV gets this \(device)'s notifications over Bluetooth. A guide sets it up, one step at a time.")
            }
            Section {
                Button("Send Test Alert", systemImage: "bell.badge") {
                    Task { said = await TestAlert.send() ?? "Go to the Home Screen now. The test alert comes in five seconds. Watch the TV." }
                }
                Button {
                    Task {
                        sending = true
                        let r = await app.sendTest()
                        said = r == .ok ? "Sent. A test card shows on the TV." : r.message
                        sending = false
                    }
                } label: {
                    HStack { Label("Send Test Note", systemImage: "paperplane"); Spacer(); if sending { ProgressView() } }
                }
                .disabled(sending || app.tv == nil)
            } footer: {
                if let said { Text(said) }
                else { Text("A test alert goes through Bluetooth, like a real one. A test note goes from this app over Wi-Fi.") }
            }
        }
        .animation(.smooth, value: said)
        .navigationTitle("Notifications")
    }
}

struct AboutPage: View {
    var body: some View {
        Form {
            Section {
                LabeledContent("Version", value: Updates.version)
                Link("Source Code", destination: URL(string: "https://github.com/\(AppRelease.repo)")!)
            } footer: {
                Text("Visor Link talks to your TV over your own Wi-Fi, without encryption. It asks Spotify when you sign the TV in, and GitHub once a day whether there is an update. Links and web pages you open go to their sites. There is no account, no ads and no tracking.")
            }
        }
        .navigationTitle("About")
    }
}
