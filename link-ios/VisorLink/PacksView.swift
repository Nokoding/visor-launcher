import SwiftUI
import UniformTypeIdentifiers
import VisorCore

enum PackRoute: Hashable {
    case tv(String), zip(String), mine(String), sounds(String), icons(String)
}

struct PacksView: View {
    @Environment(AppModel.self) private var app
    @Environment(PacksModel.self) private var packs
    @Environment(PackStore.self) private var store
    @State private var path: [PackRoute] = []
    @State private var picks = false
    @State private var naming = false
    @State private var name = ""
    @State private var badName = false
    @State private var goes: Preset?
    @State private var goesZip: ZipPack?

    var body: some View {
        @Bindable var app = app
        NavigationStack(path: $path) {
            list
                .navigationTitle("Packs")
                .navigationDestination(for: PackRoute.self) { r in
                    switch r {
                    case .tv(let id): PackView(id: id, packs: packs)
                    case .zip(let id): ZipPackView(id: id, packs: packs)
                    case .mine(let id): MyPackView(id: id)
                    case .sounds(let id): SoundsView(id: id)
                    case .icons(let id): IconsView(id: id)
                    }
                }
                .toolbar {
                    ToolbarItem(placement: .primaryAction) {
                        Menu("Add", systemImage: "plus") {
                            Button("New Pack", systemImage: "shippingbox") { naming = true }
                            Button("Send a Zip", systemImage: "doc.zipper") { picks = true }.disabled(app.tv == nil)
                        }
                    }
                }
        }
        .alert("New Pack", isPresented: $naming) {
            TextField("Night Drive", text: $name)
            Button("Create", action: make)
            Button("Cancel", role: .cancel) { name = "" }
        } message: {
            Text("Then pick its sounds, icons, wallpaper and theme.")
        }
        .alert("That Name Does Not Work", isPresented: $badName) {
        } message: {
            Text("A name has 1 to 24 letters, digits, spaces, dots, dashes or underscores.")
        }
        .onAppear {
            guard app.demo, path.isEmpty, let p = store.packs.first else { return }
            if app.demoOpen == "pack" { path = [.mine(p.id)] }
            if app.demoOpen == "sounds" { path = [.mine(p.id), .sounds(p.id)] }
        }
        .fileImporter(isPresented: $picks, allowedContentTypes: [.zip]) { r in
            if case .success(let url) = r { Task { await app.offer(zip: url) } }
        }
        .alert("Cannot Open the File", isPresented: Binding(get: { app.openProblem != nil }, set: { if !$0 { app.openProblem = nil } })) {
        } message: {
            Text(app.openProblem ?? "")
        }
        .task(id: app.tv) { await packs.load(app) }
        .onChange(of: app.sheet?.id) { _, now in if now == nil { Task { await packs.load(app) } } }
    }

    private var goesAsked: Binding<Bool> { Binding(get: { goes != nil }, set: { if !$0 { goes = nil } }) }
    private var goesZipAsked: Binding<Bool> { Binding(get: { goesZip != nil }, set: { if !$0 { goesZip = nil } }) }

    private func make() {
        let n = name.trimmingCharacters(in: .whitespaces)
        name = ""
        if let p = store.make(n) { path = [.mine(p.id)] } else { badName = true }
    }

