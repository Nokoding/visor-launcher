import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

public struct WebCookie: Equatable, Sendable {
    public var name, value: String
    /// With a leading dot the cookie also goes to the names under it, without one to that host alone.
    public var domain: String
    public var path: String
    public var secure: Bool
    public var expires: Date?

    public init(name: String, value: String, domain: String, path: String = "/", secure: Bool = false, expires: Date? = nil) {
        self.name = name; self.value = value; self.domain = domain; self.path = path; self.secure = secure; self.expires = expires
    }
}

/// The browser's cookies as the relay needs them: each request gets only what belongs to that very address. In memory only.
public final class WebCookies: @unchecked Sendable {
    public static let most = 3000, mostHeader = 16 << 10

    private let lock = NSLock()
    private var all: [WebCookie]

    public init(_ cookies: [WebCookie] = []) { all = Array(cookies.prefix(Self.most)) }

    /// The Cookie header for one address, "" when there is none.
    public func header(for url: String, now: Date = Date()) -> String {
        guard let p = WebURL.parts(url) else { return "" }
        let path = p.rest.prefix { $0 != "?" }
        let at = path.isEmpty ? "/" : String(path)
        let list = lock.withLock { all }.filter { c in
            var d = c.domain.lowercased()
            let under = d.hasPrefix(".")
            if under { d.removeFirst() }
            guard !d.isEmpty, p.host == d || (under && d.contains(".") && p.host.hasSuffix("." + d)) else { return false }
            if c.secure && p.scheme != "https" { return false }
            if let e = c.expires, e <= now { return false }
            let cp = c.path.isEmpty ? "/" : c.path
            return at == cp || (at.hasPrefix(cp) && (cp.hasSuffix("/") || at.dropFirst(cp.count).first == "/"))
        }
        var out = ""
        // the most exact path first, as browsers do
        for c in list.sorted(by: { $0.path.count > $1.path.count }) {
            let one = c.name.isEmpty ? c.value : c.name + "=" + c.value
            // by bytes: "\r\n" is one Character, so a search for "\n" alone passes over it
            guard !one.utf8.contains(where: { $0 < 32 || $0 == 127 || $0 == 0x3B }), out.utf8.count + one.utf8.count < Self.mostHeader else { continue }
            out += out.isEmpty ? one : "; " + one
        }
        return out
    }

    /// What a server set on an answer for url. A cookie for someone else's name is left out.
    func keep(setCookie: String, url: URL) {
        guard let host = url.host?.lowercased() else { return }
        for h in HTTPCookie.cookies(withResponseHeaderFields: ["Set-Cookie": setCookie], for: url) {
            var d = h.domain.lowercased()
            while d.hasPrefix(".") { d.removeFirst() }
            guard d == host || (d.contains(".") && host.hasSuffix("." + d)) else { continue }
            let c = WebCookie(name: h.name, value: h.value, domain: h.domain, path: h.path, secure: h.isSecure, expires: h.expiresDate)
            lock.withLock {
                all.removeAll { $0.name == c.name && $0.domain == c.domain && $0.path == c.path }
                if all.count < Self.most { all.append(c) }
            }
        }
    }
}
