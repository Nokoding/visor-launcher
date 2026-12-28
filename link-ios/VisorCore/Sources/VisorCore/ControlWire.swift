import Foundation
#if canImport(CryptoKit)
import CryptoKit
#endif

/// The messages of the control connection: one type byte, numbers big endian.
public enum ControlMessage {
    static let move: UInt8 = 1, button: UInt8 = 2, scroll: UInt8 = 3, key: UInt8 = 4, text: UInt8 = 5, media: UInt8 = 6
    static let ping: UInt8 = 7, bye: UInt8 = 8, keyboard: UInt8 = 9, focus: UInt8 = 10
    static let textMost = 1000

    public enum Button: UInt8, Sendable { case left = 1, right = 2, middle = 3 }

    /// The media usages Visor takes (HID page 0x0C).
    public enum Media: UInt16, Sendable {
        case home = 0x223, back = 0x224, playPause = 0xCD, next = 0xB5, previous = 0xB6, volumeUp = 0xE9, volumeDown = 0xEA, mute = 0xE2
    }

    private static func int16(_ v: Int) -> [UInt8] {
        let u = UInt16(bitPattern: Int16(clamping: v))
        return [UInt8(u >> 8), UInt8(u & 255)]
    }

    public static func move(_ dx: Int, _ dy: Int) -> Data { Data([move] + int16(dx) + int16(dy)) }
    public static func button(_ b: Button, down: Bool) -> Data { Data([button, b.rawValue, down ? 1 : 0]) }
    public static func scroll(vertical: Int, horizontal: Int) -> Data { Data([scroll] + int16(vertical) + int16(horizontal)) }
    public static func key(_ usage: UInt16, down: Bool) -> Data { Data([key, UInt8(usage >> 8), UInt8(usage & 255), down ? 1 : 0]) }
    public static func media(_ m: Media, down: Bool) -> Data { Data([media, UInt8(m.rawValue >> 8), UInt8(m.rawValue & 255), down ? 1 : 0]) }
    public static func ping(_ n: UInt32) -> Data { Data([ping] + (0..<4).map { UInt8(truncatingIfNeeded: n >> (24 - 8 * $0)) }) }
    public static func keyboard(open: Bool) -> Data { Data([keyboard, open ? 1 : 0]) }
    public static func bye(_ reason: UInt8 = 0) -> Data { Data([bye, reason]) }

    /// As many messages as it takes, none over 1000 bytes and none cut inside a letter.
    public static func text(_ s: String) -> [Data] {
        var out: [Data] = [], part: [UInt8] = []
        for scalar in s.unicodeScalars {
            let more = Array(String(scalar).utf8)
            if part.count + more.count > textMost {
                out.append(Data([text] + part))
                part = []
            }
            part += more
        }
        if !part.isEmpty { out.append(Data([text] + part)) }
        return out
    }
}

#if canImport(CryptoKit)
/// One direction of one connection, AES-256-GCM. It counts its own frames from 0.
/// A frame is two bytes of length, then the message locked, with its tag at the end.
struct ControlFrames {
    enum Direction: UInt32 { case toTV = 0, toPhone = 1 }
    static let fewest = 17, most = 1040

    private let key: SymmetricKey
    private let direction: Direction
    private var counter: UInt64 = 0

    init(key: Data, _ direction: Direction) {
        self.key = SymmetricKey(data: key)
        self.direction = direction
    }

    private func nonce() throws -> AES.GCM.Nonce {
        var d = Data()
        for i in (0..<4).reversed() { d.append(UInt8(truncatingIfNeeded: direction.rawValue >> (8 * UInt32(i)))) }
        for i in (0..<8).reversed() { d.append(UInt8(truncatingIfNeeded: counter >> (8 * UInt64(i)))) }
        return try AES.GCM.Nonce(data: d)
    }

    struct Bad: Error {}

    /// The whole frame, length included.
    mutating func seal(_ plain: Data) throws -> Data {
        guard !plain.isEmpty, plain.count <= Self.most - 16 else { throw Bad() }
        let box = try AES.GCM.seal(plain, using: key, nonce: nonce())
        counter += 1
        let n = box.ciphertext.count + box.tag.count
        var out = Data([UInt8(n >> 8), UInt8(n & 255)])
        out.append(box.ciphertext)
        out.append(box.tag)
        return out
    }

    /// The message inside what followed the length. Throws when it does not open.
    mutating func open(_ sealed: Data) throws -> Data {
        guard (Self.fewest...Self.most).contains(sealed.count) else { throw Bad() }
        let box = try AES.GCM.SealedBox(nonce: nonce(), ciphertext: sealed.dropLast(16), tag: sealed.suffix(16))
        let plain = try AES.GCM.open(box, using: key)
        counter += 1
        return plain
    }
}
#endif
