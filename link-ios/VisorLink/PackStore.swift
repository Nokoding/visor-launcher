import SwiftUI
import VisorCore

/// The packs made on this device: one folder each, with a record and the files the way the TV takes them.
@MainActor @Observable
final class PackStore {
    private(set) var packs: [MyPack] = []
    private let root: URL

    init(demo: Bool = false) {
        root = (demo ? URL.temporaryDirectory : .applicationSupportDirectory).appending(path: "packs", directoryHint: .isDirectory)
        if demo {
            packs = [.sample]
            return
        }
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        let folders = (try? FileManager.default.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? []
        packs = folders.compactMap { f in
            guard let d = try? Data(contentsOf: f.appending(path: "pack.json")), var p = try? JSONDecoder().decode(MyPack.self, from: d), p.id == f.lastPathComponent else { return nil }
            p.files = p.files.filter { raw, file in Slot(raw)?.ending(file.ending) != nil && FileManager.default.fileExists(atPath: f.appending(path: "\(raw).\(file.ending)").path(percentEncoded: false)) }
            return p
        }
        sort()
    }

    subscript(id: String) -> MyPack? { packs.first { $0.id == id } }

    func make(_ name: String) -> MyPack? {
        let p = MyPack(name: name)
        guard MyPack.validName(name), save(p) else { return nil }
        packs.append(p)
        sort()
        return p
    }

    func rename(_ id: String, _ name: String) { if MyPack.validName(name) { change(id) { $0.name = name } } }
    func favorite(_ id: String, _ on: Bool) { change(id) { $0.favorite = on } }

    func delete(_ id: String) {
        guard let p = self[id] else { return }
        try? FileManager.default.removeItem(at: folder(p.id))
        packs.removeAll { $0.id == id }
    }

    func url(_ id: String, _ slot: Slot) -> URL? { self[id]?.files[slot.raw].map { folder(id).appending(path: "\(slot.raw).\($0.ending)") } }

    /// Nil when it worked, else what went wrong.
    func put(_ d: Prepare.Done, _ slot: Slot, _ id: String, label: String) -> String? {
        defer { try? FileManager.default.removeItem(at: d.url) }
        guard let p = self[id] else { return "This pack is gone." }
        guard slot.ending(d.ending) != nil, d.bytes <= slot.cap else { return "The TV does not take this file here." }
        if slot.kind == .icon, p.files[slot.raw] == nil, p.icons.count >= MyPack.mostIcons { return "A pack holds at most \(MyPack.mostIcons) icons." }
        let to = folder(id).appending(path: "\(slot.raw).\(d.ending)")
        if let old = url(id, slot) { try? FileManager.default.removeItem(at: old) }
        do { try FileManager.default.moveItem(at: d.url, to: to) } catch {
            change(id) { $0.files[slot.raw] = nil }
            return "The file could not be saved."
        }
        change(id) { $0.files[slot.raw] = .init(ending: d.ending, bytes: d.bytes, label: label) }
        return nil
    }

    func clear(_ slot: Slot, _ id: String) {
        if let u = url(id, slot) { try? FileManager.default.removeItem(at: u) }
        change(id) { $0.files[slot.raw] = nil }
    }

    private func folder(_ id: String) -> URL { root.appending(path: id, directoryHint: .isDirectory) }

    private func change(_ id: String, _ how: (inout MyPack) -> Void) {
        guard let i = packs.firstIndex(where: { $0.id == id }) else { return }
        how(&packs[i])
        _ = save(packs[i])
        sort()
    }

    private func save(_ p: MyPack) -> Bool {
        do {
            try FileManager.default.createDirectory(at: folder(p.id), withIntermediateDirectories: true)
            try JSONEncoder().encode(p).write(to: folder(p.id).appending(path: "pack.json"), options: .atomic)
            return true
        } catch { return false }
    }

    private func sort() { packs.sort { $0.favorite != $1.favorite ? $0.favorite : $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending } }
}

extension MyPack {
    static var sample: MyPack {
        var p = MyPack(id: "a1b2c3d4e5f6", name: "Night Drive")
        p.favorite = true
        p.files = ["sound.note": .init(ending: "m4a", bytes: 48_000, label: "ding.wav"), "sound.select": .init(ending: "wav", bytes: 21_000, label: "tick.wav"),
                   "sound.back": .init(ending: "wav", bytes: 19_000, label: "back.wav"), "icon.com.netflix.ninja": .init(ending: "png", bytes: 61_000, label: "netflix.png"),
                   "icon.com.spotify.tv.android": .init(ending: "png", bytes: 58_000, label: "spotify.png"), "theme": .init(ending: "json", bytes: 400, label: "night.json"),
                   "wallpaper.image": .init(ending: "jpg", bytes: 1_400_000, label: "city.heic")]
        return p
    }
}
