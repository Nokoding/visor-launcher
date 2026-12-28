import Foundation

/// The TV's address and port. Only addresses inside a home network are accepted, so a bad link
/// cannot point the app at a server on the internet. Nothing is looked up here.
public struct TVAddress: Equatable, Codable, Sendable {
    public static let defaultPort = 8765

    public let host: String
    public let port: Int

    /// Nil when the host is not a home network address or the port is out of range.
    public init?(host raw: String, port: Int = TVAddress.defaultPort) {
        let host = Self.cleanHost(raw)
        guard Self.isPrivate(host), (1...65535).contains(port) else { return nil }
        self.host = host
        self.port = port
    }

    /// For the tests.
    init(loopback port: Int) {
        host = "127.0.0.1"
        self.port = port
    }

    /// The same TV on another port.
    init(sameHost a: TVAddress, port: Int) {
        host = a.host
        self.port = port
    }

    /// What a person typed: "192.168.1.20", "192.168.1.20:8765" or "http://192.168.1.20/".
    public init?(typed: String) {
        let parts = Self.split(typed)
        guard let colon = parts.firstIndex(of: ":") else {
            self.init(host: parts)
            return
        }
        guard let port = Self.port(String(parts[parts.index(after: colon)...])) else { return nil }
        self.init(host: String(parts[..<colon]), port: port)
    }

    public func url(_ path: String) -> URL? { URL(string: "http://\(host):\(port)\(path)") }

    /// 1 to 65535 in plain digits.
    static func port(_ s: String) -> Int? {
        guard (1...5).contains(s.count), s.utf8.allSatisfy({ $0 >= 48 && $0 <= 57 }), let v = Int(s) else { return nil }
        return (1...65535).contains(v) ? v : nil
    }

    private static func split(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        for scheme in ["http://", "https://"] where s.lowercased().hasPrefix(scheme) { s = String(s.dropFirst(scheme.count)) }
        return String(s.prefix { $0 != "/" })
    }

    static func cleanHost(_ raw: String) -> String {
        let s = split(raw)
        let ok = s.utf8.allSatisfy { c in
            (c >= 48 && c <= 57) || (c >= 65 && c <= 90) || (c >= 97 && c <= 122) || c == 45 || c == 46 || c == 95
        }
        return ok ? s.lowercased() : ""
    }

    static func isPrivate(_ host: String) -> Bool {
        guard !host.isEmpty, host.utf8.count <= 253 else { return false }
        if let ip = ipv4(host) {
            switch ip[0] {
            case 10: return true
            case 172: return (16...31).contains(ip[1])
            case 192: return ip[1] == 168
            case 169: return ip[1] == 254
            default: return false
            }
        }
        // 1.2.3 or 999.1.1.1: not a name and not an address
        if host.utf8.allSatisfy({ ($0 >= 48 && $0 <= 57) || $0 == 46 }) { return false }
        if host.hasPrefix(".") || host.hasSuffix(".") || host.hasPrefix("-") || host.contains("..") { return false }
        if !host.contains(".") { return true }
        return [".local", ".lan", ".home", ".home.arpa", ".internal"].contains { host.hasSuffix($0) }
    }

    static func ipv4(_ h: String) -> [Int]? {
        let parts = h.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 4 else { return nil }
        var out: [Int] = []
        for p in parts {
            guard (1...3).contains(p.count), p.utf8.allSatisfy({ $0 >= 48 && $0 <= 57 }), let v = Int(p), v <= 255 else { return nil }
            out.append(v)
        }
        return out
    }
}
