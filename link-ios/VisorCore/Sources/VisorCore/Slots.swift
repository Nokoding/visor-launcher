import Foundation

/// One place in a pack a file goes: "sound.note", "icon.com.netflix.ninja", "theme". The same rules as Android's PackLimits
/// and docs/packs-protocol.md. Change them together.
public struct Slot: Hashable, Sendable, Identifiable, Comparable {
    public enum Kind: Int, Sendable { case sound, wallpaper, theme, model, icon }

    public let raw: String
    public let kind: Kind
    public var id: String { raw }

    public init?(_ raw: String) {
        guard raw.utf8.count <= 220 else { return nil }
        if raw.hasPrefix("sound."), Self.sounds.contains(String(raw.dropFirst(6))) { kind = .sound }
        else if raw.hasPrefix("icon."), Self.validPackage(String(raw.dropFirst(5))) { kind = .icon }
        else if raw == "theme" { kind = .theme }
        else if raw == "wallpaper.image" { kind = .wallpaper }
        else if raw == "model.dualsense" || raw == "model.xbox" { kind = .model }
        else { return nil }
        self.raw = raw
    }

    static let sounds = ["note", "call", "move", "wheel_tick", "select", "back", "menu_open", "menu_close", "lock_on", "launch", "error", "mode_gamepad",
                         "mode_remote", "toggle", "pack_loaded", "test_complete", "type_tick", "flyout_open", "flyout_close", "listen_start", "listen_stop",
                         "slider_up", "slider_down"]
    public static let allSounds = sounds.compactMap { Slot("sound." + $0) }
    public static let wallpaper = Slot("wallpaper.image")!, theme = Slot("theme")!, dualSense = Slot("model.dualsense")!, xbox = Slot("model.xbox")!

    public static func icon(_ package: String) -> Slot? { Slot("icon." + package) }

    /// An Android package name the way the TV takes it.
    public static func validPackage(_ s: String) -> Bool {
        (1...200).contains(s.utf8.count) && s.isPlain(and: "._") && !s.hasPrefix(".") && !s.contains("..")
    }

    /// Small files first and icons last, so a full TV is found early.
    public static func < (a: Slot, b: Slot) -> Bool { a.kind == b.kind ? a.raw < b.raw : a.kind.rawValue < b.kind.rawValue }

    public var isCall: Bool { raw == "sound.call" }
    public var package: String? { kind == .icon ? String(raw.dropFirst(5)) : nil }

    /// What the TV takes at most, in bytes.
    public var cap: Int {
        switch kind {
        case .sound: isCall ? 2 << 20 : 1 << 20
        case .icon: 512 << 10
        case .theme: 8 << 10
        case .wallpaper: 8 << 20
        case .model: 1536 << 10
        }
    }

    /// The ending the TV takes here ("jpeg" becomes "jpg"), or nil.
    public func ending(_ raw: String) -> String? {
        let e = raw.lowercased() == "jpeg" ? "jpg" : raw.lowercased()
        let fine: [String] = switch kind {
        case .sound: ["wav", "ogg", "mp3", "m4a"]
        case .icon: ["png", "webp"]
        case .theme: ["json"]
        case .wallpaper: ["png", "jpg", "webp"]
        case .model: ["obj"]
        }
        return fine.contains(e) ? e : nil
    }

    public var title: String {
        switch kind {
        case .sound:
            switch raw {
            case "sound.note": "Notification"
            case "sound.call": "Call Ringtone"
            default: raw.dropFirst(6).split(separator: "_").map { $0.prefix(1).uppercased() + $0.dropFirst() }.joined(separator: " ")
            }
        case .icon: TVApp.name(of: package ?? "") ?? package ?? ""
        case .theme: "Theme"
        case .wallpaper: "Wallpaper"
        case .model: raw == "model.xbox" ? "Xbox One" : "DualSense"
        }
    }
}

