import SwiftUI
import UIKit
import VisorCore

/// ADB Terminal: connect with one tap, or pair by hand, then run shell commands on the TV.
struct AdbView: View {
    @Environment(AppModel.self) private var app
    @State private var command = ""
    private let adb = AdbController.shared

    private static let readyCommands = [
        ("Casting Log", "logcat -d -s DeckMiracast DeckAirPlay | tail -n 60"),
        ("TV Model", "getprop ro.product.model; getprop ro.build.version.release"),
        ("Memory", "cat /proc/meminfo | head -n 3"),
        ("Apps You Added", "pm list packages -3"),
    ]

    var body: some View {
        Form {
            AdbConnectSection(footer: "The first time the TV asks, and you press OK on its remote. After that it connects by itself. Needs Visor 2.67 and Wireless debugging on.")
            Section {
                ScrollView {
                    Text(adb.output)
                        .font(.system(.footnote, design: .monospaced))
                        .textSelection(.enabled)
                        .frame(maxWidth: .infinity, alignment: .leading)
                }
                .defaultScrollAnchor(.bottom)
                // the wide page's margins are not for this small one
                .contentMargins(.horizontal, 0, for: .scrollContent)
                .frame(height: 260)
                HStack {
                    TextField("pm list packages | head", text: $command)
                        .font(.system(.body, design: .monospaced))
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                        .keyboardType(.asciiCapable)
                        .submitLabel(.send)
                        .onSubmit(run)
                    if adb.busy {
                        Button("Stop", systemImage: "stop.fill", role: .destructive) { adb.stop() }.labelStyle(.iconOnly).buttonStyle(.borderless)
                    } else {
                        Button("Run", systemImage: "arrow.up.circle.fill", action: run).labelStyle(.iconOnly).buttonStyle(.borderless).font(.title2)
                            .disabled(command.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                }
            } header: {
                Text("Terminal")
            } footer: {
                Text("Each command runs in a new shell on the TV, so cd and variables do not carry over.")
            }
            AdbByHandSection()
            AdbKeySection()
        }
        .navigationTitle("ADB Terminal")
        .navigationBarTitleDisplayMode(.inline)
        .toolbarVisibility(.hidden, for: .tabBar)
        .toolbar {
            ToolbarItem(placement: .primaryAction) {
                Menu("More", systemImage: "ellipsis") {
                    Menu("Ready Commands", systemImage: "text.badge.plus") { ForEach(Self.readyCommands, id: \.0) { title, line in Button(title) { adb.run(line) } } }
                        .disabled(adb.busy)
                    Menu("History", systemImage: "clock.arrow.circlepath") {
                        // picking one puts it in the field, Run sends it
                        ForEach(adb.history.items.reversed(), id: \.self) { line in Button(line) { command = line } }
                    }
                    .disabled(adb.history.items.isEmpty)
                    Button("Copy Output", systemImage: "doc.on.doc") { UIPasteboard.general.string = adb.output }
                    ShareLink("Share Output", item: adb.output)
                    Button("Clear Output", systemImage: "eraser") { adb.clearOutput() }
                }
            }
        }
        .onAppear { adb.connectByItself(app) }
    }

    private func run() {
        guard !adb.busy, AdbInput.command(command) == nil else { return }
        adb.run(command)
        command = ""
    }
}

/// The state and the one button, on both ADB screens.
struct AdbConnectSection: View {
    let footer: String
    @Environment(AppModel.self) private var app
    @State private var code = ""
    private let adb = AdbController.shared

    var body: some View {
        Section {
            Label(adb.status, systemImage: adb.connected ? "checkmark.circle.fill" : "circle.dashed")
                .foregroundStyle(adb.connected ? .green : .secondary)
            if let t = adb.trouble, !adb.busy { TroubleLine(trouble: t) }
            Button(adb.connected ? "Connect Again" : "Connect", systemImage: "bolt") { adb.oneTap(app, mayAsk: true) }
                .disabled(adb.busy)
            if let working = adb.working {
                HStack {
                    ProgressView()
                    Text(working).padding(.leading, 6)
                    Spacer()
                    Button("Stop", role: .destructive) { adb.stop() }.buttonStyle(.borderless)
                }
            }
            if !adb.connected {
                Text("Or use the TV's code: on the TV open Settings → System → Developer Options → Wireless Debugging, turn it on, tap Pair Device with Pairing Code and leave it open.")
                    .font(.footnote).foregroundStyle(.secondary)
                if app.steps.step("open.wireless")?.ok == true {
                    Button("Open Developer Options on the TV", systemImage: "gearshape") { app.steps.run("open.wireless", app) }
                        .disabled(app.steps.running != nil)
                }
                TextField("6 digit code from the TV", text: $code).keyboardType(.numberPad)
                Button {
                    guard let six = AdbInput.code(code) else { return }
                    code = ""   // single use, not left on the screen
                    adb.pairWithCode(app, code: six)
                } label: {
                    Text("Pair With Code").frame(maxWidth: .infinity)
                }
                .buttonStyle(.glassProminent)
                .controlSize(.large)
                .disabled(adb.busy || AdbInput.code(code) == nil)
            }
            if adb.needsLab { Button("Open It on the TV", systemImage: "tv") { adb.openLab(app) } }
            if adb.needsPair { Button("Pair a TV", systemImage: "link") { app.sheet = .pair(nil) } }
            if adb.connected { Button("Disconnect", systemImage: "xmark.circle") { adb.disconnect() } }
        } header: {
            Text("TV")
        } footer: {
            Text(footer)
        }
        .task(id: app.tv) { if app.tv != nil { await app.steps.load(app, quiet: true) } }
    }
}

/// Wireless debugging's own pairing, typed from the TV's screen.
private struct AdbByHandSection: View {
    @Environment(AppModel.self) private var app
    @AppStorage("adbHost") private var host = ""
    @State private var pairPort = ""
    @State private var connectPort = ""
    @State private var code = ""
    @State private var finder = AdbFinder()
    /// Which port is being looked for.
    @State private var looking: String?
    @State private var open = false
    private let adb = AdbController.shared

    private var pairAddress: TVAddress? { address(pairPort) }
    private var connectAddress: TVAddress? { address(connectPort) }

    private func address(_ port: String) -> TVAddress? {
        AdbInput.port(port).flatMap { TVAddress(host: AdbInput.cleanHost(host), port: $0) }
    }

    var body: some View {
        Section {
            DisclosureGroup("Pair or Connect by Hand", isExpanded: $open) {
                Text("1. Pair, once per TV. On the TV: Settings → System → Developer Options → Wireless Debugging on, then Pair Device with Pairing Code. Keep that pop up open. It shows an address with a port and a 6 digit code.")
                    .font(.footnote).foregroundStyle(.secondary)
                TextField("TV address, like 192.168.1.50", text: $host)
                    .keyboardType(.numbersAndPunctuation).textInputAutocapitalization(.never).autocorrectionDisabled()
                if !host.isEmpty, let wrong = AdbInput.host(host) { Text(wrong).font(.footnote).foregroundStyle(.orange) }
                TextField("Pairing port, from the pop up", text: $pairPort).keyboardType(.numberPad)
                TextField("6 digit pairing code", text: $code).keyboardType(.numberPad)
                Button("Find Pairing Port", systemImage: "magnifyingglass") { find(AdbFinder.pairing) }
                if looking == AdbFinder.pairing { results { pairPort = $0 } }
                Button("Pair", systemImage: "link") {
                    guard let a = pairAddress, let six = AdbInput.code(code) else { return }
                    code = ""   // single use, not left on the screen
                    adb.pair(a, code: six)
                }
                .disabled(adb.busy || pairAddress == nil || AdbInput.code(code) == nil)
                Text("2. Connect. The connect port is on the main Wireless Debugging screen, under IP address and port. It changes every time Wireless debugging is switched on. Port 5555 works too if you turned ADB over network on from a computer.")
                    .font(.footnote).foregroundStyle(.secondary)
                TextField("Connect port, from the main screen", text: $connectPort).keyboardType(.numberPad)
                Button("Find Connect Port", systemImage: "magnifyingglass") { find(AdbFinder.connect) }
                if looking == AdbFinder.connect { results { connectPort = $0 } }
                Button("Connect by Hand", systemImage: "cable.connector") { if let a = connectAddress { adb.connect(a) } }
                    .disabled(adb.busy || connectAddress == nil)
            }
        }
        .onAppear { if host.isEmpty, let a = app.tv?.address { host = a.host } }
        .onDisappear { stopLooking() }
    }

    @ViewBuilder private func results(_ port: @escaping (String) -> Void) -> some View {
        if finder.blocked {
            TroubleLine(trouble: StepTrouble("This device cannot look on the network. Turn on Local Network in Settings → Apps → Visor Link, then tap Find again.", "A-NET"))
        } else if finder.found.isEmpty {
            HStack { ProgressView(); Text("Looking on this network").foregroundStyle(.secondary).padding(.leading, 6) }
            Text("Nothing after a few seconds? Open that screen on the TV, or type the port it shows. Code: A-FIND").font(.footnote).foregroundStyle(.secondary)
        }
        ForEach(finder.found) { f in
            Button(f.name, systemImage: "tv") {
                Task {
                    guard let a = await TVFinder.address(of: f.endpoint) else { return }
                    host = a.host
                    port(String(a.port))
                }
            }
        }
    }

    private func find(_ type: String) {
        looking = type
        finder.start(type)
    }

    private func stopLooking() {
        looking = nil
        finder.stop()
    }
}

private struct AdbKeySection: View {
    @State private var asks = false
    private let adb = AdbController.shared

    var body: some View {
        Section {
            Button("Clear History", systemImage: "trash") { adb.clearHistory() }
                .disabled(adb.history.items.isEmpty)
            Button("Forget This Device's ADB Key", systemImage: "key.slash", role: .destructive) { asks = true }
                .disabled(adb.busy)
                .confirmationDialog("Forget the ADB key?", isPresented: $asks, titleVisibility: .visible) {
                    Button("Forget Key", role: .destructive) { adb.forgetKey() }
                } message: {
                    Text("Every TV then needs pairing again.")
                }
        } footer: {
            Text("The key lets this device run commands on every TV it paired with. It stays in the Keychain of this device.")
        }
    }
}
