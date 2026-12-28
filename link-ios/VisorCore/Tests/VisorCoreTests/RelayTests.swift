import Foundation
import Testing
@testable import VisorCore
#if canImport(Darwin)
import Darwin
#else
import Glibc
#endif

/// A TV on the loopback address that says what it is told to, byte for byte.
final class DeafTV: @unchecked Sendable {
    let port: Int
    private let fd: Int32
    private let lock = NSLock()
    private var open: [Int32] = []
    private var over = false

    /// `talk` gets the socket of each connection. Afterwards it stays open until `close`, unless `hangUp`.
    init(hangUp: Bool = false, talk: @escaping @Sendable (Int32) -> Void = { _ in }) throws {
        #if canImport(Darwin)
        fd = socket(AF_INET, SOCK_STREAM, 0)
        #else
        fd = socket(AF_INET, Int32(SOCK_STREAM.rawValue), 0)
        #endif
        var a = sockaddr_in()
        a.sin_family = sa_family_t(AF_INET)
        a.sin_addr.s_addr = in_addr_t(0x7f00_0001).bigEndian
        var n = socklen_t(MemoryLayout<sockaddr_in>.size)
        let l = fd
        let ok = withUnsafeMutablePointer(to: &a) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(l, $0, n) == 0 && listen(l, 5) == 0 && getsockname(l, $0, &n) == 0 } }
        try #require(ok)
        port = Int(UInt16(bigEndian: a.sin_port))
        Thread {
            while true {
                let c = accept(l, nil, nil)
                guard c >= 0 else { return }
                if self.lock.withLock({ self.open.append(c); return self.over }) { return }
                Thread {
                    talk(c)
                    if hangUp { shutdown(c, Int32(SHUT_RDWR)) }
                }.start()
            }
        }.start()
    }

    func close() {
        lock.withLock { over = true; for c in open { shutdown(c, Int32(SHUT_RDWR)) } }
        shutdown(fd, Int32(SHUT_RDWR))
    }

    static func take(_ c: Int32, _ count: Int) -> Data? {
        var out = Data()
        while out.count < count {
            var b = [UInt8](repeating: 0, count: count - out.count)
            let n = recv(c, &b, b.count, 0)
            guard n > 0 else { return nil }
            out += b[0..<n]
        }
        return out
    }
}

private func client(_ port: Int) throws -> Int32 {
    try #require(Wire.dial(TVAddress(loopback: port), within: 2, stop: Wire.Stop()))
}

private func relay(_ port: Int, upgrade: Bool, within: Double = 3) throws -> AdbRelay {
    try AdbRelay.open(TVAddress(loopback: port), upgrade: upgrade, within: within, stop: Wire.Stop())
}

private let stls = AdbMessage(AdbMessage.startTLS, AdbMessage.stlsVersion).encode()

@Suite struct LimitedTests {
    @Test func workThatEnds() async throws {
        #expect(try await Limited.run(5, late: .closed) { 7 } == 7)
        await #expect(throws: AdbError("no", .tls)) { try await Limited.run(5, late: .closed) { throw AdbError("no", .tls) } }
        #expect(try await Limited.blocking(5, late: .closed) { 8 } == 8)
    }

    @Test(.timeLimit(.minutes(1))) func workThatNeverEndsIsLeftBehind() async {
        let start = ContinuousClock.now
        // a continuation nobody resumes, as from a framework that never calls back
        await #expect(throws: AdbError("late", .timeout)) {
            try await Limited.run(0.2, late: AdbError("late", .timeout)) { () async throws -> Int in
                await withUnsafeContinuation { (_: UnsafeContinuation<Int, Never>) in }
            }
        }
        #expect(ContinuousClock.now - start < .seconds(5))
    }

    @Test(.timeLimit(.minutes(1))) func stopIsAtOnce() async {
        let quit = Once<Bool>(), dropped = Once<Int>()
        let job = Task {
            try await Limited.blocking(60, late: .closed, quit: { quit.finish(.success(true)) }, drop: { dropped.finish(.success($0)) }) { () -> Int in
                Thread.sleep(forTimeInterval: 1.5)
                return 3
            }
        }
        try? await Task.sleep(for: .milliseconds(100))
        let start = ContinuousClock.now
        job.cancel()
        await #expect(throws: AdbError.stopped) { try await job.value }
        #expect(ContinuousClock.now - start < .seconds(1))
        #expect(quit.isOver)
        #expect(try! await dropped.value() == 3, "what came too late is handed back to be let go")
        // cancelled before it began
        let late = Task { () async throws -> Int in
            withUnsafeCurrentTask { $0?.cancel() }
            return try await Limited.run(60, late: .closed) { try await Task.sleep(for: .seconds(60)); return 1 }
        }
        await #expect(throws: AdbError.stopped) { try await late.value }
    }
}

