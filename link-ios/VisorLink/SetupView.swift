import SwiftUI
import UniformTypeIdentifiers
import VisorCore

/// The one time steps that Android does not let Visor do for itself. Nothing runs without a tap.
struct SetupView: View {
    @Environment(AppModel.self) private var app
    @State private var picking = false
    private let adb = AdbController.shared

    private var off: Bool { !adb.connected || adb.busy }

    var body: some View {
        Form {
            AdbConnectSection(footer: "Android does not let an app do these steps for itself. Every command is printed in the terminal before it runs. Needs a connection.")
            Section {
                NavigationLink(value: SettingsRoute.adb) { Label("See the Terminal", systemImage: "terminal") }
            }
            ForEach(Setup.all) { list in part(list) }
            Section {
                Button("Run All Setup", systemImage: "play.fill") { adb.runSetup(Setup.all) }.disabled(off)
            } footer: {
                Text("Run All does the six lists above in order. It never turns Google TV's launcher off.")
            }
            part(Setup.check)
            Section {
                Button("Install an APK", systemImage: "square.and.arrow.down") { picking = true }
                    .disabled(off)
                    .fileImporter(isPresented: $picking, allowedContentTypes: [UTType(filenameExtension: "apk") ?? .data]) { result in
                        if case .success(let url) = result { adb.install(url) }
                    }
            } footer: {
                Text("Installs an app file from this device on the TV.")
            }
        }
        .navigationTitle("From This Device")
        .onAppear { adb.connectByItself(app) }
    }

    private func part(_ list: Setup.List) -> some View {
        Section {
            ForEach(Array(list.steps.enumerated()), id: \.offset) { i, step in
                HStack {
                    mark(adb.steps[list.id]?[i])
                    Text(step.title.prefix(1).uppercased() + step.title.dropFirst())
                }
            }
            Button("Run", systemImage: "play") { adb.runSetup([list]) }.disabled(off)
        } header: {
            Text(list.title)
        } footer: {
            Text(list.help)
        }
    }

    @ViewBuilder private func mark(_ state: Setup.State?) -> some View {
        switch state {
        case nil: Image(systemName: "circle").foregroundStyle(.tertiary).accessibilityLabel("Not run")
        case .running: ProgressView()
        case .done: Image(systemName: "checkmark.circle.fill").foregroundStyle(.green).accessibilityLabel("Done")
        case .ignored: Image(systemName: "minus.circle").foregroundStyle(.secondary).accessibilityLabel("Skipped, harmless")
        case .failed: Image(systemName: "xmark.circle.fill").foregroundStyle(.orange).accessibilityLabel("Did not finish")
        }
    }
}
