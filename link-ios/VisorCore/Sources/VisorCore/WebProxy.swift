import Foundation

/// The browser's own proxy. The password is not in here, it stays in the Keychain.
public struct WebProxy: Codable, Equatable, Sendable {
    public enum Kind: String, Codable, CaseIterable, Sendable { case http, socks5 }

    public var kind: Kind
    public var host: String
    public var port: Int
    public var user: String
    public var on: Bool

    public init(kind: Kind = .http, host: String = "", port: Int = 0, user: String = "", on: Bool = false) {
        self.kind = kind; self.host = host; self.port = port; self.user = user; self.on = on
    }

    public var usable: Bool { Self.goodHost(host) && (1...65535).contains(port) && user.utf8.count <= 255 }

    public static func goodHost(_ host: String) -> Bool {
        !host.isEmpty && host.utf8.count <= 253 && host.allSatisfy { $0.isASCII && ($0.isLetter || $0.isNumber || ".-_:".contains($0)) }
    }

    /// A pasted line: "host:port", "socks5://name:password@host:port" and the like. Nil when it is not one.
    public static func parse(_ text: String) -> (proxy: WebProxy, password: String)? {
        var t = Substring(text.trimmingCharacters(in: .whitespacesAndNewlines))
        var kind = Kind.http
        if let r = t.range(of: "://") {
            switch t[..<r.lowerBound].lowercased() {
            case "http", "https": kind = .http
            case "socks5", "socks5h", "socks": kind = .socks5
            default: return nil
            }
            t = t[r.upperBound...]
        }
        while t.hasSuffix("/") { t = t.dropLast() }
        var user = "", password = ""
        // a password may hold an "@" of its own
        if let at = t.lastIndex(of: "@") {
            let login = t[..<at]
            let colon = login.firstIndex(of: ":")
            let u = String(colon.map { login[..<$0] } ?? login), p = colon.map { String(login[login.index(after: $0)...]) } ?? ""
            user = u.removingPercentEncoding ?? u
            password = p.removingPercentEncoding ?? p
            t = t[t.index(after: at)...]
        }
        guard let colon = t.lastIndex(of: ":"), let port = Int(t[t.index(after: colon)...]) else { return nil }
        var host = String(t[..<colon])
        if host.hasPrefix("["), host.hasSuffix("]") { host = String(host.dropFirst().dropLast()) }
        else if host.contains(":") { return nil }
        let proxy = WebProxy(kind: kind, host: host, port: port, user: user, on: false)
        return proxy.usable ? (proxy, password) : nil
    }

    /// What the check of the address may come back with: an address and nothing else.
    public static func seenAddress(_ answer: String) -> String? {
        let t = answer.trimmingCharacters(in: .whitespacesAndNewlines)
        return t.utf8.count <= 45 && NetGuard.address(t) != nil ? t : nil
    }
}