@Suite struct RelayTests {
    @Test(.timeLimit(.minutes(1))) func passesBothWays() throws {
        let tv = try DeafTV { c in
            guard let hello = DeafTV.take(c, AdbMessage.hello.encode().count), hello == AdbMessage.hello.encode() else { return }
            // in two pieces, and nothing of it may reach the other side
            _ = Wire.write(c, Data(stls.prefix(10)))
            Thread.sleep(forTimeInterval: 0.1)
            _ = Wire.write(c, Data(stls.dropFirst(10)))
            guard DeafTV.take(c, stls.count) == stls, let said = DeafTV.take(c, 5) else { return }
            _ = Wire.write(c, Data(said.reversed()))
        }
        defer { tv.close() }
        let r = try relay(tv.port, upgrade: true)
        #expect(!r.taken)
        let c = try client(r.port)
        #expect(Wire.write(c, Data([1, 2, 3, 4, 5])))
        #expect(DeafTV.take(c, 5) == Data([5, 4, 3, 2, 1]))
        #expect(r.taken)
        r.close()
        r.close()
        #expect(DeafTV.take(c, 1) == nil, "closing the relay ends the one who waits")
        close(c)
    }

    @Test(.timeLimit(.minutes(1))) func theOldPlainWay() throws {
        let tv = try DeafTV { c in _ = Wire.write(c, AdbMessage(AdbMessage.auth, AdbMessage.authToken, 0, Data(count: 20)).encode()) }
        defer { tv.close() }
        do { _ = try relay(tv.port, upgrade: true); Issue.record("it took it") } catch { #expect((error as? AdbError)?.kind == .notTLS) }
    }

    @Test(.timeLimit(.minutes(1))) func silentHalfAndClosing() throws {
        func kind(_ tv: DeafTV, _ within: Double) -> AdbError.Kind? {
            defer { tv.close() }
            do { _ = try relay(tv.port, upgrade: true, within: within); return nil } catch { return (error as? AdbError)?.kind }
        }
        #expect(kind(try DeafTV(), 0.4) == .timeout)
        #expect(kind(try DeafTV { _ = Wire.write($0, Data(stls.prefix(7))) }, 0.4) == .timeout)
        #expect(kind(try DeafTV(hangUp: true) { _ = DeafTV.take($0, 24) }, 5) == .closed)
        #expect(kind(try DeafTV(hangUp: true) { _ = Wire.write($0, Data(stls.prefix(7))); _ = DeafTV.take($0, 24) }, 5) == .closed)
        // nobody listens there any more
        let gone = try DeafTV()
        gone.close()
        Thread.sleep(forTimeInterval: 0.1)
        do { _ = try relay(gone.port, upgrade: false, within: 2) } catch { #expect((error as? AdbError)?.kind == .unreachable) }
    }

    /// The TV closes, as adbd does after a wrong code: the one who waits hears it.
    @Test(.timeLimit(.minutes(1))) func theTVHangsUp() throws {
        let tv = try DeafTV(hangUp: true) { _ = DeafTV.take($0, 3) }
        defer { tv.close() }
        let r = try relay(tv.port, upgrade: false)
        defer { r.close() }
        let c = try client(r.port)
        defer { close(c) }
        #expect(Wire.write(c, Data([1, 2, 3])))
        #expect(DeafTV.take(c, 1) == nil)
    }

    @Test(.timeLimit(.minutes(1))) func stoppedWhileTheTVIsSilent() async throws {
        let tv = try DeafTV()
        defer { tv.close() }
        let stop = Wire.Stop()
        let job = Task {
            try await Limited.blocking(60, late: .closed, quit: { stop.now() }, drop: { $0.close() }) {
                try AdbRelay.open(TVAddress(loopback: tv.port), upgrade: true, within: 50, stop: stop)
            }
        }
        try await Task.sleep(for: .milliseconds(200))
        job.cancel()
        await #expect(throws: AdbError.stopped) { _ = try await job.value }
        // and a new try right after works
        let r = try relay(tv.port, upgrade: false)
        r.close()
    }

    @Test func everyStepHasWords() {
        #expect(AdbStep.allCases.allSatisfy { !$0.words.isEmpty && !$0.words.contains("\u{2014}") })
        #expect(Set(AdbStep.allCases.map(\.code)).count == AdbStep.allCases.count)
    }
}
