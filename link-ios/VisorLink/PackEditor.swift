import AVFAudio
import PhotosUI
import SwiftUI
import UniformTypeIdentifiers
import VisorCore

/// Picks a file for a slot, gets it ready and puts it into the pack. One per screen.
@MainActor @Observable
final class SlotFiller {
    var slot: Slot?
    var files = false
    var photos = false
    var photo: PhotosPickerItem?
    private(set) var busy: Slot?
    var problem: String?
    private(set) var note: (slot: Slot, text: String)?

    func pick(_ s: Slot, photos fromPhotos: Bool = false) {
        slot = s
        problem = nil
        if fromPhotos { photos = true } else { files = true }
    }

    var types: [UTType] {
        switch slot?.kind {
        case .sound: [.audio]
        case .icon, .wallpaper: [.image]
        case .theme: [.json]
        // iOS does not know .obj everywhere, and the file is checked anyway
        default: [UTType(filenameExtension: "obj") ?? .data, .data]
        }
    }

    func take(_ from: URL, label: String? = nil, _ pack: String, _ store: PackStore) async {
        guard let slot, busy == nil else { return }
        busy = slot
        defer { busy = nil }
        switch await Self.prepare(from, slot) {
        case .success(let d):
            problem = store.put(d, slot, pack, label: label ?? from.lastPathComponent)
            if problem == nil { note = (slot, d.how) }
        case .failure(let p): problem = p.message
        }
    }

    func take(photo item: PhotosPickerItem, _ pack: String, _ store: PackStore) async {
        let u = URL.temporaryDirectory.appending(path: UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: u) }
        guard let d = try? await item.loadTransferable(type: Data.self), (try? d.write(to: u)) != nil else { problem = "This photo cannot be read."; return }
        await take(u, label: "From Photos", pack, store)
    }

    /// Off the main thread, a long sound takes a moment.
    @concurrent private static func prepare(_ from: URL, _ slot: Slot) async -> Result<Prepare.Done, Prepare.Problem> {
        let open = from.startAccessingSecurityScopedResource()
        defer { if open { from.stopAccessingSecurityScopedResource() } }
        do { return .success(try Prepare.file(from, for: slot, in: .temporaryDirectory)) } catch let p as Prepare.Problem { return .failure(p) } catch { return .failure(.unknown) }
    }
}

private extension Prepare.Problem {
    nonisolated static var unknown: Self { Prepare.Problem("This file did not work.") }
}

private struct Fills: ViewModifier {
    @Bindable var filler: SlotFiller
    let pack: String
    @Environment(PackStore.self) private var store

    func body(content: Content) -> some View {
        content
            .fileImporter(isPresented: $filler.files, allowedContentTypes: filler.types) { r in
                if case .success(let u) = r { Task { await filler.take(u, pack, store) } }
            }
            .photosPicker(isPresented: $filler.photos, selection: $filler.photo, matching: .images)
            .onChange(of: filler.photo) { _, item in
                guard let item else { return }
                filler.photo = nil
                Task { await filler.take(photo: item, pack, store) }
            }
            .alert("That Did Not Work", isPresented: Binding(get: { filler.problem != nil }, set: { if !$0 { filler.problem = nil } })) {
            } message: {
                Text(filler.problem ?? "")
            }
    }
}

/// Plays a sound of the pack, one at a time.
@MainActor @Observable
final class SlotPlayer {
    private(set) var playing: Slot?
    private var player: AVAudioPlayer?
    private var ends: Task<Void, Never>?

    func toggle(_ slot: Slot, _ url: URL?) {
        let was = playing
        stop()
        guard was != slot, let url, let p = try? AVAudioPlayer(contentsOf: url) else { return }
        try? AVAudioSession.sharedInstance().setCategory(.playback)
        player = p
        playing = slot
        p.play()
        ends = Task {
            try? await Task.sleep(for: .seconds(p.duration + 0.1))
            if !Task.isCancelled { stop() }
        }
    }

