import Foundation

/// What the TV says about its packs (GET /packs).
public struct PackState: Decodable, Equatable, Sendable {
    public let budget: Int64
    public let used: Int64
    public let maxPresets: Int
    public let active: String
    public var presets: [Preset]
    /// 1 when the TV takes whole zips.
    public let zip: Int?
    /// The packs the TV unpacked from zips (GET /packs, `zips`). Nil when the TV does not list them.
    public var zips: [ZipPack]?

    public var takesZips: Bool { (zip ?? 0) > 0 }

    public init(budget: Int64, used: Int64, maxPresets: Int, active: String, presets: [Preset], zip: Int?, zips: [ZipPack]? = nil) {
        self.budget = budget
        self.used = used
        self.maxPresets = maxPresets
        self.active = active
        self.presets = presets
        self.zip = zip
        self.zips = zips
    }

    /// The name of a pack that is on now.
    public var inUse: String? { presets.first { $0.active }?.name ?? zips?.first { $0.active }?.name }

    public static func read(_ data: Data) -> PackState? { try? JSONDecoder().decode(PackState.self, from: data) }
}

public struct Preset: Decodable, Equatable, Identifiable, Hashable, Sendable {
    public let id: String
    public let name: String
    public let bytes: Int64
    public let favorite: Bool
    public let active: Bool
    public let slots: [String]
    /// When it was last put to use, in milliseconds.
    public let used: Int64?

    public init(id: String, name: String, bytes: Int64, favorite: Bool, active: Bool, slots: [String], used: Int64? = nil) {
        self.id = id
        self.name = name
        self.bytes = bytes
        self.favorite = favorite
        self.active = active
        self.slots = slots
        self.used = used
    }

    /// The id goes into a web address, so only the shape the TV uses is taken.
    public var isUsable: Bool { (8...16).contains(id.utf8.count) && id.isLowerHex }

    /// What is inside, one line per kind: "12 sounds", "Theme".
    public var contents: [(kind: PackPart, count: Int)] {
        PackPart.allCases.compactMap { part in
            let n = slots.count { part.holds($0) }
            return n > 0 ? (part, n) : nil
        }
    }

    /// "Sounds, icons and theme"
    public var summary: String {
        let words = contents.map(\.kind.word)
        guard let last = words.last else { return "Empty" }
        let line = words.count == 1 ? last : words.dropLast().joined(separator: ", ") + " and " + last
        return line.prefix(1).uppercased() + line.dropFirst()
    }
}

/// A sound, icon or wallpaper pack the TV unpacked into its own folder. It is not a preset.
public struct ZipPack: Decodable, Equatable, Identifiable, Sendable {
    public let id, name, kind: String
    public let bytes: Int64
    public var active: Bool
    public let author, version, from: String

    public init(id: String, name: String, kind: String, bytes: Int64 = 0, active: Bool = false, author: String = "", version: String = "", from: String = "") {
        self.id = id
        self.name = name
        self.kind = kind
        self.bytes = bytes
        self.active = active
        self.author = author
        self.version = version
        self.from = from
    }

    private enum Key: String, CodingKey { case id, name, kind, bytes, active, author, version, from }

    /// A missing or odd field must not lose the whole list.
    public init(from decoder: any Decoder) throws {
        let c = try decoder.container(keyedBy: Key.self)
        func text(_ k: Key) -> String { TVName.line((try? c.decode(String.self, forKey: k)) ?? "", most: 80) }
        id = text(.id)
        let n = text(.name)
        name = n.isEmpty ? "Pack" : n
        kind = text(.kind)
        bytes = max(0, (try? c.decode(Int64.self, forKey: .bytes)) ?? 0)
        active = (try? c.decode(Bool.self, forKey: .active)) ?? false
        author = text(.author)
        version = text(.version)
        from = text(.from)
    }

    /// The id goes into a web address: s, i or w and 12 hex digits.
    public var isUsable: Bool { id.utf8.count == 13 && "siw".contains(id.prefix(1)) && String(id.dropFirst()).isLowerHex }

    /// A kind this app does not know is shown as the TV wrote it.
    public var kindWord: String {
        switch kind {
        case "sound": "Sound pack"
        case "icon": "Icon pack"
        case "wallpaper": "Wallpaper"
        default: kind.isEmpty ? "Pack" : kind
        }
    }
}

public enum PackPart: CaseIterable, Sendable {
    case sounds, icons, wallpaper, theme, models

