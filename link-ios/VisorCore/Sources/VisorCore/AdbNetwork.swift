#if canImport(Network)
import Foundation
import Network
import Security

/// A TCP or TLS connection with Network.framework. To the TV it goes through `AdbRelay`, so never through a proxy.
public final class AdbLink: AdbTransport, @unchecked Sendable {
    let connection: NWConnection
    private let relay: AdbRelay?
    /// What TLS asks this app is answered here, never on a connection's own queue.
    static let queue = DispatchQueue(label: "com.nokoding.visorlink.adb", attributes: .concurrent)
    /// Each connection has its own, so one that hangs holds up no other.
    private let own = DispatchQueue(label: "com.nokoding.visorlink.adb.link")

    static let writeTime = 30.0

    init(_ connection: NWConnection, relay: AdbRelay? = nil) {
        self.connection = connection
        self.relay = relay
    }

    /// Waits until the connection is ready, TLS included. `alive` is asked once after two seconds, false gives up then.
    func start(timeout: Double, alive: (@Sendable () -> Bool)? = nil) async throws {
        let once = Once<Bool>()
        connection.stateUpdateHandler = { [connection] state in
            switch state {
            case .ready: once.finish(.success(true))
            case .failed(let e): once.finish(.failure(Self.problem(e)))
            case .cancelled: once.finish(.failure(AdbError.stopped))
            case .waiting(let e):
                let p = Self.problem(e)
                var refused = false
                if case .posix(let code) = e { refused = code == .ECONNREFUSED }
                if refused || p.kind == .tls, once.finish(.failure(p)) { connection.cancel() }
            default: break
            }
        }
        connection.start(queue: own)
        Limited.after(timeout) { [connection] in
            if once.finish(.failure(AdbError("The secure connection did not start.", .timeout))) { connection.cancel() }
        }
        if let alive {
            Limited.after(2) { [connection] in
                if !alive(), once.finish(.failure(AdbError("This device did not open its own connection.", .timeout))) { connection.cancel() }
            }
        }
        _ = try await ended(once)
    }

    /// Ends at once when the task is cancelled, also when the connection never says another word.
    private func ended<T: Sendable>(_ once: Once<T>) async throws -> T {
        try await withTaskCancellationHandler {
            try await once.value()
        } onCancel: {
            once.finish(.failure(AdbError.stopped))
            close()
        }
    }

    static func problem(_ e: NWError) -> AdbError {
        switch e {
        case .tls(let status): return AdbError("TLS failed (\(status)).", .tls)
        case .posix(let code) where code == .ECONNREFUSED: return AdbError("Nothing answers on that port.", .unreachable)
        default: return AdbError("The connection failed.", .closed)
        }
    }

    public func read(_ count: Int, timeout: Double) async throws -> Data {
        let once = Once<Data>()
        Limited.after(timeout) { [weak self] in
            if once.finish(.failure(AdbError("The TV stopped answering.", .timeout))) { self?.close() }
        }
        connection.receive(minimumIncompleteLength: count, maximumLength: count) { data, _, _, error in
            if let data, data.count == count { once.finish(.success(data)) }
            else { once.finish(.failure(error.map(Self.problem) ?? AdbError.closed)) }
        }
        return try await ended(once)
    }

    public func write(_ data: Data) async throws {
        let once = Once<Bool>()
        Limited.after(Self.writeTime) { [weak self] in
            if once.finish(.failure(AdbError("The TV stopped taking data.", .timeout))) { self?.close() }
        }
        connection.send(content: data, completion: .contentProcessed { error in
            if let error { once.finish(.failure(Self.problem(error))) } else { once.finish(.success(true)) }
        })
        _ = try await ended(once)
    }

    public func close() {
        connection.cancel()
        relay?.close()
    }

    /// 64 bytes exported from the TLS session (RFC 5705). The label goes in with its NUL, as adb does it.
    func exportKey(label: String = AdbPairing.exportLabel, count: Int = AdbPairing.exportSize) throws -> Data {
        guard let tls = connection.metadata(definition: NWProtocolTLS.definition) as? NWProtocolTLS.Metadata else { throw AdbError("No TLS key material.", .tls) }
        let bytes = label.utf8.map { CChar(bitPattern: $0) }
        let secret = bytes.withUnsafeBufferPointer { sec_protocol_metadata_create_secret(tls.securityProtocolMetadata, $0.count, $0.baseAddress!, count) }
        // a dispatch_data_t is an NSData underneath
        guard let secret, let data = (secret as AnyObject) as? NSData else { throw AdbError("No TLS key material.", .tls) }
        return Data(referencing: data)
    }
}

/// Pairing and connecting over the real network.
public enum AdbNet {
    /// The same limits as in the Android app. Looking for a port has 8 seconds of its own (AdbFinder).
    static let reachTime = 5.0, secureTime = 10.0, codeTime = 20.0, helloTime = 15.0, keyTime = 10.0

