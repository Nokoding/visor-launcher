import Foundation
import Testing
@testable import VisorCore

/// A TV made of memory: what is written to it goes to `answer`, and what that returns can be read back.
final class FakeLink: AdbTransport, @unchecked Sendable {
    private let lock = NSLock()
    private var inbox = Data()
    private var waiting: (count: Int, done: CheckedContinuation<Data, Error>)?
    private var shut = false
    private(set) var written = Data()
    var answer: (@Sendable (Data, FakeLink) -> Void)?

    func read(_ count: Int, timeout: Double) async throws -> Data {
        try await withCheckedThrowingContinuation { done in
            lock.lock()
            if inbox.count >= count {
                let out = Data(inbox.prefix(count))
                inbox = Data(inbox.dropFirst(count))
                lock.unlock()
                done.resume(returning: out)
            } else if shut {
                lock.unlock()
                done.resume(throwing: AdbError.closed)
            } else {
                waiting = (count, done)
                lock.unlock()
            }
        }
    }

    func write(_ data: Data) async throws {
        lock.withLock { written += data }
        answer?(data, self)
    }

    /// From the TV's side.
    func send(_ data: Data) {
        lock.lock()
        inbox += data
        guard let w = waiting, inbox.count >= w.count else { lock.unlock(); return }
        waiting = nil
        let out = Data(inbox.prefix(w.count))
        inbox = Data(inbox.dropFirst(w.count))
        lock.unlock()
        w.done.resume(returning: out)
    }

    func close() {
        lock.lock()
        shut = true
        let w = waiting
        waiting = nil
        lock.unlock()
        w?.done.resume(throwing: AdbError.closed)
    }
}

private func parse(_ d: Data) -> AdbMessage {
    let h = try! AdbMessage.decodeHeader(Data(d.prefix(24)), maxData: 1 << 20)
    return AdbMessage(h.command, h.arg0, h.arg1, Data(d.dropFirst(24)))
}

/// A small adbd behind a FakeLink, one handler per message.
private final class FakeAdbd: @unchecked Sendable {
    let link = FakeLink()
    var service = ""
    var installed = Data()
    var size = 0
    var authRounds = 0
    var authKey = Data()
    private var local: UInt32 = 0

    init(features: String = "shell_v2,cmd", auth: Bool = false, upgraded: Bool = false) {
        let hello = AdbMessage(AdbMessage.connect, AdbMessage.version, 1 << 20, Data("device::ro.product.model=FakeTV;features=\(features)\0".utf8)).encode()
        let token = AdbMessage(AdbMessage.auth, AdbMessage.authToken, 0, Data(repeating: 9, count: 20)).encode()
        if upgraded { link.send(hello) }
        link.answer = { [unowned self] data, link in
            let m = parse(data)
            switch m.command {
            case AdbMessage.connect: link.send(auth ? token : hello)
            case AdbMessage.auth:
                authRounds += 1
                if m.arg0 == AdbMessage.authPublicKey { authKey = m.payload; link.send(hello) } else { link.send(token) }
            case AdbMessage.open:
                service = String(decoding: m.payload.dropLast(), as: UTF8.self)
                local = m.arg0
                if service.hasPrefix("refuse:") { say(AdbMessage.close, from: 0); return }
                say(AdbMessage.okay)
                if service.hasPrefix("shell:echo ") {
                    say(AdbMessage.write, Data((service.dropFirst(11) + "\r\n").utf8))
                } else if service.hasPrefix("exec:") {
                    size = Int(service.split(separator: " ").last!)!
                } else if service == "shell:forever" {
                    say(AdbMessage.write, Data("tick\r\n".utf8))
                }
            case AdbMessage.okay:
                if service == "shell:forever" { say(AdbMessage.write, Data("tick\r\n".utf8)) } else { say(AdbMessage.close) }
            case AdbMessage.write:
                installed += m.payload
                say(AdbMessage.okay)
                if installed.count >= size { say(AdbMessage.write, Data("Success\r\n".utf8)) }
            case AdbMessage.close: say(AdbMessage.close)
            default: break
            }
        }
    }