    func holds(_ slot: String) -> Bool {
        switch self {
        case .sounds: slot.hasPrefix("sound.")
        case .icons: slot.hasPrefix("icon.")
        case .wallpaper: slot == "wallpaper.image"
        case .theme: slot == "theme"
        case .models: slot.hasPrefix("model.")
        }
    }

    public var word: String {
        switch self {
        case .sounds: "sounds"
        case .icons: "icons"
        case .wallpaper: "wallpaper"
        case .theme: "theme"
        case .models: "controller models"
        }
    }
}

/// An answer of the packs and zip requests that is not a success.
public struct TVProblem: Equatable, Sendable {
    public let code: String
    public let message: String

    public init(status: Int, data: Data) {
        struct Body: Decodable { let error: String?; let code: String? }
        let body = data.count <= 8192 ? try? JSONDecoder().decode(Body.self, from: data) : nil
        code = body?.code ?? ""
        switch (status, code) {
        case (401, _): message = TVResult.removed.message
        case (_, "busy"): message = "The TV is still taking another zip. Try again in a moment."
        case (_, "kind"): message = "The TV cannot tell what is in this zip. Choose it below and send again."
        case (_, "space"), (_, "budget"): message = "The TV has no room for this. Delete a pack first."
        default:
            // the TV writes this for people, sometimes in capitals
            let said = TVName.line(body?.error ?? "", most: 160)
            let plain = said == said.uppercased() ? said.lowercased() : said
            if plain.isEmpty { message = TVResult.error(status).message } else {
                message = plain.prefix(1).uppercased() + plain.dropFirst() + (plain.hasSuffix(".") ? "" : ".")
            }
        }
    }
}

public enum ZipKind: String, CaseIterable, Identifiable, Sendable {
    case sound, icon, wallpaper
    public var id: String { rawValue }

    public var title: String {
        switch self {
        case .sound: "Sounds"
        case .icon: "Icons"
        case .wallpaper: "Wallpaper"
        }
    }

    /// The most the TV takes.
    public var most: Int {
        switch self {
        case .sound: 32 << 20
        case .icon: 64 << 20
        case .wallpaper: 49 << 20
        }
    }
}

public struct ZipTaken: Decodable, Equatable, Sendable {
    public let name: String
    public let used: Bool
    public let review: Int

    public static func read(_ data: Data) -> ZipTaken? { try? JSONDecoder().decode(ZipTaken.self, from: data) }
}

/// Looks at the list of names in a zip. Nothing is unpacked, and the TV checks everything again.
public enum ZipPeek {
    public enum Look: Equatable, Sendable {
        case problem(String)
        /// Nil when the names do not say.
        case fine(ZipKind?)
    }

    static let mostEntries = 4000

    public static func look(at url: URL) -> Look {
        guard let f = try? FileHandle(forReadingFrom: url) else { return .problem("This file cannot be read.") }
        defer { try? f.close() }
        guard let size = try? f.seekToEnd(), size > 0 else { return .problem("The file is empty.") }
        guard size <= UInt64(ZipKind.icon.most) else { return .problem(tooBig(ZipKind.icon.most)) }
        try? f.seek(toOffset: 0)
        guard let head = try? f.read(upToCount: 2), [UInt8](head) == [0x50, 0x4B] else { return .problem("This is not a zip file.") }
        let tailSize = min(size, 22 + 65535)
        guard (try? f.seek(toOffset: size - tailSize)) != nil, let tail = try? f.readToEnd().map({ [UInt8]($0) }) else { return .problem("This zip cannot be read.") }
        guard let end = tail.count >= 22 ? stride(from: tail.count - 22, through: 0, by: -1).first(where: { u32(tail, $0) == 0x0605_4b50 }) : nil else {
            return .problem("This zip cannot be read.")
        }
        let listSize = UInt64(u32(tail, end + 12)), endAt = size - tailSize + UInt64(end)
        guard listSize <= 4 << 20, listSize <= endAt, (try? f.seek(toOffset: endAt - listSize)) != nil,
              let list = try? f.read(upToCount: Int(listSize)).map({ [UInt8]($0) }) else {
            return listSize == 0 ? .problem("The zip is empty.") : .problem("This zip cannot be read.")
        }
        var names: [String] = [], at = 0
        while at + 46 <= list.count, u32(list, at) == 0x0201_4b50 {
            if u16(list, at + 8) & 1 != 0 { return .problem("The zip has a password.") }
            guard let e = entry(list, at) else { break }
            names.append(e.name)
            if names.count > mostEntries { return .problem("There are too many files in the zip.") }
            at = e.next
        }
        let files = names.compactMap(file)
        if files.isEmpty { return .problem("The zip is empty.") }
        if files.contains(where: { $0.hasSuffix(".zip") }), !files.contains(where: { audio($0) || image($0) || $0.hasSuffix(".mp4") }) {
            return .problem("There are zips inside this one. Unpack it first and send those.")
        }
        let kind = detect(names)
        if let kind, size > UInt64(kind.most) { return .problem(tooBig(kind.most)) }
        return .fine(kind)
    }

