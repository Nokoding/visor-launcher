import Foundation

/// Play on TV: what a shared link or video file is. The same decisions as the Android app (PlayLink, PlayFile).
/// Names and texts come from other apps and are treated as untrusted. No title and no address is ever logged.
public enum PlayLink {
    public static let mostURL = 2000, mostText = 20000

    public enum Kind: Equatable, Sendable {
        /// A link straight to a video.
        case direct
        /// A page whose TV app opens it: YouTube, Twitch.
        case site
        /// A site with copy protection. Nothing of it can play.
        case protected
        /// The address does not say. Ask the server what it is.
        case unknown
    }

    private static let protectedHosts = ["netflix.com", "disneyplus.com", "primevideo.com", "hulu.com", "max.com", "hbomax.com",
                                         "paramountplus.com", "peacocktv.com", "tv.apple.com"]

    /// The first http or https link in a text, without the punctuation around it. Nil when there is none or it is too long.
    public static func first(in text: String) -> String? {
        let t = String(text.prefix(mostText)) as NSString
        guard let pattern = try? NSRegularExpression(pattern: #"\bhttps?://[^\s<>"\\\p{Cc}\p{Cf}\p{Z}]+"#, options: .caseInsensitive) else { return nil }
        for m in pattern.matches(in: t as String, range: NSRange(location: 0, length: t.length)) {
            let u = trimmed(t.substring(with: m.range))
            if u.utf16.count <= mostURL, host(u) != nil { return u }
        }
        return nil
    }

    /// What was typed or pasted: a link in it, or a bare "youtu.be/abc".
    public static func typed(_ text: String) -> String? {
        if let u = first(in: text) { return u }
        let t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !t.contains(where: \.isWhitespace), !t.contains("://"), let dot = t.firstIndex(of: "."), dot != t.startIndex else { return nil }
        return first(in: "https://" + t)
    }

    private static func trimmed(_ s: String) -> String {
        var u = s
        while let c = u.last {
            let odd = ".,;:!?'\u{2019}\u{201D}".contains(c)
                || [(Character("("), Character(")")), ("[", "]"), ("{", "}")].contains { open, close in
                    c == close && u.count(where: { $0 == close }) > u.count(where: { $0 == open })
                }
            guard odd else { break }
            u.removeLast()
        }
        return u
    }

    private static func afterScheme(_ url: String) -> Substring {
        guard let r = url.range(of: "://") else { return "" }
        return url[r.upperBound...]
    }

    /// In small letters. Nil when the address has none or carries a user name.
    public static func host(_ url: String) -> String? {
        let at = afterScheme(url).prefix { !"/?#".contains($0) }.lowercased()
        if at.contains("@") { return nil }
        if at.hasPrefix("[") {
            guard let end = at.firstIndex(of: "]") else { return nil }
            let h = at[at.index(after: at.startIndex)..<end]
            return h.isEmpty ? nil : String(h)
        }
        var h = String(at.prefix { $0 != ":" })
        while h.hasSuffix(".") { h.removeLast() }
        return h.isEmpty ? nil : h
    }

    /// Without query and fragment.
    private static func path(_ url: String) -> String {
        String(afterScheme(url).drop { !"/?#".contains($0) }.prefix { $0 != "?" && $0 != "#" })
    }

    /// The video type the ending of the path names, or nil.
    public static func pathType(_ url: String) -> String? {
        let p = path(url).lowercased()
        guard let dot = p.lastIndex(of: ".") else { return nil }
        let e = String(p[p.index(after: dot)...])
        if e == "m3u8" { return PlayFile.hls }
        if e == "mpd" { return PlayFile.dash }
        return PlayFile.endings.contains(e) ? PlayFile.type(ending: e) : nil
    }

    public static func kind(_ url: String) -> Kind {
        guard var h = host(url) else { return .unknown }
        // the same hosts the TV knows (Visor's PtvWire.site)
        if h.hasPrefix("www.") { h.removeFirst(4) } else if h.hasPrefix("m.") { h.removeFirst(2) }
        if ["youtube.com", "youtu.be", "music.youtube.com", "youtube-nocookie.com", "twitch.tv", "clips.twitch.tv"].contains(h) { return .site }
        if protectedHosts.contains(where: { h == $0 || h.hasSuffix("." + $0) }) { return .protected }
        return pathType(url) == nil ? .unknown : .direct
    }

    /// The type to send for what a server said the address is, or nil when that is not a video.
    public static func served(contentType: String, url: String) -> String? {
        let t = PlayFile.mime(contentType)
        if ["application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/mpegurl", "audio/x-mpegurl"].contains(t) { return PlayFile.hls }
        if t == "application/dash+xml" { return PlayFile.dash }
        if t.hasPrefix("video/") || t == "application/x-matroska" || t == "application/mp4" {
            return PlayFile.type(given: t, ending: PlayFile.ending(name: "", type: t))
        }
        return t == "application/octet-stream" ? pathType(url) : nil
    }

    /// A name for a direct link: the last part of its path. Empty when there is none.
    public static func name(of url: String) -> String {
        guard let last = path(url).split(separator: "/").last.map(String.init) else { return "" }
        return PlayFile.title(last.removingPercentEncoding ?? last)
    }

    /// visorlink://play?u=https%3A%2F%2F... from a Shortcut. Any web page can open such an address, so the app asks before it sends.
    public static func fromAppLink(_ text: String) -> String? {
        guard text.utf8.count <= mostURL * 3 + 40, let r = text.range(of: "visorlink://play?u=", options: [.caseInsensitive, .anchored]) else { return nil }
        // one value only, so everything after "u=" is the link, also when a Shortcut did not encode its "&"
        var u = String(text[r.upperBound...])
        if !["http://", "https://"].contains(where: { u.lowercased().hasPrefix($0) }) { u = u.removingPercentEncoding ?? "" }
        // the link alone, not a text with a link somewhere in it
        return first(in: u) == u ? u : nil
    }
}

/// A link that is ready to be sent, or the words for why not. The same for the app and its share extension.
public struct PlayableLink: Equatable, Sendable {
    public let url: String
    public var title: String
    public var type: String
    /// A page whose TV app takes it: there is no player to pick.
    public var site = false

