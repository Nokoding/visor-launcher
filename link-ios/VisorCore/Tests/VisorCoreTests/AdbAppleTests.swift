// The parts that need Apple's Security and Network frameworks, so they run on the Mac only.
#if os(macOS)
import Foundation
import Network
import Security
import Testing
@testable import VisorCore

private func vector(_ base64: String) -> Data { Data(base64Encoded: base64, options: .ignoreUnknownCharacters)! }

private func javaKey() -> SecKey {
    let attributes: [String: Any] = [kSecAttrKeyType as String: kSecAttrKeyTypeRSA, kSecAttrKeyClass as String: kSecAttrKeyClassPrivate]
    return SecKeyCreateWithData(vector(AdbVectors.privatePKCS1) as CFData, attributes as CFDictionary, nil)!
}

/// The throwaway key and certificate Java made, held in memory only.
private func javaIdentity() throws -> AdbIdentity {
    let options: [String: Any] = [kSecImportExportPassphrase as String: "test", kSecImportToMemoryOnly as String: true]
    var out: CFArray?
    let status = SecPKCS12Import(vector(AdbVectors.p12) as CFData, options as CFDictionary, &out)
    try #require(status == errSecSuccess, "p12 import said \(status)")
    let first = (out as! [[String: Any]])[0]
    return AdbIdentity(first[kSecImportItemIdentity as String] as! SecIdentity)!
}

/// The server side of the plain part, what AdbRelay talks to.
private final class TVFramer: NWProtocolFramerImplementation {
    static let label = "adb-stls-tv"
    static let definition = NWProtocolFramer.Definition(implementation: TVFramer.self)
    private var asked = false

    init(framer: NWProtocolFramer.Instance) {}
    func start(framer: NWProtocolFramer.Instance) -> NWProtocolFramer.StartResult { .willMarkReady }

    func handleInput(framer: NWProtocolFramer.Instance) -> Int {
        while true {
            var command: UInt32 = 0
            // CNXN carries "host::" and a NUL, STLS carries nothing
            let size = AdbMessage.header + (asked ? 0 : AdbMessage.hostBanner.count)
            let got = framer.parseInput(minimumIncompleteLength: size, maximumLength: size) { buffer, _ in
                guard let buffer, buffer.count >= size else { return 0 }
                command = (try? AdbMessage.decodeHeader(Data(buffer.prefix(AdbMessage.header)), maxData: 100).command) ?? 0
                return size
            }
            guard got else { return size }
            if !asked && command == AdbMessage.connect {
                asked = true
                framer.writeOutput(data: AdbMessage(AdbMessage.startTLS, AdbMessage.stlsVersion).encode())
            } else if asked && command == AdbMessage.startTLS {
                framer.passThroughInput()
                framer.passThroughOutput()
                framer.markReady()
                return 0
            } else {
                framer.markFailed(error: .posix(.EBADMSG))
                return 0
            }
        }
    }

    func handleOutput(framer: NWProtocolFramer.Instance, message: NWProtocolFramer.Message, messageLength: Int, isComplete: Bool) {
        try? framer.writeOutputNoCopy(length: messageLength)
    }
    func wakeup(framer: NWProtocolFramer.Instance) {}
    func stop(framer: NWProtocolFramer.Instance) -> Bool { true }
    func cleanup(framer: NWProtocolFramer.Instance) {}
}

/// A TV on the loopback address.
private final class StandIn: @unchecked Sendable {
    let listener: NWListener
    private let lock = NSLock()
    private var certificates: [Data] = []
    var clientCertificate: Data? { lock.withLock { certificates.last } }