/// TV apps by name, so nobody has to know a package name. The names are the ones Visor's own code uses.
public enum TVApp {
    public static let known: [(name: String, package: String)] = [
        ("Apple TV", "com.apple.atve.androidtv.appletv"), ("Crunchyroll", "com.crunchyroll.crunchyroid"), ("Disney+", "com.disney.disneyplus"),
        ("Hulu", "com.hulu.livingroomplus"), ("Kodi", "org.xbmc.kodi"), ("Netflix", "com.netflix.ninja"), ("Paramount+", "com.cbs.ott"),
        ("Peacock", "com.peacocktv.peacockandroid"), ("Plex", "com.plexapp.android"), ("Spotify", "com.spotify.tv.android"), ("Stremio", "com.stremio.one"),
        ("Tubi", "com.tubitv"), ("Twitch", "tv.twitch.android.app"), ("VLC", "org.videolan.vlc"), ("YouTube", "com.google.android.youtube.tv"),
    ]
    public static func name(of package: String) -> String? { known.first { $0.package == package }?.name }
}

/// A pack made on this device. The files lie next to its record, already in the form the TV takes.
public struct MyPack: Codable, Equatable, Identifiable, Hashable, Sendable {
    public struct File: Codable, Equatable, Hashable, Sendable {
        public var ending: String, bytes: Int
        /// The name of the file that was picked.
        public var label: String
        public init(ending: String, bytes: Int, label: String) { self.ending = ending; self.bytes = bytes; self.label = String(label.prefix(60)) }
    }

    public let id: String
    public var name: String
    public var favorite = false
    public var files: [String: File] = [:]

    public init(id: String = MyPack.newID(), name: String) { self.id = id; self.name = name }

    public static let mostIcons = 200

    /// 12 random hex characters. The TV keeps the pack under the same id.
    public static func newID() -> String { (0..<6).map { _ in String(Int.random(in: 256...511), radix: 16).suffix(2) }.joined() }

    /// Letters, digits, space, dot, dash and underscore, 1 to 24 of them, starting with a letter or digit.
    public static func validName(_ s: String) -> Bool {
        guard let first = s.utf8.first, first.isLetter || first.isDigit else { return false }
        return s.utf8.count <= 24 && s.isPlain(and: " .-_") && !s.contains("..")
    }

    public var slots: [Slot] { files.keys.compactMap { Slot($0) }.sorted() }
    public var bytes: Int { files.values.reduce(0) { $0 + $1.bytes } }
    public var icons: [Slot] { slots.filter { $0.kind == .icon } }
    public var sounds: Int { slots.count { $0.kind == .sound } }

    /// The same words as for a pack on the TV.
    public var summary: String { Preset(id: id, name: name, bytes: Int64(bytes), favorite: favorite, active: false, slots: Array(files.keys)).summary }
}

/// Does a pack fit on the TV, and what could go when it does not. The same order as Visor's and Android's.
public struct SendPlan: Equatable, Sendable {
    public var short: Int64 = 0
    public var needsPlace = false
    /// Packs that are no favorites and make enough room, in the order they go. Empty when they are not enough.
    public var goes: [Preset] = []
    /// Slots of an older copy on the TV that this one no longer has.
    public var stale: [String] = []

    public var fits: Bool { short <= 0 && !needsPlace }

    public init(_ tv: PackState, _ pack: MyPack) {
        let old = tv.presets.first { $0.id == pack.id }
        short = Int64(pack.bytes) - (old?.bytes ?? 0) - max(0, tv.budget - tv.used)
        needsPlace = old == nil && tv.presets.count >= tv.maxPresets
        stale = (old?.slots ?? []).filter { pack.files[$0] == nil }
        guard !fits else { return }
        let others = tv.presets.filter { $0.id != pack.id && !$0.favorite }
            .sorted { a, b in a.active != b.active ? b.active : (a.used ?? 0, a.id) < (b.used ?? 0, b.id) }
        var freed: Int64 = 0, picks: [Preset] = []
        for p in others {
            picks.append(p)
            freed += p.bytes
            if freed >= short { goes = picks; break }
        }
    }
}