    private var list: some View {
        List {
            Section {
                ForEach(store.packs) { p in
                    NavigationLink(value: PackRoute.mine(p.id)) {
                        PackRow(name: p.name, detail: detail(p), favorite: p.favorite, active: packs.state?.active == p.id)
                    }
                    .swipeActions(edge: .leading) {
                        Button("Send", systemImage: "paperplane") { app.sheet = .send(p.id) }.tint(.accent).disabled(app.tv == nil || p.files.isEmpty)
                    }
                }
                Button("New Pack", systemImage: "plus") { naming = true }
            } header: {
                Text("On This Device")
            } footer: {
                if store.packs.isEmpty { Text("Make a pack from your own sounds, icons, wallpaper and theme, and send it to the TV.") }
            }
            if app.tv == nil {
                Section("On the TV") { Button("Pair a TV", systemImage: "tv") { app.sheet = .pair(nil) } }
            } else if let state = packs.state {
                onTV(state)
            } else {
                Section("On the TV") {
                    if let problem = packs.problem {
                        Text(problem).foregroundStyle(.secondary)
                        Button("Try Again") { Task { await packs.load(app) } }
                    } else { ProgressView() }
                }
            }
        }
        .refreshable { await packs.load(app) }
        .confirmationDialog("Delete \(goes?.name ?? "")?", isPresented: goesAsked, titleVisibility: .visible, presenting: goes) { p in
            Button("Delete from TV", role: .destructive) { Task { await packs.delete(p, app) } }
        } message: { _ in
            Text("The device that made it keeps its copy.")
        }
        .confirmationDialog("Delete \(goesZip?.name ?? "")?", isPresented: goesZipAsked, titleVisibility: .visible, presenting: goesZip) { z in
            Button("Delete from TV", role: .destructive) { Task { await packs.delete(z, app) } }
        } message: { _ in
            Text("To get it back, send the zip again.")
        }
        .animation(.smooth, value: packs.state)
        .animation(.smooth, value: store.packs)
    }

    private func detail(_ p: MyPack) -> String {
        guard let state = packs.state else { return p.summary }
        return p.summary + (state.presets.contains { $0.id == p.id } ? "" : ", not on the TV")
    }

    @ViewBuilder private func onTV(_ state: PackState) -> some View {
        if let problem = packs.problem { Section { Label(problem, systemImage: "exclamationmark.triangle").foregroundStyle(.orange) } }
        Section {
            ForEach(state.presets) { p in
                NavigationLink(value: PackRoute.tv(p.id)) { PackRow(name: p.name, detail: p.summary, favorite: p.favorite, active: p.active) }
                    .swipeActions(edge: .leading) {
                        Button(p.favorite ? "Unfavorite" : "Favorite", systemImage: p.favorite ? "star.slash" : "star") { Task { await packs.favorite(p, !p.favorite, app) } }
                            .tint(.yellow)
                    }
                    .swipeActions { Button("Delete", systemImage: "trash", role: .destructive) { goes = p } }
            }
            ForEach(state.zips ?? []) { z in
                NavigationLink(value: PackRoute.zip(z.id)) {
                    PackRow(name: z.name, detail: z.active ? "\(z.kindWord), In Use" : z.kindWord, favorite: false, active: z.active)
                }
                .swipeActions { Button("Delete", systemImage: "trash", role: .destructive) { goesZip = z } }
            }
            if state.presets.isEmpty && (state.zips ?? []).isEmpty { Text("Nothing here yet").foregroundStyle(.secondary) }
        } header: {
            Text("On the TV")
        } footer: {
            if state.zips == nil { Text("Packs you sent as a zip show here with Visor 2.67 or newer on the TV.") }
        }
        Section("Space on the TV") {
            VStack(alignment: .leading, spacing: 8) {
                ProgressView(value: min(1, Double(state.used) / Double(max(1, state.budget))))
                Text("\(state.used.formatted(.byteCount(style: .memory))) of \(state.budget.formatted(.byteCount(style: .memory))) used, \(state.presets.count) of \(state.maxPresets) places")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            .padding(.vertical, 4)
            .accessibilityElement(children: .combine)
        }
    }
}

private struct PackRow: View {
    let name: String, detail: String, favorite: Bool, active: Bool

    var body: some View {
        HStack {
            VStack(alignment: .leading, spacing: 2) {
                HStack(spacing: 6) {
                    Text(name)
                    if favorite { Image(systemName: "star.fill").font(.caption).foregroundStyle(.yellow).accessibilityLabel("Favorite") }
                }
                Text(detail).font(.subheadline).foregroundStyle(.secondary)
            }
            Spacer()
            if active { Image(systemName: "checkmark").foregroundStyle(.tint).accessibilityLabel("In use") }
        }
    }
}

/// A pack the TV unpacked from a zip.
private struct ZipPackView: View {
    let id: String
    let packs: PacksModel
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var asks = false
    @State private var busy = false