    /// A write to a connection the other side has closed must be an error, not the end of the app. The tests died of
    /// that signal once with a framer in the stack.
    private static let ignoreBrokenPipes: Void = { _ = signal(SIGPIPE, SIG_IGN) }()

    /// TLS 1.3 with our certificate. The TV's is self signed and not checked, adb does not check it either: pairing
    /// protects with the code, and later the TV is the one that checks us.
    static func tls(_ identity: AdbIdentity) throws -> NWProtocolTLS.Options {
        let options = NWProtocolTLS.Options()
        let s = options.securityProtocolOptions
        guard let own = sec_identity_create(identity.identity) else { throw AdbError("The key on this device did not work.") }
        sec_protocol_options_set_min_tls_protocol_version(s, .TLSv13)
        sec_protocol_options_set_local_identity(s, own)
        nonisolated(unsafe) let held = own
        sec_protocol_options_set_challenge_block(s, { _, answer in answer(held) }, AdbLink.queue)
        sec_protocol_options_set_verify_block(s, { _, _, answer in answer(true) }, AdbLink.queue)
        return options
    }

    /// `inside`: this connection may not leave the device, whatever the proxy settings say.
    static func parameters(tls: NWProtocolTLS.Options?, inside: Bool) -> NWParameters {
        let tcp = NWProtocolTCP.Options()
        tcp.noDelay = true
        let p = NWParameters(tls: tls, tcp: tcp)
        p.preferNoProxies = true
        if inside { p.requiredInterfaceType = .loopback }
        return p
    }

    static func open(_ address: TVAddress, identity: AdbIdentity?, upgrade: Bool, say: @escaping @Sendable (AdbStep) -> Void) async throws -> AdbLink {
        _ = ignoreBrokenPipes
        say(.reaching)
        let stop = Wire.Stop()
        // a name is looked up in there, and only a home network answer is taken
        let relay = try await Limited.blocking(upgrade ? 2 * reachTime : reachTime + 1, late: AdbError("No answer. Check the address and the port.", .unreachable), quit: { stop.now() }, drop: { $0.close() }) {
            try AdbRelay.open(address, upgrade: upgrade, within: reachTime, stop: stop)
        }
        say(.securing)
        guard let port = NWEndpoint.Port(rawValue: UInt16(relay.port)) else { throw AdbError("Bad port.") }
        var inside = true
        while true {
            do {
                let p = parameters(tls: try identity.map { try tls($0) }, inside: inside)
                let link = AdbLink(NWConnection(host: "127.0.0.1", port: port, using: p), relay: relay)
                do {
                    try await link.start(timeout: secureTime) { relay.taken }
                    return link
                } catch {
                    link.connection.cancel()
                    throw error
                }
            } catch {
                // nobody came to the relay: once more without the rule about the way
                if inside, !relay.taken, !Task.isCancelled { inside = false; continue }
                relay.close()
                throw error
            }
        }
    }

    /// Wireless debugging pairing. The code is used once and never logged. `say` tells which step begins.
    public static func pair(_ address: TVAddress, identity: AdbIdentity, code: String, name: String,
                            say: @escaping @Sendable (AdbStep) -> Void = { _ in }) async throws {
        let link = try await open(address, identity: identity, upgrade: false, say: say)
        defer { link.close() }
        say(.code)
        _ = try await Limited.run(codeTime, late: AdbError("The TV stopped answering.", .timeout)) {
            try await AdbPairing.pair(link, code: code, keyMaterial: try link.exportKey(),
                                      publicKeyLine: identity.publicKey.line(name: name), gcm: .apple)
        }
    }

    /// Connects: TLS as Wireless debugging wants it, or the old plain way when the port does not ask for TLS.
    public static func session(_ address: TVAddress, identity: AdbIdentity, name: String,
                               say: @escaping @Sendable (AdbStep) -> Void = { _ in }) async throws -> AdbSession {
        do {
            let link = try await open(address, identity: identity, upgrade: true, say: say)
            say(.greeting)
            // the wait inside is for each message, this one is for all of it
            return try await Limited.run(helloTime, late: AdbError("The TV stopped answering.", .timeout)) {
                try await AdbSession.open(link, upgraded: true, wait: helloTime)
            }
        } catch let e as AdbError where e.kind == .notTLS {
            let link = try await open(address, identity: nil, upgrade: false, say: say)
            say(.greeting)
            return try await AdbSession.open(link, upgraded: false, auth: identity.auth(name: name))
        }
    }

    /// This device's key, made on first use. Apart from the rest, because the Keychain can keep a thread waiting.
    public static func identity() async throws -> AdbIdentity {
        try await Limited.blocking(keyTime, late: AdbError("The Keychain of this device did not answer.")) { try AdbIdentity.load() }
    }
}
#endif