    private func say(_ command: UInt32, _ payload: Data = Data(), from: UInt32 = 77) {
        link.send(AdbMessage(command, from, local, payload).encode())
    }
}

private final class Collect: @unchecked Sendable {
    private let lock = NSLock()
    private var data = Data()
    func add(_ d: Data) { lock.withLock { data += d } }
    var text: String { lock.withLock { String(decoding: data, as: UTF8.self) } }
}

@Suite struct AdbTests {
    @Test func hashes() {
        #expect(AdbHash.sha256(Data("abc".utf8)) == Data(adbHex: "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"))
        #expect(AdbHash.sha512(Data("abc".utf8)).prefix(32) == Data(adbHex: "ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a"))
        // two blocks
        #expect(AdbHash.sha256(Data(repeating: 0x61, count: 200)) == Data(adbHex: "c2a908d98f5df987ade41b5fce213067efbcc21ef2240212a41e54b5e7c28ae5"))
        // RFC 5869 cases 3 and 1
        let ikm = Data(repeating: 0x0b, count: 22)
        #expect(AdbHash.hkdf(ikm, info: Data(), length: 42) == Data(adbHex: "8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8"))
        #expect(AdbHash.hkdf(ikm, salt: Data(adbHex: "000102030405060708090a0b0c"), info: Data(adbHex: "f0f1f2f3f4f5f6f7f8f9"), length: 42)
            == Data(adbHex: "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"))
    }

    @Test func spakeAgainstTheOracleThatWorksWithAndroid() {
        let password = Data("123456abcdefgh".utf8)
        let r1 = Data(adbHex: "01080f161d242b323940474e555c636a71787f868d949ba2a9b0b7bec5ccd3dae1e8eff6fd040b121920272e353c434a51585f666d747b828990979ea5acb3ba")
        let r2 = Data(adbHex: "fffcf9f6f3f0edeae7e4e1dedbd8d5d2cfccc9c6c3c0bdbab7b4b1aeaba8a5a29f9c999693908d8a8784817e7b7875726f6c696663605d5a5754514e4b484542")
        let key = Data(adbHex: "d753bfcafd181b949a50dff4a26fd05be274b6c0ff68eb193cfb1ea5f051a58ee1a7b11777553c2fe4cb5aed10d403228e4444c207df1b2b4d616b1800091424")
        var a = Spake2(role: .alice, myName: AdbPairing.clientName, theirName: AdbPairing.serverName)
        var b = Spake2(role: .bob, myName: AdbPairing.serverName, theirName: AdbPairing.clientName)
        let am = a.generateMessage(password: password, random64: r1), bm = b.generateMessage(password: password, random64: r2)
        #expect(am == Data(adbHex: "7b3b6e2911564f3bf77256c6197956944ed98a2cc066a7a73596f8c1bcaeaa9f"))
        #expect(bm == Data(adbHex: "f78f1972c4efeeab4e5de18e86b4a34cc2029570ae79888c4607be2d2bae749a"))
        #expect(a.processMessage(bm) == key)
        #expect(b.processMessage(am) == key)
    }

    @Test func spakeAgainstTheAndroidAppsJava() {
        let password = Data("482915".utf8) + Data(adbHex: AdbVectors.material)
        var a = Spake2(role: .alice, myName: AdbPairing.clientName, theirName: AdbPairing.serverName)
        var b = Spake2(role: .bob, myName: AdbPairing.serverName, theirName: AdbPairing.clientName)
        #expect(a.generateMessage(password: password, random64: Data(adbHex: AdbVectors.aliceRandom)) == Data(adbHex: AdbVectors.aliceMessage))
        #expect(b.generateMessage(password: password, random64: Data(adbHex: AdbVectors.bobRandom)) == Data(adbHex: AdbVectors.bobMessage))
        #expect(a.processMessage(Data(adbHex: AdbVectors.bobMessage)) == Data(adbHex: AdbVectors.sharedKey))
        #expect(b.processMessage(Data(adbHex: AdbVectors.aliceMessage)) == Data(adbHex: AdbVectors.sharedKey))
    }

    @Test func spakeRandomAndBadInput() {
        #expect(Spake2.BASE.encode() == Data(adbHex: "5866666666666666666666666666666666666666666666666666666666666666"))
        #expect(Spake2.BASE.multiply(Spake2.Scalar.L).isZero)
        #expect(Spake2.M.encode() == Data(adbHex: Spake2.M_HEX))
        #expect(Spake2.N.encode() == Data(adbHex: Spake2.N_HEX))
        var bad = Data(count: 32)
        bad[0] = 2
        #expect(Spake2.Point.decode(bad) == nil)
        var x = Spake2(role: .alice, myName: AdbPairing.clientName, theirName: AdbPairing.serverName)
        var y = Spake2(role: .bob, myName: AdbPairing.serverName, theirName: AdbPairing.clientName)
        let xm = x.generateMessage(password: Data("111111".utf8)), ym = y.generateMessage(password: Data("222222".utf8))
        #expect(x.processMessage(ym) != y.processMessage(xm))
        #expect(x.processMessage(Data(count: 31)) == nil)
        #expect(x.processMessage(bad) == nil)
    }

    @Test func publicKeyAndCheckCodeAsAndroidAndTheTV() throws {
        let key = try #require(AdbPublicKey(pkcs1: publicPart()))
        #expect(key.modulus == Data(Data(adbHex: AdbVectors.modulus).drop { $0 == 0 }))
        #expect(key.base64 == AdbVectors.encodedKey)
        #expect(key.line(name: "visorlink@iPad") == Data(adbHex: AdbVectors.keyLine))
        #expect(key.checkCode == AdbVectors.checkCode)
        #expect(key.checkCode == AdbVectors.tvCheckCode)
        #expect(AdbPublicKey(modulus: Data(count: 256), exponent: Data([1, 0, 1])) == nil)
        #expect(AdbPublicKey.name(model: "Pixel 8 Pro") == "visorlink@Pixel_8_Pro")
        #expect(AdbPublicKey.name(model: "") == "visorlink@phone")
        #expect(AdbPublicKey.name(model: String(repeating: "m", count: 100)).count == 40)
    }

    /// The modulus and exponent out of the PKCS#1 private key, as a PKCS#1 public key.
    private func publicPart() -> Data {
        var whole = DER(Data(base64Encoded: AdbVectors.privatePKCS1, options: .ignoreUnknownCharacters)!)
        var inside = DER(whole.next(0x30)!)
        _ = inside.next(0x02)
        let n = inside.next(0x02)!
        let e = inside.next(0x02)!
        return AdbCertificate.tlv(0x30, AdbCertificate.tlv(0x02, n) + AdbCertificate.tlv(0x02, e))
    }

    /// Java's certificate for the same key: with its serial and its signature ours must be the same bytes.
    @Test func certificateIsJavasByteForByte() throws {
        let java = try #require(Data(base64Encoded: AdbVectors.certificate, options: .ignoreUnknownCharacters))
        var outer = DER(java)
        var cert = DER(outer.next(0x30)!)
        var tbs = DER(cert.next(0x30)!)
        _ = tbs.next(0xa0)
        let serial = tbs.next(0x02)!
        _ = cert.next(0x30)
        let signature = Data(cert.next(0x03)!.dropFirst())
        let key = try #require(AdbPublicKey(pkcs1: publicPart()))
        let ours = AdbCertificate.der(key: key, commonName: "Visor Link", serial: serial) { _ in signature }
        #expect(ours == java)
        #expect(AdbCertificate.serial().count == 9)
    }

    @Test func messages() throws {
        let m = AdbMessage(AdbMessage.open, 7, 0, Data("shell:ls\0".utf8))
        #expect(m.encode() == Data(adbHex: AdbVectors.messageOpen))
        #expect(parse(m.encode()) == m)
        var bad = m.encode()
        bad[20] ^= 1
        #expect(throws: AdbError.self) { try AdbMessage.decodeHeader(Data(bad.prefix(24)), maxData: 1000) }
        #expect(throws: AdbError.self) { try AdbMessage.decodeHeader(Data(m.encode().prefix(24)), maxData: 5) }
        #expect(throws: AdbError.self) { try AdbMessage.decodeHeader(Data(AdbMessage(0x41414141).encode()), maxData: 5) }
    }

    @Test func thePlainPartBeforeTLS() throws {
        let stls = AdbMessage(AdbMessage.startTLS, AdbMessage.stlsVersion).encode()
        #expect(try AdbUpgrade.answer(Data(stls.prefix(10))) == .need(24))
        #expect(try AdbUpgrade.answer(stls + Data([22, 3])) == .ready(used: 24, reply: stls))
        do {
            _ = try AdbUpgrade.answer(AdbMessage(AdbMessage.auth, 1, 0, Data(count: 20)).encode())
            Issue.record("AUTH is not TLS")
        } catch let e as AdbError { #expect(e.kind == .notTLS) }
    }

    @Test func sessionOverTLSRunsCommands() async throws {
        let tv = FakeAdbd(upgraded: true)
        let s = try await AdbSession.open(tv.link, upgraded: true)
        #expect(s.banner.contains("FakeTV"))
        #expect(s.features.contains("cmd"))
        #expect(tv.link.written.isEmpty, "the CNXN went out below TLS already")
        let got = Collect()
        try await s.shell("echo hello world", idleTimeout: 5) { got.add($0) }
        #expect(got.text == "hello world\r\n")
        await #expect(throws: AdbError.self) { try await s.service("refuse:x", idleTimeout: 5, input: nil) { _ in } }
        try await s.shell("echo again", idleTimeout: 5) { got.add($0) }
        #expect(got.text.hasSuffix("again\r\n"))
        await s.close()
        await #expect(throws: AdbError.self) { try await s.shell("echo x", idleTimeout: 1) { _ in } }
    }

    @Test func oldStyleAuthOverPlainTCP() async throws {
        let tv = FakeAdbd(auth: true)
        let auth = AdbAuth(publicKeyLine: Data("KEY me\0".utf8)) { _ in Data(count: 256) }
        let s = try await AdbSession.open(tv.link, upgraded: false, auth: auth)
        #expect(!s.isTLS)
        #expect(tv.authRounds == 2)
        #expect(tv.authKey == Data("KEY me\0".utf8))
    }

    @Test func stopEndsACommandThatDoesNot() async throws {
        let tv = FakeAdbd()
        let s = try await AdbSession.open(tv.link, upgraded: false)
        let got = Collect()
        let run = Task { try await s.shell("forever", idleTimeout: 5) { got.add($0) } }
        while got.text.count < 30 { await Task.yield() }
        await s.stopCurrent()
        try await run.value
        #expect(await !s.isClosed)
    }

    @Test func installSendsTheExactBytes() async throws {
        for (features, name) in [("shell_v2,cmd", "exec:cmd package install -r -S 200000"), ("shell_v2", "exec:pm install -r -S 200000")] {
            let tv = FakeAdbd(features: features)
            let s = try await AdbSession.open(tv.link, upgraded: false)
            let apk = Data((0..<200_000).map { UInt8(truncatingIfNeeded: $0 &* 31 &+ 7) })
            let at = Cursor(apk), got = Collect()
            try await s.install(size: apk.count, next: { at.next($0) }, idleTimeout: 5) { got.add($0) }
            #expect(tv.service == name)
            #expect(tv.installed == apk)
            #expect(got.text.hasPrefix("Success"))
        }
    }

    private final class Cursor: @unchecked Sendable {
        private var rest: Data
        init(_ d: Data) { rest = d }
        func next(_ count: Int) -> Data {
            let out = Data(rest.prefix(count))
            rest = Data(rest.dropFirst(count))
            return out
        }
    }

    // MARK: - Pairing

    /// Not real encryption: it only shows that the packets, the counters and the checks are right. The real AES-GCM
    /// against Java's bytes runs on the Mac.
    static let toy = AdbGCM(
        seal: { key, nonce, plain in plain + AdbHash.sha256(key + nonce + plain).prefix(16) },
        open: { key, nonce, sealed in
            let plain = Data(sealed.dropLast(16))
            return AdbHash.sha256(key + nonce + plain).prefix(16) == sealed.suffix(16) ? plain : nil
        })

    /// The TV side of pairing: Bob, answering on a FakeLink.
    private final class PairingTV: @unchecked Sendable {
        let link = FakeLink()
        var got: Data?
        private var bob = Spake2(role: .bob, myName: AdbPairing.serverName, theirName: AdbPairing.clientName)
        private var seal: AdbPairing.Seal?

        init(code: String, material: Data) {
            let mine = bob.generateMessage(password: Data(code.utf8) + material)
            link.send(AdbPairing.packet(AdbPairing.typeSpake, mine))
            link.answer = { [unowned self] data, link in
                let body = Data(data.dropFirst(6))
                if data[data.startIndex + 1] == 0 {
                    seal = AdbPairing.Seal(spakeKey: bob.processMessage(body)!, gcm: AdbTests.toy)
                } else if let plain = seal!.decrypt(body) {
                    got = plain
                    let answer = Data([1]) + Data(count: AdbPairing.peerInfoSize - 1)
                    link.send(AdbPairing.packet(AdbPairing.typePeerInfo, try! seal!.encrypt(answer)))
                } else {
                    link.close()   // adbd closes the socket
                }
            }
        }
    }

    @Test func pairingPackets() async throws {
        let material = Data((0..<64).map { UInt8($0) }), line = Data("KEY visorlink@iPad\0".utf8)
        let tv = PairingTV(code: "482915", material: material)
        let answer = try await AdbPairing.pair(tv.link, code: "482915", keyMaterial: material, publicKeyLine: line, gcm: Self.toy)
        #expect(answer.count == 8192 && answer.first == 1)
        #expect(tv.got?.count == 8192)
        #expect(tv.got?.prefix(1 + line.count) == Data([0]) + line)
        let other = PairingTV(code: "000000", material: material)
        do {
            try await AdbPairing.pair(other.link, code: "111111", keyMaterial: material, publicKeyLine: line, gcm: Self.toy)
            Issue.record("a wrong code paired")
        } catch let e as AdbError {
            #expect(e.kind == .wrongCode)
            #expect(!e.words.contains("111111"))
        }
        await #expect(throws: AdbError.self) { try await AdbPairing.pair(FakeLink(), code: "123456", keyMaterial: Data(count: 10), publicKeyLine: line, gcm: Self.toy) }
    }

    #if canImport(CryptoKit)
    /// A whole exchange where the TV's bytes are Java's: SPAKE2, HKDF and AES-GCM.
    @Test func pairingWithJavasTVBytes() async throws {
        let link = FakeLink()
        link.send(AdbPairing.packet(0, Data(adbHex: AdbVectors.bobMessage)))
        link.send(AdbPairing.packet(1, try #require(Data(base64Encoded: AdbVectors.bobSealed, options: .ignoreUnknownCharacters))))
        let answer = try await AdbPairing.pair(link, code: "482915", keyMaterial: Data(adbHex: AdbVectors.material),
                                               publicKeyLine: Data(adbHex: AdbVectors.keyLine), gcm: .apple,
                                               random64: Data(adbHex: AdbVectors.aliceRandom))
        #expect(answer.prefix(13) == Data([1]) + Data("tv-guid-1234".utf8))
        // two packets went out: the message, then the sealed peer info, both as Java's Alice made them
        #expect(link.written.prefix(38) == AdbPairing.packet(0, Data(adbHex: AdbVectors.aliceMessage)))
        #expect(AdbHash.sha256(Data(link.written.dropFirst(44))) == Data(adbHex: AdbVectors.aliceSealedSHA256))
    }
    #endif
}