    func stop() {
        ends?.cancel()
        player?.stop()
        player = nil
        playing = nil
    }
}

private struct SlotRow: View {
    let slot: Slot
    let pack: MyPack
    let filler: SlotFiller
    var player: SlotPlayer?
    @Environment(PackStore.self) private var store

    private var file: MyPack.File? { pack.files[slot.raw] }
    private var picture: Bool { slot.kind == .icon || slot.kind == .wallpaper }

    var body: some View {
        HStack(spacing: 14) {
            if slot.kind == .icon, let u = store.url(pack.id, slot), let i = UIImage(contentsOfFile: u.path(percentEncoded: false)) {
                Image(uiImage: i).resizable().scaledToFit().frame(width: 40, height: 40).clipShape(.rect(cornerRadius: 9)).accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text(slot.title)
                if let file { Text("\(file.label), \(file.bytes.formatted(.byteCount(style: .memory)))").font(.subheadline).foregroundStyle(.secondary).lineLimit(1) }
            }
            Spacer()
            if filler.busy == slot { ProgressView() } else if file == nil {
                if picture { Menu("Add") { sources }.buttonStyle(.borderless) } else { Button("Add") { filler.pick(slot) }.buttonStyle(.borderless) }
            } else {
                if let player {
                    Button(player.playing == slot ? "Stop" : "Play", systemImage: player.playing == slot ? "stop.fill" : "play.fill") { player.toggle(slot, store.url(pack.id, slot)) }
                        .labelStyle(.iconOnly).buttonStyle(.borderless)
                }
                Menu("More", systemImage: "ellipsis") {
                    if picture { sources } else { Button("Replace", systemImage: "arrow.triangle.2.circlepath") { filler.pick(slot) } }
                    Button("Remove", systemImage: "trash", role: .destructive) { store.clear(slot, pack.id) }
                }
                .labelStyle(.iconOnly).buttonStyle(.borderless)
            }
        }
        .swipeActions { if file != nil { Button("Remove", systemImage: "trash", role: .destructive) { store.clear(slot, pack.id) } } }
        .disabled(filler.busy != nil)
    }

    @ViewBuilder private var sources: some View {
        Button("Photos", systemImage: "photo") { filler.pick(slot, photos: true) }
        Button("Files", systemImage: "folder") { filler.pick(slot) }
    }
}

/// A pack made on this device.
struct MyPackView: View {
    let id: String
    @Environment(AppModel.self) private var app
    @Environment(PackStore.self) private var store
    @Environment(PacksModel.self) private var packs
    @Environment(\.dismiss) private var dismiss
    @State private var filler = SlotFiller()
    @State private var name = ""
    @State private var asks = false

    var body: some View {
        Group {
            if let p = store[id] { form(p) } else { ContentUnavailableView("This Pack Is Gone", systemImage: "shippingbox") }
        }
        .navigationBarTitleDisplayMode(.inline)
        .modifier(Fills(filler: filler, pack: id))
        .onAppear { name = store[id]?.name ?? "" }
        .onDisappear { store.rename(id, name) }
    }

