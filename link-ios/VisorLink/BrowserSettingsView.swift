import Network
import SwiftUI
import UniformTypeIdentifiers
import VisorCore

/// Where the settings sheet opens.
enum BrowserSettingsStart: String, Identifiable {
    case first, proxy, addons
    var id: String { rawValue }
}

private enum BrowserPageRoute: Hashable { case proxy, addons }

struct BrowserSettingsView: View {
    let start: BrowserSettingsStart
    @Environment(\.dismiss) private var dismiss
    @State private var path: [BrowserPageRoute] = []
    @State private var asksData = false
    @State private var asksFavorites = false
    @State private var clearing = false

    private var browser: BrowserModel { .shared }

    var body: some View {
        NavigationStack(path: $path) {
            Form {
                Section {
                    Toggle("Ad Block", isOn: Binding(get: { browser.shelf.adBlock }, set: { browser.setAdBlock($0) }))
                } footer: {
                    Text("Blocks a short list of well known ad and tracker sites. Much simpler than a real ad blocker.")
                }
                Section {
                    NavigationLink(value: BrowserPageRoute.proxy) { LabeledContent("Proxy", value: browser.proxy.on ? "On" : "Off") }
                    NavigationLink(value: BrowserPageRoute.addons) { LabeledContent("Add-ons", value: "Experimental") }
                }
                Section {
                    Button(role: .destructive) { asksData = true } label: {
                        HStack {
                            Text("Clear Browser Data")
                            Spacer()
                            if clearing { ProgressView() }
                        }
                    }
                    .disabled(clearing)
                    .confirmationDialog("Clear Browser Data?", isPresented: $asksData, titleVisibility: .visible) {
                        Button("Clear", role: .destructive) { clear() }
                    } message: {
                        Text("Cookies, sign ins, site data and recent sites of this browser go. Favorites stay.")
                    }
                    Button("Clear Favorites", role: .destructive) { asksFavorites = true }
                        .disabled(browser.shelf.favorites.isEmpty)
                        .confirmationDialog("Clear Favorites?", isPresented: $asksFavorites, titleVisibility: .visible) {
                            Button("Clear", role: .destructive) { browser.clearFavorites() }
                        }
                }
            }
            .navigationTitle("Browser Settings")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } }
            }
            .navigationDestination(for: BrowserPageRoute.self) { route in
                switch route {
                case .proxy: BrowserProxyPage()
                case .addons: BrowserAddonsPage()
                }
            }
        }
        .onAppear {
            if start == .proxy { path = [.proxy] }
            if start == .addons { path = [.addons] }
        }
    }

    private func clear() {
        clearing = true
        Task {
            await browser.clearData()
            clearing = false
        }
    }
}

struct BrowserProxyPage: View {
    @State private var proxy = BrowserModel.shared.proxy
    @State private var port = BrowserModel.shared.proxy.port > 0 ? String(BrowserModel.shared.proxy.port) : ""
    @State private var password = BrowserModel.shared.proxyPassword
    @State private var seen: String?
    @State private var testing = false

    private var filled: WebProxy {
        var p = proxy
        p.host = p.host.trimmingCharacters(in: .whitespaces)
        p.port = Int(port) ?? 0
        return p
    }

    var body: some View {
        Form {
            Section {
                Toggle("Use Proxy", isOn: $proxy.on)
                    .disabled(!filled.usable)
            } footer: {
                Text("For this browser only. Video inside a page may not go through it. A real VPN for the whole device needs a VPN app.")
            }
            Section {
                Picker("Type", selection: $proxy.kind) {
                    Text("HTTP").tag(WebProxy.Kind.http)
                    Text("SOCKS5").tag(WebProxy.Kind.socks5)
                }
                field("Server", text: $proxy.host, keyboard: .URL)
                field("Port", text: $port, keyboard: .numberPad)
                field("Name", text: $proxy.user, keyboard: .default)
                LabeledContent("Password") {
                    SecureField("Optional", text: $password).multilineTextAlignment(.trailing)
                }
                LabeledContent {
                    PasteButton(payloadType: String.self) { found in
                        let text = found.first ?? ""
                        Task { @MainActor in fill(text) }
                    }
                } label: {
                    Text("Paste a Proxy Line")
                }
            }
            Section {
                Button { test() } label: {
                    HStack {
                        Text("Test")
                        Spacer()
                        if testing { ProgressView() }
                    }
                }
                .disabled(testing || !filled.usable)
                if let seen { Text(seen) }
            } footer: {
                Text("Asks api.ipify.org, through the proxy, which address it sees.")
            }
        }
        .navigationTitle("Proxy")
        .navigationBarTitleDisplayMode(.inline)
        .onDisappear { BrowserModel.shared.setProxy(filled, password: password) }
    }

