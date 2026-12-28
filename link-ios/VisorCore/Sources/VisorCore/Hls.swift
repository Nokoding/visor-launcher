import Foundation

/// An HLS playlist: what is in it, and the same playlist with every address replaced by one of the relay's. A playlist comes
/// from a stranger, so a line that carries an address this does not know is left out, never passed through: the TV gets no
/// address but the relay's. Protected playlists (FairPlay, Widevine and the like) are refused.
public enum Hls {
    /// What an address in a playlist points at.
    public enum Item: Int, Sendable { case file = -1, playlist = 0, segment, key, map, subtitles }

    public static let mostText = 4 * 1024 * 1024, mostLines = 100_000

    public enum Problem: Error, Equatable { case locked, bad }

    public struct Info: Sendable {
        public var master = false, live = false
        /// Seconds of a media playlist.
        public var seconds = 0.0
        /// The playlists a main one names, the best picture first.
        public var children: [String] = []
        public var height = 0
        /// The first segment and key of a media playlist.
        public var segment = "", key = ""
        public var subtitlesOnly = false
    }

    public static func looksLike(_ text: String) -> Bool { start(text).hasPrefix("#EXTM3U") }

    private static func start(_ text: String) -> Substring { Substring(text.unicodeScalars.drop { $0 == "\u{FEFF}" || $0.properties.isWhitespace }) }

    public static func read(_ text: String, base: String) throws -> Info {
        var info = Info()
        _ = try walk(text, base, nil, &info)
        return info
    }

    /// names gives the line that stands for an address: the relay's own short name.
    public static func rewrite(_ text: String, base: String, names: (String, Item) -> String) throws -> String {
        var info = Info()
        return try withoutActuallyEscaping(names) { try walk(text, base, $0, &info) }
    }

