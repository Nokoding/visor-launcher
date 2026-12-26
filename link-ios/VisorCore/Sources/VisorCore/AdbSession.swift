import Foundation

/// The old RSA AUTH of adb over TCP (port 5555). Wireless debugging uses TLS and never asks for it.
public struct AdbAuth: Sendable {
    /// Signs the 20 byte token the way adb does: PKCS#1 v1.5 as if the token were a SHA-1 digest.
    let sign: @Sendable (Data) throws -> Data
    let publicKeyLine: Data
    public init(publicKeyLine: Data, sign: @escaping @Sendable (Data) throws -> Data) {
        self.publicKeyLine = publicKeyLine
        self.sign = sign
    }
}

/// One connection to an adb daemon, then one service at a time: a shell command, or a service with bytes sent to it,
/// such as an APK. A port of the Android app's AdbSession.java. Not run against a real TV.
public actor AdbSession {
    public typealias Sink = @Sendable (Data) -> Void

    /// The TV may wait for a person to tap Allow on the first connection.
    public static let authWait = 60.0

    private let link: AdbTransport
    public nonisolated let banner: String
    public nonisolated let features: Set<String>
    public nonisolated let isTLS: Bool
    private let maxData: Int
    private var nextLocal: UInt32 = 1
    private var current: (local: UInt32, remote: UInt32)?
    private var running = false
    public private(set) var isClosed = false

    private init(link: AdbTransport, banner: String, maxData: Int, tls: Bool) {
        self.link = link
        self.banner = banner
        self.maxData = maxData
        isTLS = tls
        var found: Set<String> = []
        if let r = banner.range(of: "features=") {
            found = Set(banner[r.upperBound...].prefix { $0 != ";" }.split(separator: ",").map(String.init))
        }
        features = found
    }

    /// `upgraded`: the CNXN and STLS exchange already happened below TLS, so the TV speaks next.
    public static func open(_ link: AdbTransport, upgraded: Bool, auth: AdbAuth? = nil, wait: Double = authWait) async throws -> AdbSession {
        do {
            if !upgraded { try await link.write(AdbMessage.hello.encode()) }
            var signed = false
            for _ in 0..<12 {
                let m: AdbMessage
                do {
                    m = try await AdbMessage.read(link, timeout: wait)
                } catch let e as AdbError where upgraded && e.kind == .closed && e != .stopped {
                    // TLS 1.3 is done on this side before the TV looks at the key, so a refusal shows up here
                    throw AdbError("The TV did not take this device's key.", .tls)
                }
                if m.command == AdbMessage.connect {
                    let max = Swift.max(256, Swift.min(Int(m.arg1), AdbMessage.ourMaxData))
                    let banner = String(decoding: m.payload, as: UTF8.self).replacingOccurrences(of: "\0", with: "")
                    return AdbSession(link: link, banner: banner, maxData: max, tls: upgraded)
                } else if m.command == AdbMessage.auth && m.arg0 == AdbMessage.authToken && !upgraded {
                    guard let auth else { throw AdbError("The TV wants a key but there is none.") }
                    if !signed {
                        try await link.write(AdbMessage(AdbMessage.auth, AdbMessage.authSignature, 0, try auth.sign(m.payload)).encode())
                        signed = true
                    } else {
                        try await link.write(AdbMessage(AdbMessage.auth, AdbMessage.authPublicKey, 0, auth.publicKeyLine).encode())
                    }
                } else if m.command == AdbMessage.startTLS {
                    throw AdbError("The TV wants TLS on this port.", .tls)
                } else {
                    throw AdbError("Unexpected \(AdbMessage.name(m.command)) while connecting.")
                }
            }
            throw AdbError("The TV did not finish connecting.")
        } catch {
            link.close()
            throw error
        }
    }

    /// Asks the TV to end the running service. That call then returns normally when the TV answers.
    public func stopCurrent() async {
        guard let c = current, c.remote != 0, !isClosed else { return }
        // a broken connection makes the running call fail by itself
        try? await link.write(AdbMessage(AdbMessage.close, c.local, c.remote).encode())
    }

    public func close() {
        isClosed = true
        link.close()
    }

    /// `shell:command`. A PTY is used, so lines end with CR LF.
    public func shell(_ command: String, idleTimeout: Double, sink: Sink) async throws {
        try await service("shell:" + command, idleTimeout: idleTimeout, input: nil, sink: sink)
    }

    /// An APK the way `adb install` does it for one file, with the file sent as the stream. `next` gives the next
    /// piece, at most `count` bytes, and nothing at the end.
    public func install(size: Int, next: @escaping @Sendable (_ count: Int) throws -> Data?, idleTimeout: Double, sink: Sink) async throws {
        guard size > 0 else { throw AdbError("The file is empty.") }
        let name = features.isEmpty || features.contains("cmd") ? "exec:cmd package install -r -S \(size)" : "exec:pm install -r -S \(size)"
        try await service(name, idleTimeout: idleTimeout, input: next, sink: sink)
    }

    func service(_ name: String, idleTimeout: Double, input: (@Sendable (Int) throws -> Data?)?, sink: Sink) async throws {
        guard !isClosed else { throw AdbError("Not connected.", .closed) }
        guard !running else { throw AdbError("Something is still running.") }
        running = true
        let local = nextLocal
        nextLocal += 1
        current = (local, 0)
        defer { running = false; current = nil }
        var remote: UInt32 = 0

        do {
            try await link.write(AdbMessage(AdbMessage.open, local, 0, Data((name + "\0").utf8)).encode())
            // OKAY (accepted) or CLSE (refused)
            while true {
                let m = try await mine(local, idleTimeout)
                if m.command == AdbMessage.okay || m.command == AdbMessage.write {
                    remote = m.arg0
                    current = (local, remote)
                    if m.command == AdbMessage.write { try await take(m, local, remote, sink) }
                    break
                }
                if m.command == AdbMessage.close { throw AdbError("The TV refused \(name.prefix { $0 != " " }.uppercased()).") }
            }
            if let input {
                while let chunk = try input(Swift.min(maxData, 64 * 1024)), !chunk.isEmpty {
                    try await link.write(AdbMessage(AdbMessage.write, local, remote, chunk).encode())
                    while true {
                        let m = try await mine(local, idleTimeout)
                        if m.command == AdbMessage.okay { break }
                        if m.command == AdbMessage.write { try await take(m, local, remote, sink) }
                        // the TV ended it early, its output says why
                        if m.command == AdbMessage.close { return }
                    }
                }
            }
            while true {
                let m = try await mine(local, idleTimeout)
                if m.command == AdbMessage.write { try await take(m, local, remote, sink) }
                if m.command == AdbMessage.close { return }
            }
        } catch {
            if isClosed { throw AdbError.stopped }
            // after a broken read the stream is in an unknown state, so the safe thing is a fresh connection
            if let e = error as? AdbError, e.kind != .other { close() }
            throw error
        }
    }

    /// The next message for this stream.
    private func mine(_ local: UInt32, _ timeout: Double) async throws -> AdbMessage {
        while true {
            let m = try await AdbMessage.read(link, timeout: timeout)
            if m.arg1 == local { return m }
        }
    }

    private func take(_ m: AdbMessage, _ local: UInt32, _ remote: UInt32, _ sink: Sink) async throws {
        sink(m.payload)
        try await link.write(AdbMessage(AdbMessage.okay, local, remote).encode())
    }
}
