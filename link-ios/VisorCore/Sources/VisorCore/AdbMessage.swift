import Foundation

/// Plain words for the screen. Never holds a pairing code, a key or the token.
public struct AdbError: Error, Equatable, Sendable, CustomStringConvertible {
    public enum Kind: Sendable { case other, unreachable, timeout, closed, tls, notTLS, wrongCode, blocked }
    public let kind: Kind
    public let words: String
    public init(_ words: String, _ kind: Kind = .other) { self.words = words; self.kind = kind }
    public var description: String { words }

    public static let closed = AdbError("The TV closed the connection.", .closed)
    public static let stopped = AdbError("Stopped.", .closed)
}

/// A byte stream to the TV. The app's one is Network.framework (AdbNetwork), the tests use a fake TV.
public protocol AdbTransport: Sendable {
    /// Exactly `count` bytes. Throws when the other side is silent for `timeout` seconds or the stream ends.
    func read(_ count: Int, timeout: Double) async throws -> Data
    func write(_ data: Data) async throws
    /// Safe from anywhere, and it ends a read that is waiting.
    func close()
}

/// One adb packet: a 24 byte header (six little endian words) and a payload. See AOSP protocol.txt.
public struct AdbMessage: Equatable, Sendable {
    public static let header = 24
    public static let sync: UInt32 = 0x434e5953, connect: UInt32 = 0x4e584e43, auth: UInt32 = 0x48545541, open: UInt32 = 0x4e45504f
    public static let okay: UInt32 = 0x59414b4f, close: UInt32 = 0x45534c43, write: UInt32 = 0x45545257, startTLS: UInt32 = 0x534c5453
    public static let authToken: UInt32 = 1, authSignature: UInt32 = 2, authPublicKey: UInt32 = 3

    public static let version: UInt32 = 0x01000001, stlsVersion: UInt32 = 0x01000000
    public static let ourMaxData = 256 * 1024
    public static let hostBanner = Data("host::\0".utf8)

    public let command, arg0, arg1: UInt32
    public let payload: Data

    public init(_ command: UInt32, _ arg0: UInt32 = 0, _ arg1: UInt32 = 0, _ payload: Data = Data()) {
        self.command = command
        self.arg0 = arg0
        self.arg1 = arg1
        self.payload = Data(payload)
    }

    public static var hello: AdbMessage { AdbMessage(connect, version, UInt32(ourMaxData), hostBanner) }

    public func encode() -> Data {
        var out = Data(capacity: Self.header + payload.count)
        let sum = payload.reduce(UInt32(0)) { $0 &+ UInt32($1) }
        for word in [command, arg0, arg1, UInt32(payload.count), sum, ~command] {
            for i in 0..<4 { out.append(UInt8(truncatingIfNeeded: word >> (8 * i))) }
        }
        return out + payload
    }

    /// The header checked, and how many payload bytes follow. The checksum is ignored, as both sides do today.
    public static func decodeHeader(_ d: Data, maxData: Int) throws -> (command: UInt32, arg0: UInt32, arg1: UInt32, length: Int) {
        let b = [UInt8](d)
        guard b.count == header else { throw AdbError.closed }
        func word(_ i: Int) -> UInt32 { (0..<4).reduce(UInt32(0)) { $0 | UInt32(b[4 * i + $1]) << (8 * $1) } }
        let command = word(0)
        guard command == ~word(5) else { throw AdbError("Not an adb packet (bad magic).") }
        guard [sync, connect, auth, open, okay, close, write, startTLS].contains(command) else { throw AdbError("Unknown adb command.") }
        let length = word(3)
        guard length <= UInt32(maxData) else { throw AdbError("An adb packet was too big: \(length)") }
        return (command, word(1), word(2), Int(length))
    }

    public static func read(_ from: AdbTransport, maxData: Int = ourMaxData, timeout: Double) async throws -> AdbMessage {
        let h = try decodeHeader(await from.read(header, timeout: timeout), maxData: maxData)
        let payload = h.length > 0 ? try await from.read(h.length, timeout: timeout) : Data()
        return AdbMessage(h.command, h.arg0, h.arg1, payload)
    }

    static func name(_ c: UInt32) -> String {
        String(decoding: (0..<4).map { UInt8(truncatingIfNeeded: c >> (8 * $0)) }, as: UTF8.self)
    }
}

/// The part of the connection that is still plain text: we send CNXN, the TV answers STLS, we send STLS, and from then
/// on the same TCP connection speaks TLS. Fed with whatever has arrived, so it can sit inside a protocol framer.
public enum AdbUpgrade {
    public enum Step: Equatable, Sendable {
        /// Not a whole message yet: at least this many bytes are needed.
        case need(Int)
        /// Take `used` bytes, send `reply`, then TLS starts.
        case ready(used: Int, reply: Data)
    }

    /// Throws `.notTLS` when the TV answers with the old plain protocol (port 5555).
    public static func answer(_ received: Data) throws -> Step {
        guard received.count >= AdbMessage.header else { return .need(AdbMessage.header) }
        let h = try AdbMessage.decodeHeader(Data(received.prefix(AdbMessage.header)), maxData: AdbMessage.ourMaxData)
        guard h.command == AdbMessage.startTLS else { throw AdbError("This port does not use TLS.", .notTLS) }
        let used = AdbMessage.header + h.length
        guard received.count >= used else { return .need(used) }
        return .ready(used: used, reply: AdbMessage(AdbMessage.startTLS, AdbMessage.stlsVersion).encode())
    }
}
