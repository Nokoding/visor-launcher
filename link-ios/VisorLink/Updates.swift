import SwiftUI
import VisorCore

/// Looks for a newer iPhone and iPad version among Visor's releases on GitHub. It only says so: iOS does not let an app
/// install itself, the tool that installed this one does that.
@MainActor @Observable
final class Updates {
    static let version = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"

    /// The newest one on GitHub, whatever runs here.
    private var found: AppRelease?
    /// Only when it is newer than this app, asked anew each time.
    var newer: AppRelease? { found?.update(for: Self.version) }
    private(set) var checking = false
    private(set) var problem: String?
    private(set) var last = UserDefaults.standard.object(forKey: "updateCheck") as? Date

    func checkDaily() async {
        if newer == nil, let last, last.timeIntervalSinceNow > -86_400, last <= .now { return }
        await check()
    }

    func check() async {
        guard !checking else { return }
        checking = true
        problem = nil
        defer { checking = false }
        var r = URLRequest(url: AppRelease.list, timeoutInterval: 15)
        r.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        let session = URLSession(configuration: .ephemeral)
        defer { session.finishTasksAndInvalidate() }
        guard let (data, response) = try? await session.data(for: r), let status = (response as? HTTPURLResponse)?.statusCode else {
            problem = "GitHub did not answer."
            return
        }
        switch status {
        case 200:
            guard let list = AppRelease.newest(data) else { problem = "GitHub sent something this app cannot read."; return }
            found = list
            last = .now
            UserDefaults.standard.set(last, forKey: "updateCheck")
        case 403, 429: problem = "GitHub had too many questions from this network. Try again in an hour."
        default: problem = "GitHub said no (\(status)). Try again later."
        }
    }
}

struct UpdatesView: View {
    @Environment(Updates.self) private var updates

    var body: some View {
        Form {
            Section {
                LabeledContent("On This Device", value: Updates.version)
                if let n = updates.newer { LabeledContent("New", value: n.version) }
                else if let last = updates.last { LabeledContent("Last Checked") { Text(last, format: .relative(presentation: .named)) } }
            } footer: {
                if let p = updates.problem { Text(p).foregroundStyle(.orange) }
                else if updates.newer == nil && updates.last != nil { Text("You have the newest version.") }
            }
            if let n = updates.newer {
                if !n.notes.isEmpty { Section("What Is New") { ForEach(n.notes, id: \.self) { Text($0) } } }
                Section {
                    Link(destination: n.page) { Label("Open Download Page", systemImage: "safari") }
                } footer: {
                    Text("Download the .ipa there and install it over this one with iloader, SideStore or AltStore. Use the same Apple ID as before and the TV stays paired.")
                }
            }
            Section {
                Button { Task { await updates.check() } } label: {
                    HStack { Text("Check Now"); Spacer(); if updates.checking { ProgressView() } }
                }
                .disabled(updates.checking)
            }
        }
        .navigationTitle("Updates")
    }
}