    private func form(_ p: MyPack) -> some View {
        Form {
            Section {
                TextField("Name", text: $name).onSubmit { store.rename(id, name) }.submitLabel(.done)
                Toggle("Favorite", isOn: Binding(get: { p.favorite }, set: { store.favorite(id, $0) }))
            } footer: {
                if !MyPack.validName(name) { Text("A name has 1 to 24 letters, digits, spaces, dots, dashes or underscores.").foregroundStyle(.orange) }
            }
            Section("Sounds and Icons") {
                NavigationLink(value: PackRoute.sounds(id)) { LabeledContent { Text("\(p.sounds) of \(Slot.allSounds.count)") } label: { Label("Sounds", systemImage: "speaker.wave.2") } }
                NavigationLink(value: PackRoute.icons(id)) { LabeledContent { Text(p.icons.count, format: .number) } label: { Label("Icons", systemImage: "app.gift") } }
            }
            Section {
                if let u = store.url(id, .wallpaper), let i = UIImage(contentsOfFile: u.path(percentEncoded: false)) {
                    Image(uiImage: i).resizable().scaledToFill().frame(maxWidth: .infinity).frame(height: 180).clipped()
                        .listRowInsets(EdgeInsets()).accessibilityLabel("Wallpaper")
                }
                SlotRow(slot: .wallpaper, pack: p, filler: filler)
                SlotRow(slot: .theme, pack: p, filler: filler)
            } header: { Text("Look") } footer: { Text("A theme is a Visor theme file (.json).") }
            Section {
                SlotRow(slot: .dualSense, pack: p, filler: filler)
                SlotRow(slot: .xbox, pack: p, filler: filler)
            } header: { Text("3D Controllers") } footer: { Text("OBJ files up to 1.5 MB, for the gyro test.") }
            Section { Button("Delete Pack", role: .destructive) { asks = true } }
                .confirmationDialog("Delete \(p.name)?", isPresented: $asks, titleVisibility: .visible) {
                    Button("Delete Pack", role: .destructive) { store.delete(id); dismiss() }
                } message: {
                    Text("A copy on the TV stays until you delete it there.")
                }
        }
        .navigationTitle(p.name)
        .toolbar {
            ToolbarItem(placement: .confirmationAction) {
                Button("Send to TV", systemImage: "tv.badge.wifi") {
                    store.rename(id, name)
                    app.sheet = .send(id)
                }
                .labelStyle(.titleOnly)
                .disabled(p.files.isEmpty || app.tv == nil)
            }
        }
    }
}

struct SoundsView: View {
    let id: String
    @Environment(PackStore.self) private var store
    @State private var filler = SlotFiller()
    @State private var player = SlotPlayer()

    var body: some View {
        List {
            if let p = store[id] {
                Section("Alerts") { ForEach(Slot.allSounds.prefix(2)) { SlotRow(slot: $0, pack: p, filler: filler, player: player) } }
                Section {
                    ForEach(Slot.allSounds.dropFirst(2)) { SlotRow(slot: $0, pack: p, filler: filler, player: player) }
                } header: { Text("Menus") } footer: { Text("Anything longer than 10 seconds is cut, a ringtone after 30. Empty ones keep the sound the TV has.") }
            }
        }
        .navigationTitle("Sounds")
        .navigationBarTitleDisplayMode(.inline)
        .modifier(Fills(filler: filler, pack: id))
        .onDisappear { player.stop() }
    }
}

struct IconsView: View {
    let id: String
    @Environment(PackStore.self) private var store
    @State private var filler = SlotFiller()
    @State private var typing = false
    @State private var package = ""

    var body: some View {
        List {
            if let p = store[id] {
                if !p.icons.isEmpty { Section { ForEach(p.icons) { SlotRow(slot: $0, pack: p, filler: filler) } } }
                Section {
                    ForEach(TVApp.known.filter { p.files["icon." + $0.package] == nil }, id: \.package) { a in
                        if let s = Slot.icon(a.package) { SlotRow(slot: s, pack: p, filler: filler) }
                    }
                    Button("Another App") { typing = true }
                } header: { Text("Add an Icon") } footer: { Text("For another app you need its package name, like com.netflix.ninja. On the TV, hold OK on the app and choose Change Icon to see it.") }
            }
        }
        .navigationTitle("Icons")
        .navigationBarTitleDisplayMode(.inline)
        .modifier(Fills(filler: filler, pack: id))
        .alert("Package Name", isPresented: $typing) {
            TextField("com.example.app", text: $package).textInputAutocapitalization(.never).autocorrectionDisabled()
            Button("Choose Picture") {
                if let s = Slot.icon(package.trimmingCharacters(in: .whitespaces)) { filler.pick(s); package = "" }
                else { filler.problem = "That is not a package name. It has letters, digits, dots and underscores." }
            }
            Button("Cancel", role: .cancel) {}
        }
    }
}
