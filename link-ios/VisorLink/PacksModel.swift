import SwiftUI
import VisorCore

/// A zip in this app's own temporary folder, so it stays readable while it is sent.
struct PickedZip: Identifiable, Sendable {
    let id = UUID()
    let url: URL
    let name: String
    let bytes: Int64
    let look: ZipPeek.Look

    /// Off the main thread: copying and looking inside can take a moment.
    @concurrent
    static func take(_ from: URL) async -> PickedZip? {
        let open = from.startAccessingSecurityScopedResource()
        defer { if open { from.stopAccessingSecurityScopedResource() } }
        let folder = FileManager.default.temporaryDirectory.appending(path: "zips", directoryHint: .isDirectory)
        try? FileManager.default.removeItem(at: folder)
        let to = folder.appending(path: UUID().uuidString + ".zip")
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            try FileManager.default.copyItem(at: from, to: to)
        } catch {
            return nil
        }
        let size = (try? to.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0
        return PickedZip(url: to, name: from.lastPathComponent, bytes: Int64(size), look: ZipPeek.look(at: to))
    }

    func forget() { try? FileManager.default.removeItem(at: url) }
}

@MainActor @Observable
final class PacksModel {
    private(set) var state: PackState?
    var inUse: String? { state?.inUse }
    private(set) var loading = false
    var problem: String?

    func load(_ app: AppModel) async {
        if app.demo { state = .sample; return }
        guard app.tv != nil else { state = nil; return }
        loading = true
        defer { loading = false }
        guard let r = await app.ask("GET", "/packs") else { problem = TVResult.notFound.message; return }
        guard r.status == 200, var new = PackState.read(r.data) else {
            problem = r.status == 200 ? TVResult.badAnswer.message : TVProblem(status: r.status, data: r.data).message
            return
        }
        new.presets.removeAll { !$0.isUsable }
        new.zips?.removeAll { !$0.isUsable }
        state = new
        problem = nil
    }

    func use(_ p: Preset, _ on: Bool, _ app: AppModel) async { await change(app, "POST", on ? "/packs/\(p.id)/activate" : "/packs/deactivate") }

    func favorite(_ p: Preset, _ on: Bool, _ app: AppModel) async {
        await change(app, "POST", "/packs/\(p.id)/favorite", body: Data(#"{"v":1,"favorite":\#(on)}"#.utf8))
    }

    /// The question was asked on screen, so a favorite goes too.
    func delete(_ p: Preset, _ app: AppModel) async { await change(app, "DELETE", "/packs/\(p.id)", headers: ["X-Pack-Force": "1"]) }

    // packs the TV unpacked from zips. The questions are asked on screen, the TV does not ask.
    func use(_ z: ZipPack, _ on: Bool, _ app: AppModel) async { await change(app, "POST", "/packs/zips/\(z.id)/\(on ? "activate" : "deactivate")") }

    func delete(_ z: ZipPack, _ app: AppModel) async { await change(app, "DELETE", "/packs/zips/\(z.id)") }

    private func change(_ app: AppModel, _ method: String, _ path: String, body: Data? = nil, headers: [String: String] = [:]) async {
        if app.demo { return }
        guard let r = await app.ask(method, path, body: body, headers: headers) else { problem = TVResult.notFound.message; return }
        let said = r.status == 200 ? nil : TVProblem(status: r.status, data: r.data).message
        await load(app)
        if let said { problem = said }
    }
}

extension PackState {
    static let sample = PackState(budget: 64 << 20, used: 19 << 20, maxPresets: 8, active: "a1b2c3d4e5f6", presets: [
        Preset(id: "a1b2c3d4e5f6", name: "Night Drive", bytes: 11 << 20, favorite: true, active: true,
               slots: ["sound.note", "sound.select", "sound.back", "icon.com.netflix.ninja", "icon.com.spotify.tv.android", "theme", "wallpaper.image"]),
        Preset(id: "b1b2c3d4e5f6", name: "Quiet", bytes: 2 << 20, favorite: false, active: false, slots: ["sound.note", "sound.move"]),
        Preset(id: "c1b2c3d4e5f6", name: "Summer", bytes: 6 << 20, favorite: false, active: false, slots: ["wallpaper.image", "theme"]),
    ], zip: 1, zips: [ZipPack(id: "s3f9a0c41b7de", name: "Soft Clicks", kind: "sound", bytes: 412_233, author: "Someone", version: "1.2", from: "Soft Clicks")])
}
