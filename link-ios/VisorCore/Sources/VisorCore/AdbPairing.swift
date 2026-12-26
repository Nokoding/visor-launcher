import Foundation
#if canImport(CryptoKit)
import CryptoKit
#endif

/// AES-128-GCM, the tag at the end of what `seal` gives. `open` is nil when the tag does not match.
public struct AdbGCM: Sendable {
    let seal: @Sendable (_ key: Data, _ nonce: Data, _ plain: Data) -> Data?
    let open: @Sendable (_ key: Data, _ nonce: Data, _ sealed: Data) -> Data?

    public init(seal: @escaping @Sendable (Data, Data, Data) -> Data?, open: @escaping @Sendable (Data, Data, Data) -> Data?) {
        self.seal = seal
        self.open = open
    }

    #if canImport(CryptoKit)
    public static let apple = AdbGCM(
        seal: { key, nonce, plain in
            guard let n = try? AES.GCM.Nonce(data: nonce), let box = try? AES.GCM.seal(plain, using: SymmetricKey(data: key), nonce: n) else { return nil }
            return box.ciphertext + box.tag
        },
        open: { key, nonce, sealed in
            guard sealed.count >= 16, let n = try? AES.GCM.Nonce(data: nonce),
                  let box = try? AES.GCM.SealedBox(nonce: n, ciphertext: sealed.dropLast(16), tag: sealed.suffix(16)) else { return nil }
            return try? AES.GCM.open(box, using: SymmetricKey(data: key))
        })
    #endif
}

/// The client side of Wireless debugging pairing, after the TLS 1.3 connection to the pairing port is up
/// (AOSP pairing_connection.cpp). A port of the Android app's PairingClient.java:
/// 1. password = the code bytes + 64 bytes exported from the TLS session (label "adb-label" plus a NUL)
/// 2. both sides send a SPAKE2 message (type 0), the client is Alice
/// 3. key = HKDF-SHA256(spake key, no salt, info "adb pairing_auth aes-128-gcm key"), 16 bytes
/// 4. both sides send a PeerInfo (type 1): 8192 bytes, a type byte (0 is an RSA key) then the data, sealed with
///    AES-128-GCM, the nonce a little endian counter in 12 bytes starting at 0
/// Each packet has a 6 byte header: version 1, type, payload length as 4 bytes big endian.
public enum AdbPairing {
    public static let exportLabel = "adb-label\0"
    public static let exportSize = 64
    static let typeSpake = 0, typePeerInfo = 1
    static let peerInfoSize = 1 << 13
    static let maxPayload = 2 * peerInfoSize
    static let clientName = Data("adb pair client\0".utf8)
    static let serverName = Data("adb pair server\0".utf8)

    /// One counter per direction. The tests' stand-in TV uses it too.
    struct Seal {
        let key: Data
        let gcm: AdbGCM
        private var sent: UInt64 = 0, received: UInt64 = 0

        init(spakeKey: Data, gcm: AdbGCM) {
            key = AdbHash.hkdf(spakeKey, info: Data("adb pairing_auth aes-128-gcm key".utf8), length: 16)
            self.gcm = gcm
        }

        private static func nonce(_ counter: UInt64) -> Data {
            Data((0..<12).map { $0 < 8 ? UInt8(truncatingIfNeeded: counter >> (8 * $0)) : 0 })
        }

        mutating func encrypt(_ plain: Data) throws -> Data {
            defer { sent += 1 }
            guard let out = gcm.seal(key, Self.nonce(sent), plain) else { throw AdbError("Could not encrypt.") }
            return out
        }

        /// Nil when the tag does not match, which is what a wrong code gives.
        mutating func decrypt(_ sealed: Data) -> Data? {
            defer { received += 1 }
            return gcm.open(key, Self.nonce(received), sealed)
        }
    }

    static func packet(_ type: Int, _ payload: Data) -> Data {
        let n = payload.count
        return Data([1, UInt8(type), UInt8(truncatingIfNeeded: n >> 24), UInt8(truncatingIfNeeded: n >> 16),
                     UInt8(truncatingIfNeeded: n >> 8), UInt8(truncatingIfNeeded: n)]) + payload
    }

    static func read(_ link: AdbTransport, type: Int, timeout: Double) async throws -> Data {
        let h = [UInt8](try await link.read(6, timeout: timeout))
        guard h.count == 6, h[0] == 1 else { throw AdbError("The TV speaks another pairing version.") }
        guard Int(h[1]) == type else { throw AdbError("Unexpected packet type \(h[1]).") }
        let size = h[2...].reduce(0) { $0 << 8 | Int($1) }
        guard size > 0, size <= maxPayload else { throw AdbError("Bad packet size.") }
        return try await link.read(size, timeout: timeout)
    }

    /// `code` is the six digits, or the one tap's password. `keyMaterial` is the 64 exported bytes, `publicKeyLine`
    /// what `AdbPublicKey.line` makes. Returns the TV's PeerInfo (its type byte first). `random64` is for the tests.
    @discardableResult
    public static func pair(_ link: AdbTransport, code: String, keyMaterial: Data, publicKeyLine: Data, gcm: AdbGCM,
                            timeout: Double = 15, random64: Data? = nil) async throws -> Data {
        guard keyMaterial.count == exportSize else { throw AdbError("No TLS key material.") }
        guard publicKeyLine.count <= peerInfoSize - 1 else { throw AdbError("The key is too long.") }
        var spake = Spake2(role: .alice, myName: clientName, theirName: serverName)
        do {
            let message = spake.generateMessage(password: Data(code.utf8) + keyMaterial, random64: random64)
            try await link.write(packet(typeSpake, message))
            guard let key = spake.processMessage(try await read(link, type: typeSpake, timeout: timeout)) else { throw AdbError("The TV sent a bad message.") }
            var seal = Seal(spakeKey: key, gcm: gcm)
            var info = Data([0]) + publicKeyLine
            info += Data(count: peerInfoSize - info.count)
            try await link.write(packet(typePeerInfo, try seal.encrypt(info)))
            let answer = try await read(link, type: typePeerInfo, timeout: timeout)
            guard let plain = seal.decrypt(answer) else { throw AdbError("Wrong code.", .wrongCode) }
            guard plain.count == peerInfoSize else { throw AdbError("The TV sent a bad peer info.") }
            return plain
        } catch let e as AdbError where e.kind == .closed {
            // adbd closes the pairing socket without a message when the code is wrong
            throw AdbError("Wrong code, or the TV closed the connection.", .wrongCode)
        }
    }
}