    init(identity: AdbIdentity?, upgrade: Bool, serve: @escaping @Sendable (AdbLink) async throws -> Void) throws {
        var tls: NWProtocolTLS.Options?
        let seen = Seen()
        if let identity {
            let options = NWProtocolTLS.Options()
            let s = options.securityProtocolOptions
            sec_protocol_options_set_min_tls_protocol_version(s, .TLSv13)
            sec_protocol_options_set_local_identity(s, sec_identity_create(identity.identity)!)
            sec_protocol_options_set_peer_authentication_required(s, true)
            sec_protocol_options_set_verify_block(s, { _, trust, answer in
                let chain = SecTrustCopyCertificateChain(sec_trust_copy_ref(trust).takeRetainedValue()) as? [SecCertificate]
                if let first = chain?.first { seen.add(SecCertificateCopyData(first) as Data) }
                answer(true)
            }, AdbLink.queue)
            tls = options
        }
        let p = NWParameters(tls: tls, tcp: NWProtocolTCP.Options())
        if upgrade { p.defaultProtocolStack.applicationProtocols.append(NWProtocolFramer.Options(definition: TVFramer.definition)) }
        listener = try NWListener(using: p)
        seen.owner = self
        listener.newConnectionHandler = { connection in
            let link = AdbLink(connection)
            Task {
                do {
                    try await link.start(timeout: 10)
                    try await serve(link)
                } catch {
                    link.close()
                }
            }
        }
    }

    private final class Seen: @unchecked Sendable {
        weak var owner: StandIn?
        func add(_ d: Data) { owner?.lock.withLock { owner?.certificates.append(d) } }
    }

    func start() async throws -> Int {
        try await withCheckedThrowingContinuation { done in
            listener.stateUpdateHandler = { [listener] state in
                switch state {
                case .ready:
                    listener.stateUpdateHandler = nil
                    done.resume(returning: Int(listener.port!.rawValue))
                case .failed(let e):
                    listener.stateUpdateHandler = nil
                    done.resume(throwing: e)
                default: break
                }
            }
            listener.start(queue: AdbLink.queue)
        }
    }
}

/// adbd after the connection is up: says CNXN, then answers one shell command.
private func shell(_ link: AdbLink) async throws {
    try await link.write(AdbMessage(AdbMessage.connect, AdbMessage.version, 1 << 20, Data("device::ro.product.model=StandIn;features=cmd\0".utf8)).encode())
    let open = try await AdbMessage.read(link, timeout: 10)
    let local = open.arg0
    try await link.write(AdbMessage(AdbMessage.okay, 7, local).encode())
    try await link.write(AdbMessage(AdbMessage.write, 7, local, Data("hello from the TV\r\n".utf8)).encode())
    _ = try await AdbMessage.read(link, timeout: 10)
    try await link.write(AdbMessage(AdbMessage.close, 7, local).encode())
}

private final class Text: @unchecked Sendable {
    private let lock = NSLock()
    private var data = Data()
    func add(_ d: Data) { lock.withLock { data += d } }
    var value: String { lock.withLock { String(decoding: data, as: UTF8.self) } }
}

@Suite(.serialized) struct AdbAppleTests {
    @Test func signingAndDecryptingAsJavaDoes() throws {
        let key = javaKey()
        #expect(try AdbIdentity.signToken(Data(adbHex: AdbVectors.authToken), with: key) == vector(AdbVectors.authSignature))
        #expect(try AdbIdentity.decrypt(vector(AdbVectors.oaepSecret), with: key) == Data("0123456789abcdef".utf8))
        let java = vector(AdbVectors.certificate)
        var outer = DER(java)
        var cert = DER(outer.next(0x30)!)
        var tbs = DER(cert.next(0x30)!)
        _ = tbs.next(0xa0)
        let serial = tbs.next(0x02)!
        #expect(try AdbIdentity.certificate(for: key, commonName: "Visor Link", serial: serial) == java)
        #expect(SecCertificateCreateWithData(nil, java as CFData) != nil)
    }

    @Test(.timeLimit(.minutes(1))) func theKeyLivesInTheKeychain() throws {
        AdbIdentity.forget()
        defer { AdbIdentity.forget() }
        let made = try AdbIdentity.load()
        #expect(made.publicKey.modulus.count == 256)
        #expect(try AdbIdentity.load().publicKey == made.publicKey, "the same one the second time")
        _ = try made.auth(name: "x").sign(Data(count: 20))
    }

