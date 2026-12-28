import Foundation
#if canImport(Darwin)
import Darwin
#else
import Glibc
#endif

/// The way to the TV for ADB: a plain socket, as for everything else this app says to the TV, and an address on this
/// device itself that passes everything on in both directions. TLS talks to that address.
///
/// Why: TLS 1.3 with the key export that pairing needs comes only with Network.framework. That takes the proxy of the
/// Wi-Fi settings when it likes. "Prefer no proxies" is only a wish (Apple's own header says so), and a proxy on the
/// internet cannot reach a TV at home. A connection inside this device has no proxy and no Local Network question.
/// It sees only what TLS has locked already.
public final class AdbRelay: @unchecked Sendable {
    /// Where TLS connects to, on 127.0.0.1.
    public let port: Int
    private let listener: Int32, tv: Int32
    private let lock = NSLock()
    private var client: Int32 = -1
    private var shut = false, came = false
    /// The threads that still use the sockets. The last one closes them.
    private var users = 1

    /// Somebody connected to the address.
    var taken: Bool { lock.withLock { came } }
    var isClosed: Bool { lock.withLock { shut } }

    /// Blocking. With `upgrade` the plain start of a Wireless debugging connection is done here: CNXN, STLS, STLS.
    /// Throws `.notTLS` when the TV answers the old plain way.
    static func open(_ address: TVAddress, upgrade: Bool, within: Double, stop: Wire.Stop) throws -> AdbRelay {
        let fd: Int32
        switch Wire.reach(address, within: within, stop: stop) {
        case .success(let f): fd = f
        case .failure(.stopped): throw AdbError.stopped
        case .failure(.noRoute): throw AdbError("Local Network is off for Visor Link, or this device is not on the TV's Wi-Fi.", .blocked)
        case .failure(.refused): throw AdbError("Nothing answers on that port.", .unreachable)
        case .failure(.silent): throw AdbError("No answer. Check the address and the port.", .unreachable)
        }
        guard stop.hold(fd) else { stop.done(fd); throw AdbError.stopped }
        do {
            if upgrade { try hello(fd, within: within) }
            let relay = try AdbRelay(tv: fd)
            stop.letGo()
            return relay
        } catch {
            stop.done(fd)
            throw stop.isStopped ? AdbError.stopped : error
        }
    }

    private static func hello(_ fd: Int32, within: Double) throws {
        Wire.wait(fd, within)
        defer { Wire.wait(fd, 0) }
        guard Wire.write(fd, AdbMessage.hello.encode()) else { throw AdbError.closed }
        var got = Data(), need = AdbMessage.header
        while true {
            while got.count < need {
                var part = [UInt8](repeating: 0, count: need - got.count)
                let n = recv(fd, &part, part.count, 0)
                if n < 0 && errno == EINTR { continue }
                if n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK) { throw AdbError("The TV stopped answering.", .timeout) }
                guard n > 0 else { throw AdbError.closed }
                got += part[0..<n]
            }
            switch try AdbUpgrade.answer(got) {
            case .need(let more):
                guard more > need else { throw AdbError("Not an adb packet.") }
                need = more
            case .ready(_, let reply):
                guard Wire.write(fd, reply) else { throw AdbError.closed }
                return
            }
        }
    }

    private init(tv: Int32) throws {
        #if canImport(Darwin)
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        #else
        let fd = socket(AF_INET, Int32(SOCK_STREAM.rawValue), 0)
        #endif
        guard fd >= 0 else { throw AdbError("This device could not open a connection.") }
        var here = sockaddr_in()
        here.sin_family = sa_family_t(AF_INET)
        here.sin_addr.s_addr = in_addr_t(0x7f00_0001).bigEndian
        var size = socklen_t(MemoryLayout<sockaddr_in>.size)
        let ok = withUnsafeMutablePointer(to: &here) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(fd, $0, size) == 0 && listenOn(fd) == 0 && getsockname(fd, $0, &size) == 0 }
        }
        guard ok else {
            _ = systemClose(fd)
            throw AdbError("This device could not open a connection.")
        }
        listener = fd
        self.tv = tv
        port = Int(UInt16(bigEndian: here.sin_port))
        // the thread holds this object until everything is over, `close` ends it
        let t = Thread { self.serve() }
        t.name = "adb-relay"
        t.start()
    }

    /// Safe from anywhere, any number of times.
    public func close() {
        lock.withLock {
            guard !shut else { return }
            shut = true
            shutdown(tv, Int32(SHUT_RDWR))
            if client >= 0 { shutdown(client, Int32(SHUT_RDWR)) }
        }
    }

    private func leave() {
        lock.withLock {
            users -= 1
            guard users == 0 else { return }
            shut = true
            _ = systemClose(tv)
            if client >= 0 { _ = systemClose(client) }
            client = -1
        }
    }

    private func serve() {
        defer { leave() }
        guard let c = waitForClient() else { return }
        lock.withLock { users += 1 }
        let up = Thread {
            self.pass(from: c, to: self.tv)
            self.leave()
        }
        up.name = "adb-relay-up"
        up.start()
        pass(from: tv, to: c)
    }

    private func waitForClient() -> Int32? {
        defer { _ = systemClose(listener) }
        while !isClosed {
            var p = pollfd(fd: listener, events: Int16(POLLIN), revents: 0)
            guard poll(&p, 1, 100) == 1 else { continue }
            let c = accept(listener, nil, nil)
            guard c >= 0 else { continue }
            var one: Int32 = 1
            #if canImport(Darwin)
            setsockopt(c, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
            #endif
            setsockopt(c, Int32(IPPROTO_TCP), TCP_NODELAY, &one, socklen_t(MemoryLayout<Int32>.size))
            let kept = lock.withLock { () -> Bool in
                if shut { return false }
                client = c
                came = true
                return true
            }
            if kept { return c }
            _ = systemClose(c)
        }
        return nil
    }

    /// Until this side says goodbye, which is passed on, or either side breaks, which ends both.
    private func pass(from: Int32, to: Int32) {
        var buffer = [UInt8](repeating: 0, count: 64 << 10)
        while true {
            let n = recv(from, &buffer, buffer.count, 0)
            if n < 0 && errno == EINTR { continue }
            if n == 0 {
                shutdown(to, Int32(SHUT_WR))
                return
            }
            guard n > 0, Wire.write(to, Data(buffer[0..<n])) else { return close() }
        }
    }
}

private func listenOn(_ fd: Int32) -> Int32 { listen(fd, 1) }
/// `close` inside the class means its own.
private func systemClose(_ fd: Int32) -> Int32 { close(fd) }