    private var pack: ZipPack? { packs.state?.zips?.first { $0.id == id } }

    var body: some View {
        Group {
            if let pack { form(pack) } else { ContentUnavailableView("This Pack Is Gone", systemImage: "shippingbox") }
        }
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.success, trigger: pack?.active)
    }

    private func form(_ z: ZipPack) -> some View {
        Form {
            Section {
                Toggle("Use on TV", isOn: Binding(get: { z.active }, set: { on in run { await packs.use(z, on, app) } }))
            } footer: {
                if let problem = packs.problem { Text(problem).foregroundStyle(.orange) }
                else { Text("Turn it off and the TV goes back to what is built in.") }
            }
            .disabled(busy)
            Section("Inside") {
                LabeledContent("Kind", value: z.kindWord)
                LabeledContent("Size", value: z.bytes.formatted(.byteCount(style: .memory)))
                if !z.author.isEmpty { LabeledContent("Author", value: z.author) }
                if !z.version.isEmpty { LabeledContent("Version", value: z.version) }
                if !z.from.isEmpty { LabeledContent("Zip", value: z.from) }
            }
            Section {
                Button("Delete from TV", role: .destructive) { asks = true }
                    .confirmationDialog("Delete \(z.name)?", isPresented: $asks, titleVisibility: .visible) {
                        Button("Delete from TV", role: .destructive) {
                            run {
                                await packs.delete(z, app)
                                if pack == nil { dismiss() }
                            }
                        }
                    } message: {
                        Text("To get it back, send the zip again.")
                    }
            }
        }
        .navigationTitle(z.name)
    }

    private func run(_ work: @escaping () async -> Void) {
        busy = true
        Task {
            await work()
            busy = false
        }
    }
}

/// One pack. It reads the list each time, so it always shows what the TV said last.
private struct PackView: View {
    let id: String
    let packs: PacksModel
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var asks = false
    @State private var busy = false

    private var pack: Preset? { packs.state?.presets.first { $0.id == id } }

    var body: some View {
        Group {
            if let pack { form(pack) } else { ContentUnavailableView("This Pack Is Gone", systemImage: "shippingbox") }
        }
        .navigationBarTitleDisplayMode(.inline)
        .sensoryFeedback(.success, trigger: pack?.active)
    }

    private func form(_ p: Preset) -> some View {
        Form {
            Section {
                Toggle("Use on TV", isOn: Binding(get: { p.active }, set: { on in run { await packs.use(p, on, app) } }))
                Toggle("Favorite", isOn: Binding(get: { p.favorite }, set: { on in run { await packs.favorite(p, on, app) } }))
            } footer: {
                if let problem = packs.problem { Text(problem).foregroundStyle(.orange) }
                else { Text("Turn it off and the TV goes back to what it had before. Favorites are the last to go when the TV is full.") }
            }
            .disabled(busy)
            Section("Inside") {
                ForEach(p.contents, id: \.kind) { LabeledContent(LocalizedStringKey($0.kind.word.capitalized), value: $0.count, format: .number) }
                LabeledContent("Size", value: p.bytes.formatted(.byteCount(style: .memory)))
            }
            Section {
                Button("Delete from TV", role: .destructive) { asks = true }
                    .confirmationDialog("Delete \(p.name)?", isPresented: $asks, titleVisibility: .visible) {
                        Button("Delete from TV", role: .destructive) {
                            run {
                                await packs.delete(p, app)
                                if pack == nil { dismiss() }
                            }
                        }
                    } message: {
                        Text("The device that made it keeps its copy.")
                    }
            }
        }
        .navigationTitle(p.name)
    }

    private func run(_ work: @escaping () async -> Void) {
        busy = true
        Task {
            await work()
            busy = false
        }
    }
}
