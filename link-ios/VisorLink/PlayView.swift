import PhotosUI
import SwiftUI
import VisorCore

/// TV → Play on TV. Sending starts by itself after the choice.
struct PlayView: View {
    @Environment(AppModel.self) private var app
    @Environment(PlayCenter.self) private var play
    @State private var photo: PhotosPickerItem?
    @State private var files = false
    @State private var mouse = false
    @State private var help = false

    var body: some View {
        @Bindable var play = play
        Form {
            BrowserRow()
            if play.phase != .idle { Section { now } }
            Section {
                // .current: the file as it is, not a copy that iOS encodes again
                PhotosPicker(selection: $photo, matching: .videos, preferredItemEncoding: .current) {
                    Label("Choose from Photos", systemImage: "photo.on.rectangle")
                }
                Button("Choose from Files", systemImage: "folder") { files = true }
                LabeledContent {
                    PasteButton(supportedContentTypes: [.url, .plainText]) { take($0) }
                        .labelStyle(.titleAndIcon)
                } label: {
                    Label("Paste Link", systemImage: "link")
                }
            } footer: {
                Text("A video file plays from this \(UIDevice.current.model), so keep Visor Link open. A link plays without it.")
            }
            Section {
                if let menu = play.menu, !menu.players.isEmpty {
                    Picker("Player", selection: $play.player) {
                        Text("The TV Decides").tag("")
                        ForEach(menu.players) { Text($0.name).tag($0.id) }
                        // the one chosen before is gone from the TV: it still needs a row
                        if !play.player.isEmpty, !menu.players.contains(where: { $0.id == play.player }) { Text("Not on the TV").tag(play.player) }
                    }
                } else {
                    LabeledContent("Player", value: "The TV Decides")
                }
            } footer: {
                if let note = play.menuNote { Text(note) }
            }
            // sent from the share sheet, or before the app was closed
            if play.phase == .idle, play.menu?.canStop == true {
                Section { StopOnTV() }
            }
            Section {
                Button("Mouse and Keyboard", systemImage: "computermouse") { mouse = true }
                    .disabled(app.tv == nil)
            } footer: {
                Text("Its play and volume buttons control the player.")
            }
            Section {
                Button("Share from Other Apps", systemImage: "square.and.arrow.up") { help = true }
            }
        }
        .navigationTitle("Play on TV")
        .navigationBarTitleDisplayMode(.inline)
        .navigationDestination(isPresented: $help) { ShareHelp() }
        // any web page can open a visorlink: address, so this one is asked about first
        .alert("Play This Link on the TV?", isPresented: Binding(get: { play.offered != nil }, set: { if !$0 { play.offered = nil } }),
               presenting: play.offered) { link in
            Button("Play on TV") { play.paste(link, app) }
            Button("Cancel", role: .cancel) {}
        } message: { link in
            Text(link)
        }
        .fileImporter(isPresented: $files, allowedContentTypes: [.movie, .video]) { result in
            if case .success(let url) = result { play.open(file: url, app) }
        }
        .onChange(of: photo) { _, chosen in
            guard let chosen else { return }
            photo = nil
            play.pick(chosen, app)
        }
        .fullScreenCover(isPresented: $mouse) { MouseView() }
        .modifier(BrowserCover())
        .fullScreenCover(isPresented: $play.covering) { PlayingView() }
        .task(id: app.tv) { await play.loadPlayers(app) }
        .sensoryFeedback(.error, trigger: play.phase) { _, now in if case .failed = now { true } else { false } }
        .animation(.smooth, value: play.phase)
    }

    /// The system's own Paste button, so iOS does not ask about the clipboard.
    private func take(_ found: [NSItemProvider]) {
        guard let first = found.first else { return }
        let paste: @Sendable (String) -> Void = { text in
            Task { @MainActor in play.paste(text, app) }
        }
        if first.canLoadObject(ofClass: URL.self) {
            _ = first.loadObject(ofClass: URL.self) { url, _ in paste(url?.absoluteString ?? "") }
        } else {
            _ = first.loadObject(ofClass: String.self) { text, _ in paste(text ?? "") }
        }
    }

    // MARK: - What is going on

