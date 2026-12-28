import SwiftUI
import VisorCore

/// Sends a pack made here, file by file, in the order Android does it.
@MainActor @Observable
final class PackSender {
    enum Step: Equatable {
        case ready
        case sending(Double)
        case full(SendPlan)
        case done
        case failed(String)
    }

    private(set) var step = Step.ready
    var busy: Bool { if case .sending = step { true } else { false } }

    func reset() { step = .ready }

    func send(_ p: MyPack, use: Bool, makeRoom: Bool, _ app: AppModel, _ store: PackStore) async {
        step = .sending(0)
        guard let first = await ask(app, "GET", "/packs") else { return }
        guard var tv = PackState.read(first.data) else { return fail(TVResult.badAnswer.message) }
        var plan = SendPlan(tv, p)
        if !plan.fits, makeRoom, !plan.goes.isEmpty {
            for old in plan.goes where old.isUsable { guard await ask(app, "DELETE", "/packs/\(old.id)", missing: true) != nil else { return } }
            guard let again = await ask(app, "GET", "/packs") else { return }
            guard let now = PackState.read(again.data) else { return fail(TVResult.badAnswer.message) }
            tv = now
            plan = SendPlan(tv, p)
        }
        guard plan.fits else { step = .full(plan); return }
        for raw in plan.stale where Slot(raw) != nil { guard await ask(app, "DELETE", "/packs/\(p.id)/\(raw)", missing: true) != nil else { return } }
        guard let body = try? JSONEncoder().encode(Name(name: p.name)), await ask(app, "PUT", "/packs/\(p.id)", body: body) != nil else { return }
        var sent = 0
        for slot in p.slots {
            guard let f = p.files[slot.raw], let url = store.url(p.id, slot) else { return fail("\(slot.title) is missing on this device.") }
            let before = Double(sent), size = Double(f.bytes), all = Double(max(1, p.bytes))
            var r: TVClient.Reply?
            for _ in 0..<3 {
                if Task.isCancelled { return }
                r = await app.send(file: url, "/packs/\(p.id)/\(slot.raw)", headers: ["X-Pack-Ext": f.ending]) { part in
                    Task { @MainActor in if self.busy { self.step = .sending((before + part * size) / all) } }
                }
                if r?.status != 429 { break }
                try? await Task.sleep(for: .seconds(1.1))
            }
            if Task.isCancelled { return }
            guard let r else { return fail(TVResult.notFound.message) }
            guard r.status == 200 else { return fail("\(slot.title): " + TVProblem(status: r.status, data: r.data).message) }
            sent += f.bytes
            await pace()
        }
        guard await ask(app, "POST", "/packs/\(p.id)/favorite", body: Data(#"{"v":1,"favorite":\#(p.favorite)}"#.utf8)) != nil else { return }
        // a pack in use is taken again, so the TV loads the new files
        if use || tv.active == p.id { guard await ask(app, "POST", "/packs/\(p.id)/activate") != nil else { return } }
        step = .done
    }

    private struct Name: Encodable { let v = 1; let name: String }

    /// Nil when it failed, and then the step says why.
    private func ask(_ app: AppModel, _ method: String, _ path: String, body: Data? = nil, missing: Bool = false) async -> TVClient.Reply? {
        for _ in 0..<3 {
            if Task.isCancelled { return nil }
            guard let r = await app.ask(method, path, body: body) else { if !Task.isCancelled { fail(TVResult.notFound.message) }; return nil }
            if r.status == 429 { try? await Task.sleep(for: .seconds(1.1)); continue }
            guard r.status == 200 || missing && r.status == 404 else { fail(TVProblem(status: r.status, data: r.data).message); return nil }
            await pace()
            return r
        }
        fail("The TV is busy. Try again in a moment.")
        return nil
    }

    /// The TV takes at most 10 requests a second.
    private func pace() async { try? await Task.sleep(for: .milliseconds(120)) }
    private func fail(_ why: String) { step = .failed(why) }
}

struct SendPackView: View {
    let id: String
    @Environment(AppModel.self) private var app
    @Environment(PackStore.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var sender = PackSender()
    @State private var use = true
    @State private var job: Task<Void, Never>?

    var body: some View {
        NavigationStack {
            Form {
                if let p = store[id] {
                    Section {
                        LabeledContent("Pack", value: p.name)
                        LabeledContent("Inside", value: p.summary)
                        LabeledContent("Size", value: p.bytes.formatted(.byteCount(style: .memory)))
                        if sender.step != .done { Toggle("Use It Right Away", isOn: $use).disabled(sender.busy) }
                    }
                    state(p)
                }
            }
            .navigationTitle("Send to TV")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if sender.step == .done {
                    ToolbarItem(placement: .confirmationAction) { Button("Done", systemImage: "checkmark") { dismiss() } }
                } else {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark", role: .cancel) { dismiss() } }
                    ToolbarItem(placement: .confirmationAction) { Button("Send") { send(false) }.disabled(sender.busy || store[id] == nil) }
                }
            }
            .interactiveDismissDisabled(sender.busy)
            .sensoryFeedback(.success, trigger: sender.step) { _, now in now == .done }
        }
        .onDisappear { job?.cancel() }
    }

    @ViewBuilder private func state(_ p: MyPack) -> some View {
        switch sender.step {
        case .ready: EmptyView()
        case .sending(let part):
            Section {
                VStack(alignment: .leading, spacing: 8) {
                    ProgressView(value: min(1, part))
                    Text("Sending to the TV").font(.footnote).foregroundStyle(.secondary)
                }
                .padding(.vertical, 4)
            }
        case .full(let plan):
            Section {
                Label(plan.needsPlace ? "The TV has no free place for another pack" : "The TV needs \(plan.short.formatted(.byteCount(style: .memory))) more room", systemImage: "externaldrive.badge.exclamationmark")
                    .foregroundStyle(.orange)
                ForEach(plan.goes) { LabeledContent($0.name, value: $0.bytes.formatted(.byteCount(style: .memory))) }
                if !plan.goes.isEmpty { Button("Delete from TV and Send", role: .destructive) { send(true) } }
            } footer: {
                Text(plan.goes.isEmpty ? "Only favorites are left on the TV. Delete one in Packs, or raise the budget in Visor Setup → System → Packs." : "These go from the TV to make room. Favorites stay.")
            }
        case .done: Section { Label("\(p.name) is on the TV", systemImage: "checkmark.circle.fill").foregroundStyle(.green) }
        case .failed(let why): Section { Label(why, systemImage: "exclamationmark.triangle").foregroundStyle(.orange) }
        }
    }

    private func send(_ makeRoom: Bool) {
        guard let p = store[id] else { return }
        job = Task { await sender.send(p, use: use, makeRoom: makeRoom, app, store) }
    }
}
