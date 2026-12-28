import Foundation

/// The browser's own reading of web addresses, the same on every system. Addresses come from strangers: pages and playlists.
public enum WebURL {
    public static let most = 8000

    public static func isWeb(_ url: String) -> Bool {
        let low = url.prefix(8).lowercased()
        return low.hasPrefix("http://") || low.hasPrefix("https://")
    }

    struct Parts {
        var scheme: String, authority: String
        /// Path, then "?" and the query. No fragment.
        var rest: String
        var host: String
        var port: Int
    }

    /// Nil when it is not an http or https address, has a user name or has no host.
    static func parts(_ url: String) -> Parts? {
        guard isWeb(url), let sep = url.range(of: "://") else { return nil }
        let scheme = url[..<sep.lowerBound].lowercased()
        let after = url[sep.upperBound...]
        let authority = String(after.prefix { !"/?#".contains($0) })
        let rest = String(after.dropFirst(authority.count).prefix { $0 != "#" })
        guard !authority.contains("@"), let host = PlayLink.host(url) else { return nil }
        var tail = Substring(authority)
        if authority.hasPrefix("[") {
            guard let end = authority.firstIndex(of: "]") else { return nil }
            tail = authority[authority.index(after: end)...]
        } else if let colon = authority.firstIndex(of: ":") {
            tail = authority[colon...]
        } else {
            tail = ""
        }
        var port = scheme == "https" ? 443 : 80
        if !tail.isEmpty {
            guard tail.hasPrefix(":") else { return nil }
            let digits = tail.dropFirst()
            if !digits.isEmpty {
                guard digits.count <= 5, digits.allSatisfy({ $0.isASCII && $0.isNumber }), let n = Int(digits), (1...65535).contains(n) else { return nil }
                port = n
            }
        }
        return Parts(scheme: scheme, authority: authority, rest: rest, host: host, port: port)
    }

    /// Spaces and the like written as %20, so that the address can go into a request and is not encoded a second time.
    public static func clean(_ url: String) -> String {
        let bytes = Array(url.utf8)
        let hex = Array("0123456789ABCDEF".utf8)
        var out: [UInt8] = []
        out.reserveCapacity(bytes.count)
        func isHex(_ i: Int) -> Bool { i < bytes.count && Character(UnicodeScalar(bytes[i])).isHexDigit }
        // square brackets belong to the host only (an IPv6 address)
        var start = 0
        if let r = url.range(of: "://") {
            start = url.utf8.distance(from: url.startIndex, to: r.upperBound)
            while start < bytes.count, !"/?#".utf8.contains(bytes[start]) { start += 1 }
        }
        var fragment = false
        for (i, c) in bytes.enumerated() {
            var odd = c <= 0x20 || c >= 0x7F || "<>\"{}|\\^`".utf8.contains(c)
            if i >= start, c == 0x5B || c == 0x5D { odd = true }
            if c == 0x25, !(isHex(i + 1) && isHex(i + 2)) { odd = true }
            if c == 0x23 { if fragment { odd = true }; fragment = true }
            if odd { out.append(0x25); out.append(hex[Int(c >> 4)]); out.append(hex[Int(c & 15)]) } else { out.append(c) }
        }
        return String(decoding: out, as: UTF8.self)
    }

    /// ref against base, or nil when the result is not an http or https address. No fragment.
    public static func resolve(_ base: String, _ ref: String) -> String? {
        var r = Substring(ref)
        while let c = r.unicodeScalars.first, c.value <= 32 { r = Substring(r.unicodeScalars.dropFirst()) }
        while let c = r.unicodeScalars.last, c.value <= 32 { r = Substring(r.unicodeScalars.dropLast()) }
        r = r.prefix { $0 != "#" }
        let text = String(r)
        let all: String
        if let colon = text.firstIndex(of: ":"), let first = text.first, first.isASCII, first.isLetter,
           text[..<colon].allSatisfy({ $0.isASCII && ($0.isLetter || $0.isNumber || "+.-".contains($0)) }) {
            // it has its own scheme
            guard isWeb(text) else { return nil }
            all = text
        } else {
            guard let b = parts(base) else { return nil }
            let root = b.scheme + "://" + b.authority
            let basePath = String(b.rest.prefix { $0 != "?" })
            if text.hasPrefix("//") { all = b.scheme + ":" + text }
            else if text.isEmpty { all = root + b.rest }
            else if text.hasPrefix("?") { all = root + (basePath.isEmpty ? "/" : basePath) + text }
            else if text.hasPrefix("/") { all = root + text }
            else {
                let folder = basePath.lastIndex(of: "/").map { String(basePath[...$0]) } ?? "/"
                all = root + folder + text
            }
        }
        guard let p = parts(all) else { return nil }
        let path = String(p.rest.prefix { $0 != "?" })
        let out = p.scheme + "://" + p.authority + withoutDots(path) + p.rest.dropFirst(path.count)
        return out.utf8.count > most ? nil : out
    }

    /// "a/./b/../c" is "a/c". Nothing climbs above the root.
    private static func withoutDots(_ path: String) -> String {
        guard path.contains("/.") else { return path }
        let pieces = path.split(separator: "/", omittingEmptySubsequences: false)
        var out: [Substring] = []
        for (i, p) in pieces.enumerated() {
            let last = i == pieces.count - 1
            if p == "." || p == ".." {
                if p == "..", out.count > 1 { out.removeLast() }
                if last { out.append("") }
            } else {
                out.append(p)
            }
        }
        return out.joined(separator: "/")
    }

    /// "https://host:port" as it is written.
    public static func origin(_ url: String) -> String {
        guard let sep = url.range(of: "://") else { return "" }
        let end = url[sep.upperBound...].firstIndex { "/?#".contains($0) } ?? url.endIndex
        return String(url[..<end])
    }

    /// The path in small letters, without query and fragment.
    static func path(_ url: String) -> String {
        guard let sep = url.range(of: "://") else { return "" }
        return String(url[sep.upperBound...].drop { !"/?#".contains($0) }.prefix { $0 != "?" && $0 != "#" }).lowercased()
    }
}