    /// One record of the zip's list at `at`.
    private static func entry(_ list: [UInt8], _ at: Int) -> (name: String, next: Int)? {
        let n = u16(list, at + 28)
        guard at + 46 + n <= list.count else { return nil }
        return (String(decoding: list[(at + 46)..<(at + 46 + n)], as: UTF8.self), at + 46 + n + u16(list, at + 30) + u16(list, at + 32))
    }

    /// The names in a zip that is already in memory, empty when it cannot be read.
    public static func names(in data: Data) -> [String] {
        let b = [UInt8](data)
        guard b.count >= 22, let end = stride(from: b.count - 22, through: max(0, b.count - 22 - 65535), by: -1).first(where: { u32(b, $0) == 0x0605_4b50 }) else { return [] }
        let size = Int(u32(b, end + 12))
        guard size <= end else { return [] }
        var at = end - size, out: [String] = []
        while at + 46 <= end, u32(b, at) == 0x0201_4b50, out.count < mostEntries, let e = entry(b, at) {
            out.append(e.name)
            at = e.next
        }
        return out
    }

    static func tooBig(_ most: Int) -> String { "The zip is over \(most >> 20) MB, more than the TV takes." }

    static func detect(_ entries: [String]) -> ZipKind? {
        var all = 0, sounds = 0, videos = 0, images = 0, packaged = 0, packList = false, wallList = false
        for e in entries {
            guard let n = file(e) else { continue }
            all += 1
            if n == "pack.json" { packList = true }
            else if n == "wallpaper.json" { wallList = true }
            else if audio(n) { sounds += 1 }
            else if n.hasSuffix(".mp4") { videos += 1 }
            else if image(n) {
                images += 1
                if packageImage(n) { packaged += 1 }
            }
        }
        if packList || wallList { return packList && wallList ? nil : packList ? .sound : .wallpaper }
        if videos > 0, sounds == 0 { return .wallpaper }
        if sounds * 2 > all { return .sound }
        if images * 2 > all, packaged * 2 > images { return .icon }
        return nil
    }

    /// The file's name in lowercase. Nil for folders, dot files and a Mac's own extras.
    static func file(_ entry: String) -> String? {
        let n = entry.replacingOccurrences(of: "\\", with: "/")
        guard !n.isEmpty, !n.hasSuffix("/") else { return nil }
        let parts = n.split(separator: "/")
        if parts.contains(where: { $0 == "__MACOSX" || ($0.hasPrefix(".") && $0 != "." && $0 != "..") }) { return nil }
        return parts.last?.lowercased()
    }

    private static func ends(_ n: String, _ list: [String]) -> Bool { list.contains { n.hasSuffix($0) && n.count > $0.count } }
    private static func audio(_ n: String) -> Bool { ends(n, [".wav", ".ogg", ".mp3", ".m4a"]) }
    private static func image(_ n: String) -> Bool { ends(n, [".png", ".webp", ".jpg", ".jpeg", ".gif"]) }

    /// "com.netflix.ninja.png": an icon named after an Android app.
    static func packageImage(_ n: String) -> Bool {
        guard ends(n, [".png", ".webp"]), let dot = n.lastIndex(of: ".") else { return false }
        let parts = n[..<dot].split(separator: ".", omittingEmptySubsequences: false)
        return parts.count >= 2 && parts.allSatisfy { $0.startsWithLetter && $0.isPlain(and: "_") }
    }

    private static func u16(_ b: [UInt8], _ i: Int) -> Int { Int(b[i]) | Int(b[i + 1]) << 8 }
    private static func u32(_ b: [UInt8], _ i: Int) -> UInt32 { UInt32(u16(b, i)) | UInt32(u16(b, i + 2)) << 16 }
}
