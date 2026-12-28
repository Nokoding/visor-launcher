import Foundation

/// The browser's one box, its recent sites and favorites, and which pages go straight to a TV app.
public enum WebAddress {
    public static let search = "https://duckduckgo.com/?q="
    public static let mostRecent = 9, mostFavorites = 18

    private static let hostPattern = #"^([a-z0-9\x{00a1}-\x{ffff}]([a-z0-9\x{00a1}-\x{ffff}-]*[a-z0-9\x{00a1}-\x{ffff}])?\.)+[a-z\x{00a1}-\x{ffff}][a-z0-9\x{00a1}-\x{ffff}-]+(:[0-9]{1,5})?$"#

    /// What the box means: an address (https unless it says http), else a search. Nil for an empty box.
    public static func go(_ typed: String) -> String? {
        let t = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        if t.isEmpty { return nil }
        if !t.contains(where: \.isWhitespace) {
            if WebURL.isWeb(t) { return t }
            let start = String(t.prefix { !"/?#".contains($0) })
            if start.range(of: hostPattern, options: [.regularExpression, .caseInsensitive]) != nil { return "https://" + t }
        }
        var out = ""
        for b in t.utf8 {
            let c = Character(UnicodeScalar(b))
            if b < 128 && (c.isLetter || c.isNumber || ".-*_".contains(c)) { out.append(c) }
            else if b == 32 { out += "+" }
            else { out += String(format: "%%%02X", b) }
        }
        return search + out
    }

    /// The name on a tile: the host without www.
    public static func name(_ url: String) -> String {
        guard WebURL.isWeb(url), let h = PlayLink.host(url) else { return "" }
        return h.hasPrefix("www.") ? String(h.dropFirst(4)) : h
    }

    /// True for a page of a video on a site whose TV app opens the link: it is sent as it is.
    public static func tvApp(_ url: String) -> Bool {
        guard WebURL.isWeb(url), PlayLink.kind(url) == .site else { return false }
        let host = name(url), rest = String(url.dropFirst(WebURL.origin(url).count)), low = rest.lowercased()
        if host == "youtu.be" { return rest.count > 1 }
        if host.hasSuffix("youtube.com") || host.hasSuffix("youtube-nocookie.com") {
            return ["/watch?", "/shorts/", "/live/", "/embed/"].contains { low.hasPrefix($0) }
        }
        // Twitch: a channel, a video or a clip, not the front page and its lists
        return rest.count > 1 && !["/directory", "/search", "/?"].contains { low.hasPrefix($0) }
    }
}

/// Favorites, recent sites and the Ad Block choices. Kept in a file of its own that stays out of backups.
public struct WebShelf: Codable, Equatable, Sendable {
    public var favorites: [String] = []
    /// The site only, never the page: newest first.
    public private(set) var recent: [String] = []
    public var adBlock = true
    /// Sites where the block is off.
    public var adBlockOff: Set<String> = []

    public init() {}

    /// Junk gives an empty shelf, and only web addresses come back.
    public static func read(_ data: Data?) -> WebShelf {
        guard let data, data.count <= 1 << 20, var s = try? JSONDecoder().decode(WebShelf.self, from: data) else { return WebShelf() }
        func keep(_ u: String) -> Bool { WebURL.isWeb(u) && u.utf16.count <= PlayLink.mostURL }
        s.favorites = Array(s.favorites.filter(keep).prefix(WebAddress.mostFavorites))
        s.recent = Array(s.recent.filter(keep).prefix(WebAddress.mostRecent))
        return s
    }

    public var data: Data { (try? JSONEncoder().encode(self)) ?? Data() }

    public mutating func visited(_ url: String) {
        let name = WebAddress.name(url)
        if name.isEmpty { return }
        recent.removeAll { WebAddress.name($0) == name }
        recent.insert(WebURL.origin(url) + "/", at: 0)
        if recent.count > WebAddress.mostRecent { recent.removeLast(recent.count - WebAddress.mostRecent) }
    }

    public mutating func clearRecent() { recent = [] }

    /// Adds the page, or takes it out when it is in. True when it is in now.
    @discardableResult public mutating func favorite(_ url: String) -> Bool {
        if favorites.contains(url) {
            favorites.removeAll { $0 == url }
            return false
        }
        guard WebURL.isWeb(url), url.utf16.count <= PlayLink.mostURL, favorites.count < WebAddress.mostFavorites else { return false }
        favorites.append(url)
        return true
    }
}
