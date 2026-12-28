import Foundation

/// An RSA public key, big endian numbers without leading zeros.
public struct AdbPublicKey: Equatable, Sendable {
    public let modulus: Data
    public let exponent: Data

    public init?(modulus: Data, exponent: Data) {
        let n = Data(modulus.drop { $0 == 0 }), e = Data(exponent.drop { $0 == 0 })
        // adb needs a 2048 bit key
        guard n.count == 256, n.first! & 0x80 != 0, n.last! & 1 == 1, (1...4).contains(e.count) else { return nil }
        self.modulus = n
        self.exponent = e
    }

    /// PKCS#1 RSAPublicKey, which is what SecKeyCopyExternalRepresentation gives.
    public init?(pkcs1: Data) {
        var whole = DER(pkcs1)
        guard let seq = whole.next(0x30) else { return nil }
        var inside = DER(seq)
        guard let n = inside.next(0x02), let e = inside.next(0x02) else { return nil }
        self.init(modulus: n, exponent: e)
    }

    static let encodedSize = 4 + 4 + 256 + 256 + 4

    /// The binary format adb uses (AOSP android_pubkey.cpp), little endian: word count (64), n0inv = -1/n mod 2^32,
    /// the modulus, rr = (2^2048)^2 mod n, the exponent. 524 bytes.
    public var encoded: Data {
        let little = [UInt8](modulus.reversed())
        let n = Spake2.Scalar.limbs(little, 32)
        let n0 = UInt32(truncatingIfNeeded: n[0])
        var inverse = n0   // Newton: every round doubles the right bits
        for _ in 0..<5 { inverse = inverse &* (2 &- n0 &* inverse) }
        var rr = [UInt64](repeating: 0, count: 32)
        rr[0] = 1
        for _ in 0..<4096 {
            let carry = Spake2.Scalar.add(&rr, rr)
            if carry != 0 || !Spake2.Scalar.less(rr, n) { _ = Spake2.Scalar.subtract(&rr, n) }
        }
        var out = Data()
        func put(_ v: UInt32) { for i in 0..<4 { out.append(UInt8(truncatingIfNeeded: v >> (8 * i))) } }
        put(64)
        put(0 &- inverse)
        out += Data(little)
        out += Spake2.Scalar.bytes(rr)
        put(exponent.reduce(0) { $0 << 8 | UInt32($1) })
        return out
    }

    /// The public key alone, for Visor's POST /adb/pair.
    public var base64: String { encoded.base64EncodedString() }

    /// What adb sends in a PeerInfo or an AUTH_RSAPUBLICKEY packet: base64 of the key, a space, a name, a NUL.
    public func line(name: String) -> Data {
        let safe = name.isEmpty ? "visorlink" : name.replacingOccurrences(of: "\0", with: " ")
        return Data((base64 + " " + safe).utf8) + Data([0])
    }

    /// What this device and the TV card both show: the first 12 hex of SHA-256 of the key, in three groups.
    public var checkCode: String {
        let d = [UInt8](AdbHash.sha256(encoded).prefix(6))
        return stride(from: 0, to: 6, by: 2).map { String(format: "%02X%02X", d[$0], d[$0 + 1]) }.joined(separator: " ")
    }

    /// The name the TV shows for this device in its list of allowed computers.
    public static func name(model: String) -> String {
        var out = "visorlink@"
        for c in model.unicodeScalars {
            guard out.utf8.count < 40 else { break }
            let ok = c.isASCII && (("0"..."9").contains(c) || ("a"..."z").contains(c) || ("A"..."Z").contains(c) || ".-_".unicodeScalars.contains(c))
            out.append(ok ? Character(c) : "_")
        }
        return model.isEmpty ? out + "phone" : out
    }
}

/// The self signed certificate for the adb key, written by hand in DER like the Android app does: version 3, a serial,
/// SHA256withRSA, a name, fixed dates (2020 to 2049, so a TV with a wrong clock does not matter) and the key.
public enum AdbCertificate {
    private static let sha256RSA: [UInt8] = [0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01, 0x01, 0x0b]
    private static let rsa: [UInt8] = [0x2a, 0x86, 0x48, 0x86, 0xf7, 0x0d, 0x01, 0x01, 0x01]
    private static let commonNameID: [UInt8] = [0x55, 0x04, 0x03]

    /// Nine bytes that make a positive INTEGER which is never zero.
    public static func serial() -> Data {
        var r = SystemRandomNumberGenerator()
        var s = (0..<9).map { _ in UInt8.random(in: 0...255, using: &r) }
        s[0] = 0
        s[1] = (s[1] & 0x7f) | 0x01
        return Data(s)
    }

    /// `sign` is RSA PKCS#1 v1.5 with SHA-256 over the bytes it gets.
    public static func der(key: AdbPublicKey, commonName: String, serial: Data = serial(), sign: (Data) throws -> Data) rethrows -> Data {
        let algorithm = seq(tlv(0x06, Data(sha256RSA)) + Data([0x05, 0x00]))
        let name = seq(tlv(0x31, seq(tlv(0x06, Data(commonNameID)) + tlv(0x0c, Data(commonName.utf8)))))
        let validity = seq(tlv(0x17, Data("200101000000Z".utf8)) + tlv(0x17, Data("491231235959Z".utf8)))
        let inner = seq(integer(key.modulus) + integer(key.exponent))
        let info = seq(seq(tlv(0x06, Data(rsa)) + Data([0x05, 0x00])) + tlv(0x03, Data([0]) + inner))
        var body = tlv(0xa0, tlv(0x02, Data([2])))
        body += tlv(0x02, serial)
        body += algorithm
        body += name
        body += validity
        body += name
        body += info
        let tbs = seq(body)
        let signature = try sign(tbs)
        return seq(tbs + algorithm + tlv(0x03, Data([0]) + signature))
    }

    private static func integer(_ d: Data) -> Data { tlv(0x02, (d.first ?? 0) & 0x80 != 0 ? Data([0]) + d : d) }
    private static func seq(_ d: Data) -> Data { tlv(0x30, d) }

    static func tlv(_ tag: UInt8, _ body: Data) -> Data {
        var out = Data([tag])
        let n = body.count
        if n < 128 { out.append(UInt8(n)) }
        else if n < 256 { out += Data([0x81, UInt8(n)]) }
        else { out += Data([0x82, UInt8(n >> 8), UInt8(n & 0xff)]) }
        return out + body
    }
}

/// Just enough DER reading for a key.
struct DER {
    private var rest: [UInt8]
    init(_ d: Data) { rest = [UInt8](d) }

    mutating func next(_ tag: UInt8) -> Data? {
        guard rest.count >= 2, rest[0] == tag else { return nil }
        var length = Int(rest[1]), head = 2
        if length >= 128 {
            let n = length & 0x7f
            guard (1...2).contains(n), rest.count >= 2 + n else { return nil }
            length = rest[2..<2 + n].reduce(0) { $0 << 8 | Int($1) }
            head += n
        }
        guard rest.count >= head + length else { return nil }
        let out = Data(rest[head..<head + length])
        rest.removeFirst(head + length)
        return out
    }
}