    public enum Look: Equatable, Sendable {
        case ready(PlayableLink)
        /// Only the server knows. Ask it for the content type, then `served`.
        case ask(PlayableLink)
        case no(String, String)
    }

    public static let none = Look.no("No Link in It", "Copy a link that starts with http, then paste it again.")
    public static let unreachable = Look.no("Cannot Reach the Link", "Check that it opens in Safari, then try again.")

    public static func look(_ url: String) -> Look {
        let host = PlayLink.host(url) ?? "", name = PlayLink.name(of: url)
        var link = PlayableLink(url: url, title: name.isEmpty ? host : name, type: "")
        switch PlayLink.kind(url) {
        case .site:
            link.title = host
            link.site = true
            return .ready(link)
        case .protected: return .no("This Site Is Copy Protected", "Its videos play only in its own app. Open that app on the TV.")
        case .direct:
            link.type = PlayLink.pathType(url) ?? ""
            return .ready(link)
        case .unknown: return .ask(link)
        }
    }

    /// `contentType` as the server said it, nil when it did not answer.
    public func served(_ contentType: String?) -> Look {
        guard let contentType else { return Self.unreachable }
        guard let type = PlayLink.served(contentType: contentType, url: url) else {
            return .no("No Video in That Link", "It is a page. Visor Link plays links to a video file, YouTube and Twitch.")
        }
        var link = self
        link.type = type
        return .ready(link)
    }
}

public enum PlayFile {
    public static let mostTitle = 200, mostStem = 60
    public static let hls = "application/x-mpegURL", dash = "application/dash+xml"
    public static let endings = ["mp4", "m4v", "mkv", "webm", "mov", "avi", "ts", "m2ts", "3gp", "flv", "wmv", "mpg", "mpeg", "ogv"]

    private static func last(_ name: String) -> String {
        guard let dot = name.lastIndex(of: ".") else { return "" }
        return name[name.index(after: dot)...].lowercased()
    }

    public static func isVideoName(_ name: String) -> Bool { endings.contains(last(name)) }

    /// In small letters without its parameters.
    public static func mime(_ given: String) -> String {
        given.prefix { $0 != ";" }.trimmingCharacters(in: .whitespaces).lowercased()
    }

    /// The ending the file is served under: the name's own when it is a video one, else the one for the type.
    public static func ending(name: String, type: String) -> String {
        if isVideoName(name) { return last(name) }
        switch mime(type) {
        case "video/x-matroska", "video/matroska", "application/x-matroska": return "mkv"
        case "video/webm": return "webm"
        case "video/quicktime": return "mov"
        case "video/3gpp": return "3gp"
        case "video/x-msvideo", "video/avi": return "avi"
        case "video/mp2t": return "ts"
        case "video/mpeg": return "mpg"
        default: return "mp4"
        }
    }