    @ViewBuilder private var now: some View {
        if let title = play.item?.title {
            Label(title, systemImage: isLink ? "link" : "film").font(.headline).lineLimit(2)
        }
        switch play.phase {
        case .idle: EmptyView()
        case .getting(let what, let part):
            progress(what, part)
            cancel
        case .ready:
            ready
        case .converting(let part):
            progress("Converting to 1080p. Keep Visor Link open.", part)
            cancel
        case .sending:
            progress("Sending to the TV", nil)
            cancel
        case .waiting(let a):
            status(a.title, a.help, "tv.badge.wifi", .accent)
            cancel
        case .playing(let a):
            status(a.title, isLink ? "This device is not needed while it plays." : "Keep Visor Link open.", "play.tv", .green)
            if play.serving { Button("Show", systemImage: "arrow.up.left.and.arrow.down.right") { play.covering = true } }
            if !play.stopping { Button("Play Again", systemImage: "arrow.clockwise") { play.send(app) } }
            StopOnTV()
            if !play.serving { Button("Clear", systemImage: "xmark") { play.clear() } }
        case .stopped(let head, let help):
            status(head, help, "stop.circle", .secondary)
            if play.item != nil { Button("Play Again", systemImage: "arrow.clockwise") { play.send(app) } }
            Button("Clear", systemImage: "xmark", role: .destructive) { play.clear() }
        case .failed(let head, let help):
            status(head, help, "exclamationmark.triangle", .orange)
            if play.item != nil { Button("Try Again", systemImage: "arrow.clockwise") { play.send(app) } }
            if play.serving { StopOnTV() }
            Button("Clear", systemImage: "xmark", role: .destructive) { play.clear() }
        }
    }

    private var isLink: Bool { if case .link = play.item { true } else { false } }

    @ViewBuilder private var ready: some View {
        if let warning = play.warning {
            Label(warning, systemImage: "exclamationmark.triangle").foregroundStyle(.orange)
        }
        if case .link(let l) = play.item {
            Text(l.url).font(.footnote).foregroundStyle(.secondary).lineLimit(4)
        }
        if app.tv == nil {
            Text("Pair your TV first.")
            Button("Pair", systemImage: "tv") { app.sheet = .pair(nil) }
        } else if play.warning != nil {
            Button("Convert to 1080p First", systemImage: "wand.and.sparkles") { play.convert(app) }
            Button("Play Anyway", systemImage: "play.fill") { play.send(app) }
        } else {
            Button("Play on TV", systemImage: "play.fill") { play.send(app) }
        }
        Button("Cancel", systemImage: "xmark", role: .destructive) { play.clear() }
    }

    private var cancel: some View {
        Button("Cancel", systemImage: "xmark", role: .destructive) { play.cancel() }
    }

    private func progress(_ what: String, _ part: Double?) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            if let part {
                ProgressView(value: min(1, max(0, part))) { Text(what) } currentValueLabel: { Text(part, format: .percent.precision(.fractionLength(0))) }
            } else {
                HStack(spacing: 12) {
                    ProgressView()
                    Text(what)
                }
            }
        }
        .padding(.vertical, 4)
    }

    private func status(_ head: String, _ help: String, _ symbol: String, _ color: Color) -> some View {
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(head).font(.headline)
                if !help.isEmpty { Text(help).font(.footnote).foregroundStyle(.secondary) }
            }
        } icon: {
            Image(systemName: symbol).foregroundStyle(color)
        }
    }
}

/// Stop, and what it is doing.
struct StopOnTV: View {
    @Environment(PlayCenter.self) private var play
    @Environment(AppModel.self) private var app

    var body: some View {
        if play.stopping {
            HStack(spacing: 12) {
                ProgressView()
                Text("Stopping on the TV")
            }
        }
        Button(play.stopping ? "Do Not Wait" : "Stop", systemImage: "stop.fill", role: .destructive) { play.stop(app) }
    }
}

/// The share sheet's Play on TV, and the Shortcut from before it.
struct ShareHelp: View {
    @State private var copied = false

    var body: some View {
        Form {
            Section {
                Label("Tap Share in Safari, YouTube, Photos or Files.", systemImage: "1.circle")
                Label("Pick Play on TV in the row of apps.", systemImage: "2.circle")
            } header: {
                Text("Links and Videos")
            } footer: {
                Text("Not in the row? Swipe it to the end, tap More, then Edit, and add Play on TV. A link goes to the TV right there. A video opens Visor Link, because the TV reads it from this \(UIDevice.current.model).")
            }
            Section {
                DisclosureGroup("With a Shortcut") {
                    Text("1. In Shortcuts, make a new shortcut and name it Play on TV.")
                    Text("2. In its details, turn on Show in Share Sheet and accept URLs and text.")
                    Text("3. Add URL Encode with the Shortcut Input.")
                    Text("4. Add Open URLs with the address below, followed by the encoded text.")
                    LabeledContent {
                        Button(copied ? "Copied" : "Copy", systemImage: copied ? "checkmark" : "doc.on.doc") {
                            UIPasteboard.general.string = "visorlink://play?u="
                            copied = true
                        }
                    } label: {
                        Text(verbatim: "visorlink://play?u=").font(.footnote.monospaced())
                    }
                }
            } footer: {
                Text("For automations of your own. Visor Link asks once before it sends.")
            }
        }
        .navigationTitle("Share from Other Apps")
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.success, trigger: copied)
    }
}