    @Test(.timeLimit(.minutes(1))) func theUpgradeThenTLSThenACommand() async throws {
        let identity = try javaIdentity()
        let tv = try StandIn(identity: identity, upgrade: true, serve: shell)
        let port = try await tv.start()
        defer { tv.listener.cancel() }
        let session = try await AdbNet.session(TVAddress(loopback: port), identity: identity, name: "visorlink@test")
        #expect(session.isTLS)
        #expect(session.banner.contains("StandIn"))
        let got = Text()
        try await session.shell("echo", idleTimeout: 10) { got.add($0) }
        #expect(got.value == "hello from the TV\r\n")
        #expect(tv.clientCertificate == vector(AdbVectors.certificate), "the TV was shown our certificate")
        await session.close()
    }

    @Test(.timeLimit(.minutes(1))) func aPortWithoutTLSIsSpokenToPlainly() async throws {
        let identity = try javaIdentity()
        // the old way: AUTH, a signature, then CNXN. The first connection gives up at AUTH, the second goes through
        let tv = try StandIn(identity: nil, upgrade: false) { link in
            _ = try await AdbMessage.read(link, timeout: 10)
            try await link.write(AdbMessage(AdbMessage.auth, AdbMessage.authToken, 0, Data(adbHex: AdbVectors.authToken)).encode())
            let signature = try await AdbMessage.read(link, timeout: 10)
            guard signature.payload == vector(AdbVectors.authSignature) else { throw AdbError("wrong signature") }
            try await link.write(AdbMessage(AdbMessage.connect, AdbMessage.version, 4096, Data("device::\0".utf8)).encode())
            _ = try await AdbMessage.read(link, timeout: 10)
        }
        let port = try await tv.start()
        defer { tv.listener.cancel() }
        let session = try await AdbNet.session(TVAddress(loopback: port), identity: identity, name: "visorlink@test")
        #expect(!session.isTLS)
        await session.close()
    }

    /// The TV takes the connection and says nothing: this ends by itself, and Stop ends it at once.
    @Test(.timeLimit(.minutes(1))) func stopEndsPairingWithASilentTV() async throws {
        let identity = try javaIdentity()
        let tv = try DeafTV()
        defer { tv.close() }
        let job = Task { try await AdbNet.pair(TVAddress(loopback: tv.port), identity: identity, code: "482915", name: "visorlink@test") }
        try await Task.sleep(for: .seconds(1))
        let start = ContinuousClock.now
        job.cancel()
        await #expect(throws: AdbError.stopped) { try await job.value }
        #expect(ContinuousClock.now - start < .seconds(1))
    }

    @Test(.timeLimit(.minutes(1))) func pairingOverRealTLS() async throws {
        let identity = try javaIdentity()
        let material = Text()
        let tv = try StandIn(identity: identity, upgrade: false) { link in
            let secret = try link.exportKey()
            // if the NUL were cut off the label, these two would be the same
            material.add(Data((secret == (try link.exportKey(label: "adb-label")) ? "same" : "differ").utf8))
            var bob = Spake2(role: .bob, myName: AdbPairing.serverName, theirName: AdbPairing.clientName)
            let mine = bob.generateMessage(password: Data("482915".utf8) + secret)
            let theirs = try await AdbPairing.read(link, type: AdbPairing.typeSpake, timeout: 10)
            try await link.write(AdbPairing.packet(AdbPairing.typeSpake, mine))
            var seal = AdbPairing.Seal(spakeKey: bob.processMessage(theirs)!, gcm: .apple)
            let sealed = try await AdbPairing.read(link, type: AdbPairing.typePeerInfo, timeout: 10)
            guard seal.decrypt(sealed) != nil else { link.close(); return }
            try await link.write(AdbPairing.packet(AdbPairing.typePeerInfo, try seal.encrypt(Data([1]) + Data(count: AdbPairing.peerInfoSize - 1))))
        }
        let port = try await tv.start()
        defer { tv.listener.cancel() }
        try await AdbNet.pair(TVAddress(loopback: port), identity: identity, code: "482915", name: "visorlink@test")
        #expect(material.value == "differ")
        await #expect(throws: AdbError.self) {
            try await AdbNet.pair(TVAddress(loopback: port), identity: identity, code: "111111", name: "visorlink@test")
        }
    }
}
#endif