    private static let attribute = try! NSRegularExpression(pattern: #"([A-Z0-9-]+)=("[^"]*"|[^,"]*)"#)
    private static let variable = try! NSRegularExpression(pattern: #"\{\$([A-Za-z0-9_-]+)\}"#)

    /// Each attribute with its value as written, quotes and all.
    private static func pairs(_ s: String) -> [(String, String)] {
        let n = s as NSString
        return attribute.matches(in: s, range: NSRange(location: 0, length: n.length)).map { (n.substring(with: $0.range(at: 1)), n.substring(with: $0.range(at: 2))) }
    }

    private static func attributes(_ s: String) -> [String: String] {
        var out: [String: String] = [:]
        for (k, v) in pairs(s) { out[k] = v.hasPrefix("\"") ? String(v.dropFirst().dropLast()) : v }
        return out
    }

    private static func walk(_ text: String, _ base: String, _ names: ((String, Item) -> String)?, _ info: inout Info) throws -> String {
        guard text.utf8.count <= mostText, looksLike(text) else { throw Problem.bad }
        let lines = start(text).unicodeScalars.split { $0 == "\n" || $0 == "\r" }
        guard lines.count <= mostLines else { throw Problem.bad }
        var out = ""
        var vars: [String: String] = [:]
        var variant = false, ended = false, vod = false, media = false, otherSegments = false, vtt = false
        var bestHeight = -1, bestBandwidth = -1, height = 0, bandwidth = 0

        func add(_ line: String) { out += line; out += "\n" }
        func add(_ abs: String, _ kind: Item) { if let names { add(names(abs, kind)) } }

        for raw in lines {
            var line = String(raw).trimmingCharacters(in: .whitespaces)
            if line.isEmpty { continue }
            if !vars.isEmpty, line.contains("{$") { line = try fill(line, vars) }
            if !line.hasPrefix("#") {
                guard let abs = WebURL.resolve(base, line) else { throw Problem.bad }
                if variant {
                    info.master = true
                    if height > bestHeight || (height == bestHeight && bandwidth > bestBandwidth) {
                        bestHeight = height
                        bestBandwidth = bandwidth
                        info.height = height
                        info.children.insert(abs, at: 0)
                    } else {
                        info.children.append(abs)
                    }
                    add(abs, .playlist)
                } else {
                    media = true
                    let low = abs.prefix { $0 != "?" }.lowercased()
                    let sub = low.hasSuffix(".vtt") || low.hasSuffix(".webvtt")
                    vtt = vtt || sub
                    otherSegments = otherSegments || !sub
                    if info.segment.isEmpty { info.segment = abs }
                    add(abs, sub ? .subtitles : .segment)
                }
                variant = false
                continue
            }
            if !line.hasPrefix("#EXT") { continue } // a comment
            let colon = line.firstIndex(of: ":")
            let tag = colon.map { String(line[..<$0]) } ?? line
            let rest = colon.map { String(line[line.index(after: $0)...]) } ?? ""
            if tag == "#EXT-X-DEFINE" {
                let a = attributes(rest)
                guard let n = a["NAME"], let v = a["VALUE"], vars.count <= 100 else { throw Problem.bad }
                vars[n] = v
                continue
            }
            switch tag {
            case "#EXT-X-STREAM-INF":
                variant = true
                let a = attributes(rest)
                let size = a["RESOLUTION"] ?? ""
                height = Int(size.lastIndex(of: "x").map { String(size[size.index(after: $0)...]) } ?? size) ?? 0
                bandwidth = Int(a["BANDWIDTH"] ?? "") ?? 0
            case "#EXTINF":
                media = true
                if let s = Double(rest.prefix { $0 != "," }.trimmingCharacters(in: .whitespaces)), s > 0, s < 100_000 { info.seconds += s }
            case "#EXT-X-ENDLIST": ended = true
            case "#EXT-X-PLAYLIST-TYPE": vod = rest.trimmingCharacters(in: .whitespaces) == "VOD"
            // low latency extras: without them the player takes whole segments
            case "#EXT-X-PART", "#EXT-X-PART-INF", "#EXT-X-PRELOAD-HINT", "#EXT-X-SERVER-CONTROL", "#EXT-X-RENDITION-REPORT", "#EXT-X-SKIP": continue
            default: break
            }
            var kind: Item?
            if tag == "#EXT-X-KEY" || tag == "#EXT-X-SESSION-KEY" {
                let a = attributes(rest)
                let method = (a["METHOD"] ?? "").uppercased()
                if method != "NONE" {
                    let format = a["KEYFORMAT"], uri = a["URI"]
                    if (format != nil && format != "identity") || method != "AES-128" || (uri?.lowercased().hasPrefix("skd:") ?? false) { throw Problem.locked }
                }
                kind = .key
            } else if tag == "#EXT-X-MAP" {
                kind = .map
            } else if tag == "#EXT-X-MEDIA" || tag == "#EXT-X-I-FRAME-STREAM-INF" {
                kind = .playlist
                info.master = true
            }
            if !rest.contains("URI="), !rest.contains("-URL="), !rest.contains("://") {
                add(line)
                continue
            }
            // an address in a tag this does not know goes nowhere
            guard let kind, let uri = attributes(rest)["URI"] else { continue }
            if kind == .key, uri.hasPrefix("data:") {
                add(line)
                continue
            }
            guard let abs = WebURL.resolve(base, uri) else { throw Problem.bad }
            if tag == "#EXT-X-MEDIA" { info.children.append(abs) }
            if kind == .key, info.key.isEmpty { info.key = abs }
            if let names {
                // only the quoted URI changes, every other attribute stays as it was
                var made = tag, join = ":"
                for (k, v) in pairs(rest) {
                    var value = v
                    if k == "URI" { value = "\"" + names(abs, kind) + "\"" }
                    // any other attribute with an address in it is left out
                    else if k.hasSuffix("URI") || k.hasSuffix("URL") || v.contains("://") { continue }
                    made += join + k + "=" + value
                    join = ","
                }
                add(made)
            }
        }
        info.live = media && !info.master && !ended && !vod
        info.subtitlesOnly = vtt && !otherSegments
        if !info.master && !media { throw Problem.bad }
        return out
    }

    private static func fill(_ line: String, _ vars: [String: String]) throws -> String {
        let n = line as NSString
        var out = "", at = 0
        for m in variable.matches(in: line, range: NSRange(location: 0, length: n.length)) {
            guard let v = vars[n.substring(with: m.range(at: 1))] else { throw Problem.bad }
            out += n.substring(with: NSRange(location: at, length: m.range.location - at)) + v
            at = m.range.location + m.range.length
            if out.utf8.count > 20_000 { throw Problem.bad }
        }
        return out + n.substring(from: at)
    }
}
