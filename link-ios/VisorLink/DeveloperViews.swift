import Charts
import SwiftUI
import VisorCore

/// Tools for testing. Nothing here is needed from day to day.
struct DeveloperView: View {
    var body: some View {
        List {
            Section {
                NavigationLink(value: SettingsRoute.adb) { Label("ADB Terminal", systemImage: "terminal") }
                NavigationLink(value: SettingsRoute.deckADB) { Label("Visor's ADB", systemImage: "cable.connector") }
                NavigationLink(value: SettingsRoute.connection) { Label("Connection", systemImage: "wifi") }
            }
        }
        .navigationTitle("Developer Tools")
    }
}

struct LogView: View {
    @Environment(AppModel.self) private var app

    private var text: String {
        app.log.lines.map { "\($0.when.formatted(.iso8601))  \($0.what)  \($0.status == 0 ? "no answer" : String($0.status))  \($0.ms) ms" }.joined(separator: "\n")
    }

    var body: some View {
        List {
            Section {
                ForEach(app.log.lines) { l in
                    HStack {
                        Image(systemName: l.fine ? "checkmark.circle" : "xmark.circle").foregroundStyle(l.fine ? .green : .orange).accessibilityLabel(l.fine ? "Worked" : "Failed")
                        VStack(alignment: .leading, spacing: 2) {
                            Text(l.what)
                            Text(l.when, format: .dateTime.day().month().hour().minute().second()).font(.footnote).foregroundStyle(.secondary)
                        }
                        Spacer()
                        Text(l.status == 0 ? "No answer" : l.fine ? "\(l.ms) ms" : "Error \(l.status)").foregroundStyle(.secondary).monospacedDigit()
                    }
                }
            } footer: { if !app.log.lines.isEmpty { Text("What was sent and how long the TV took. Never what a message says, a code or a token.") } }
        }
        .overlay { if app.log.lines.isEmpty { ContentUnavailableView("Nothing Sent Yet", systemImage: "list.bullet.rectangle") } }
        .navigationTitle("Activity")
        .toolbar {
            ToolbarItemGroup(placement: .primaryAction) {
                ShareLink(item: text)
                Button("Clear", systemImage: "trash") { app.clearLog() }
            }
        }
    }
}

struct ConnectionView: View {
    @Environment(AppModel.self) private var app
    @State private var typed = ""
    @State private var pinging = false

    private var times: [Int] { app.log.times() }
    private var typedAddress: TVAddress? { TVAddress(typed: typed) }

    var body: some View {
        Form {
            if let tv = app.tv {
                Section {
                    TextField("192.168.1.50:8765", text: $typed)
                        .keyboardType(.numbersAndPunctuation).textInputAutocapitalization(.never).autocorrectionDisabled()
                    Button("Save Address") { if let a = typedAddress { Task { await app.move(to: a) } } }
                        .disabled(typedAddress == nil || typedAddress == tv.address)
                } header: { Text("TV Address") } footer: { Text("The port is Link Port in Visor Setup on the TV. When the router gives the TV a new address, the app looks for it by itself.") }
                Section {
                    if times.count > 1 {
                        Chart(Array(times.enumerated()), id: \.offset) { BarMark(x: .value("Ping", Double($0.offset)), y: .value("Milliseconds", $0.element)) }
                            .chartXAxis(.hidden)
                            .chartXScale(domain: -0.7...Double(times.count) - 0.3)
                            .frame(height: 140)
                            .padding(.vertical, 6)
                    }
                    if let last = times.last {
                        LabeledContent("Last", value: "\(last) ms")
                        LabeledContent("Average", value: "\(times.reduce(0, +) / times.count) ms")
                        LabeledContent("Slowest", value: "\(times.max() ?? last) ms")
                    }
                    Button { ping() } label: { HStack { Text("Ping Now"); Spacer(); if pinging { ProgressView() } } }.disabled(pinging)
                } header: { Text("How Fast the TV Answers") } footer: {
                    if case .trouble(let why) = app.link { Text(why).foregroundStyle(.orange) }
                    else { Text("Requests to the TV go straight to it, also when your Wi-Fi settings have a proxy.") }
                }
            } else { Section { Button("Pair a TV") { app.sheet = .pair(nil) } } }
        }
        .navigationTitle("Connection")
        .onAppear { if let a = app.tv?.address { typed = "\(a.host):\(a.port)" } }
        .onChange(of: app.tv?.address) { _, a in if let a { typed = "\(a.host):\(a.port)" } }
    }

    private func ping() {
        pinging = true
        Task {
            await app.check()
            pinging = false
        }
    }
}