    private func field(_ name: LocalizedStringKey, text: Binding<String>, keyboard: UIKeyboardType) -> some View {
        LabeledContent(name) {
            TextField(name, text: text)
                .multilineTextAlignment(.trailing)
                .keyboardType(keyboard)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
        }
    }

    private func fill(_ text: String) {
        guard let read = WebProxy.parse(text) else {
            seen = "That is not a proxy line."
            return
        }
        var new = read.proxy
        new.on = proxy.on
        proxy = new
        port = String(new.port)
        password = read.password
    }

    private func test() {
        guard let through = filled.configuration(password: password), let url = URL(string: "https://api.ipify.org") else { return }
        testing = true
        seen = nil
        Task {
            let setup = URLSessionConfiguration.ephemeral
            setup.proxyConfigurations = [through]
            setup.timeoutIntervalForRequest = 15
            let session = URLSession(configuration: setup)
            defer { session.invalidateAndCancel() }
            let answer = try? await session.data(from: url)
            let address = answer.flatMap { WebProxy.seenAddress(String(decoding: $0.0.prefix(100), as: UTF8.self)) }
            seen = address.map { "Sites see \($0)" } ?? "The proxy did not answer."
            testing = false
        }
    }
}

struct BrowserAddonsPage: View {
    @State private var files = false
    @State private var asking: BrowserAddon?

    private var browser: BrowserModel { .shared }
    private var addons: BrowserAddons { browser.addons }

    var body: some View {
        Form {
            Section {
                Button("Import from Files", systemImage: "folder") { files = true }
                    .disabled(addons.working)
                if let problem = addons.problem { Text(problem).foregroundStyle(.orange) }
            } footer: {
                Text("Experimental. A web extension as a zip or a folder. Not every one works here, and Visor Link brings none.")
            }
            if !addons.list.isEmpty {
                Section {
                    ForEach(addons.list) { row($0) }
                        .onDelete { gone in
                            for id in gone.map({ addons.list[$0].id }) { addons.remove(id) }
                            apply()
                        }
                }
            }
        }
        .navigationTitle("Add-ons")
        .navigationBarTitleDisplayMode(.inline)
        .fileImporter(isPresented: $files, allowedContentTypes: [.zip, .folder]) { result in
            if case .success(let url) = result { Task { await addons.add(url) } }
        }
        .alert("Turn On \(asking?.name ?? "Add-on")?", isPresented: Binding(get: { asking != nil }, set: { if !$0 { asking = nil } }),
               presenting: asking) { addon in
            Button("Turn On") {
                addons.turn(addon.id, on: true)
                apply()
            }
            Button("Cancel", role: .cancel) {}
        } message: { addon in
            Text(addon.wants.isEmpty ? "It asks for nothing special." : "It can:\n" + addon.wants.joined(separator: "\n"))
        }
    }

    private func row(_ addon: BrowserAddon) -> some View {
        Toggle(isOn: Binding(get: { addon.on }, set: { on in
            if on {
                asking = addon
            } else {
                addons.turn(addon.id, on: false)
                apply()
            }
        })) {
            Text(addon.name)
            if !addon.version.isEmpty { Text(addon.version) }
        }
    }

    private func apply() { Task { await browser.rebuild() } }
}
