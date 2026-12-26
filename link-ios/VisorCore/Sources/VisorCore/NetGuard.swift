import Foundation
#if canImport(Darwin)
import Darwin
#else
import Glibc
#endif

/// The browser's relay must never be a way into the home network: a page or a playlist may name any address, the router's
/// too. Only public addresses are followed. An address is 4 or 16 bytes here. Nothing is logged.
public enum NetGuard {
    /// What the relay asks before it connects. The tests use their own.
    public struct Rule: Sendable {
        public let name: @Sendable (String) -> Bool
        public let address: @Sendable ([UInt8]) -> Bool
        public init(name: @escaping @Sendable (String) -> Bool, address: @escaping @Sendable ([UInt8]) -> Bool) {
            self.name = name
            self.address = address
        }

        /// Public addresses only, and nothing on a network this device is on.
        public static let everywhere = Rule(name: { publicName($0) }, address: { publicAddress($0) && !sameNet($0, own()) })
    }

    private static let homeNames = ["localhost", "local", "lan", "home", "internal", "intranet", "home.arpa", "localdomain", "fritz.box"]

    /// False for names that only mean something at home, and for numbers written in unusual ways.
    public static func publicName(_ host: String) -> Bool {
        var h = host.lowercased()
        while h.hasSuffix(".") { h.removeLast() }
        if h.isEmpty || h.contains("%") || h.contains("@") { return false }
        if h.contains(":") {
            if h.hasPrefix("["), h.hasSuffix("]") { h = String(h.dropFirst().dropLast()) }
            guard let a = address(h) else { return false }
            return publicAddress(a)
        }
        // a number written another way (0x7f.1, 2130706433, 127.1): some resolvers take these as addresses
        if numberish(h) {
            let p = h.split(separator: ".", omittingEmptySubsequences: false)
            guard p.count == 4 else { return false }
            var b: [UInt8] = []
            for s in p {
                // a leading zero can mean octal
                guard (1...3).contains(s.count), s.allSatisfy({ $0.isASCII && $0.isNumber }), !(s.count > 1 && s.first == "0"), let n = UInt8(s) else { return false }
                b.append(n)
            }
            return publicAddress(b)
        }
        // "router", "nas": one word names are home names
        if !h.contains(".") { return false }
        return !homeNames.contains { h == $0 || h.hasSuffix("." + $0) }
    }

    private static func numberish(_ h: String) -> Bool {
        h.split(separator: ".", omittingEmptySubsequences: false).allSatisfy { s in
            if s.hasPrefix("0x") { return s.dropFirst(2).allSatisfy { $0.isHexDigit } }
            return !s.isEmpty && s.allSatisfy { $0.isASCII && $0.isNumber }
        }
    }

    /// The bytes of an address written out, nil for a name.
    public static func address(_ text: String) -> [UInt8]? {
        var four = in_addr()
        if inet_pton(AF_INET, text, &four) == 1 { return withUnsafeBytes(of: four) { Array($0) } }
        var six = in6_addr()
        if inet_pton(AF_INET6, text, &six) == 1 { return withUnsafeBytes(of: six) { Array($0) } }
        return nil
    }

    public static func publicAddress(_ b: [UInt8]) -> Bool {
        if b.count == 4 { return publicV4(b[0], b[1], b[2]) }
        guard b.count == 16 else { return false }
        if b[0] & 0xFE == 0xFC { return false } // unique local
        if b[0] >= 0xFE { return false } // link local, site local, multicast
        if b[0..<10].allSatisfy({ $0 == 0 }) { return false } // ::, ::1, IPv4 compatible and mapped
        // NAT64 (64:ff9b::/96) and 6to4 (2002::/16) carry an IPv4 address that has to be public too
        if b[0] == 0, b[1] == 0x64, b[2] == 0xFF, b[3] == 0x9B { return b[4] == 0 && b[5] == 0 && publicV4(b[12], b[13], b[14]) }
        if b[0] == 0x20, b[1] == 0x02 { return publicV4(b[2], b[3], b[4]) }
        return true
    }

    private static func publicV4(_ a: UInt8, _ b: UInt8, _ c: UInt8) -> Bool {
        if a == 0 || a == 10 || a == 127 || a >= 224 { return false }
        if a == 100, (64..<128).contains(b) { return false } // carrier NAT, also Tailscale
        if a == 169, b == 254 { return false }
        if a == 172, (16..<32).contains(b) { return false }
        if a == 192, b == 168 || (b == 0 && c == 0) { return false }
        return true
    }

    public struct Net: Sendable {
        public let address: [UInt8]
        public let bits: Int
        public init(address: [UInt8], bits: Int) {
            self.address = address
            self.bits = bits
        }
    }

    /// True when a sits in the subnet of one of these: a home network that hands out public addresses.
    public static func sameNet(_ a: [UInt8], _ nets: [Net]) -> Bool {
        for n in nets {
            let y = n.address
            guard y.count == a.count, n.bits >= (a.count == 4 ? 8 : 48), n.bits <= a.count * 8 else { continue }
            var same = true
            for k in 0..<n.bits where same { same = (a[k / 8] ^ y[k / 8]) & (0x80 >> (k % 8)) == 0 }
            if same { return true }
        }
        return false
    }

    /// The networks this device is on. Empty when it cannot be asked: the fixed ranges still hold.
    public static func own() -> [Net] {
        var list: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&list) == 0 else { return [] }
        defer { freeifaddrs(list) }
        var out: [Net] = []
        var next = list
        while let i = next {
            next = i.pointee.ifa_next
            let flags = Int32(i.pointee.ifa_flags)
            guard flags & Int32(IFF_UP) != 0, flags & Int32(IFF_LOOPBACK) == 0,
                  let a = bytes(i.pointee.ifa_addr), let m = bytes(i.pointee.ifa_netmask), a.count == m.count else { continue }
            out.append(Net(address: a, bits: m.reduce(0) { $0 + $1.nonzeroBitCount }))
        }
        return out
    }

    private static func bytes(_ raw: UnsafeMutablePointer<sockaddr>?) -> [UInt8]? {
        guard let raw else { return nil }
        if Int32(raw.pointee.sa_family) == AF_INET {
            return raw.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { p in withUnsafeBytes(of: p.pointee.sin_addr) { Array($0) } }
        }
        if Int32(raw.pointee.sa_family) == AF_INET6 {
            return raw.withMemoryRebound(to: sockaddr_in6.self, capacity: 1) { p in withUnsafeBytes(of: p.pointee.sin6_addr) { Array($0) } }
        }
        return nil
    }

    /// Every address of a name. Empty when it has none here. Blocking.
    public static func lookup(_ host: String) -> [[UInt8]] {
        if let a = address(host) { return [a] }
        var hints = addrinfo()
        hints.ai_family = AF_UNSPEC
        #if canImport(Darwin)
        hints.ai_socktype = SOCK_STREAM
        #else
        hints.ai_socktype = Int32(SOCK_STREAM.rawValue)
        #endif
        var list: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(host, nil, &hints, &list) == 0 else { return [] }
        defer { freeaddrinfo(list) }
        var out: [[UInt8]] = [], next = list
        while let n = next {
            if let a = bytes(n.pointee.ai_addr) { out.append(a) }
            next = n.pointee.ai_next
        }
        return out
    }
}