    /// The type a player is told.
    public static func type(ending: String) -> String {
        switch ending {
        case "mkv": "video/x-matroska"
        case "webm": "video/webm"
        case "mov": "video/quicktime"
        case "3gp": "video/3gpp"
        case "avi": "video/x-msvideo"
        case "ts", "m2ts": "video/mp2t"
        case "mpg", "mpeg": "video/mpeg"
        case "flv": "video/x-flv"
        case "wmv": "video/x-ms-wmv"
        case "ogv": "video/ogg"
        default: "video/mp4"
        }
    }

    /// The given type when it names one kind of video, else the one for the ending.
    public static func type(given: String, ending: String) -> String {
        let t = mime(given)
        let sub = t.dropFirst(6)
        let one = t.hasPrefix("video/") && (1...60).contains(sub.utf8.count) && sub.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || ".+-".contains($0)) }
        return one ? t : type(ending: ending)
    }

    /// One line without control or direction marks, at most mostTitle characters.
    public static func plain(_ given: String) -> String {
        var out = String.UnicodeScalarView(), space = false
        for s in given.unicodeScalars {
            if s.properties.isWhitespace || s.properties.generalCategory == .control {
                space = !out.isEmpty
            } else if s.properties.generalCategory != .format {
                if space { out.append(" "); space = false }
                out.append(s)
            }
            if out.count >= mostTitle { break }
        }
        return String(String(out).prefix(mostTitle)).trimmingCharacters(in: .whitespaces)
    }

    /// For the screen and the TV: no folders, no ending. "Video" when nothing is left.
    public static func title(_ given: String) -> String {
        var s = plain(given)
        if let cut = s.lastIndex(where: { $0 == "/" || $0 == "\\" }) { s = String(s[s.index(after: cut)...]) }
        if isVideoName(s), let dot = s.lastIndex(of: ".") { s = String(s[..<dot]) }
        s = s.trimmingCharacters(in: .whitespaces)
        return s.isEmpty ? "Video" : s
    }

    /// The file name in the address: letters, digits, dots, dashes and underscores, then the right ending.
    public static func urlName(_ given: String, ending: String) -> String {
        var b = ""
        for c in title(given).unicodeScalars {
            if b.utf8.count >= mostStem { break }
            if c.isASCII && (CharacterSet.alphanumerics.contains(c) || "-_.".unicodeScalars.contains(c)) { b.unicodeScalars.append(c) }
            else if !b.isEmpty && !b.hasSuffix("_") { b += "_" }
        }
        while b.hasPrefix(".") || b.hasPrefix("_") { b.removeFirst() }
        while b.hasSuffix(".") || b.hasSuffix("_") { b.removeLast() }
        return (b.isEmpty ? "video" : b) + "." + ending
    }

    /// True when an hvcC box names a 10 bit or deeper profile (Main 10, or the range extensions with more bits).
    public static func tenBit(hvcC: Data) -> Bool {
        let b = [UInt8](hvcC.prefix(20))
        // byte 17 and 18: bit depth of luma and chroma, minus 8, in the low three bits
        return b.count >= 19 && (b[1] & 0x1F == 2 || b[17] & 0x07 > 0 || b[18] & 0x07 > 0)
    }

    /// True when an avcC box names High 10, 4:2:2 or 4:4:4.
    public static func tenBit(avcC: Data) -> Bool {
        let b = [UInt8](avcC.prefix(2))
        return b.count == 2 && [110, 122, 244].contains(b[1])
    }

    /// What the video track of a file says about itself. Zero and false when unknown.
    public struct Picture: Equatable, Sendable {
        public var width = 0, height = 0
        public var dolbyVision = false, hdr = false, tenBit = false, proRes = false
        public init(width: Int = 0, height: Int = 0, dolbyVision: Bool = false, hdr: Bool = false, tenBit: Bool = false, proRes: Bool = false) {
            self.width = width; self.height = height
            self.dolbyVision = dolbyVision; self.hdr = hdr; self.tenBit = tenBit; self.proRes = proRes
        }

        /// One line when a Full HD TV box may not play this. Nil when nothing is known against it.
        public var warning: String? {
            if dolbyVision { return "This is Dolby Vision video. The TV may show wrong colors or nothing." }
            if proRes { return "This is ProRes video. The TV may not play it." }
            if max(width, height) > 1920 || min(width, height) > 1080 { return "This is \(width) by \(height), above Full HD. The TV may not play it." }
            if hdr { return "This is HDR video. The TV may show wrong colors or not play it." }
            if tenBit { return "This is 10 bit video. The TV may not play it." }
            return nil
        }
    }
}
