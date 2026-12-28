import Foundation
#if canImport(Darwin)
import Darwin
#else
import Glibc
#endif

/// The relay's side toward the TV: many names under one random path, GET and HEAD, only for the TV's address. It works like
/// FileServer, which serves one file. Plain sockets like Wire, so no proxy has a say. It logs nothing.
public final class WebServer: @unchecked Sendable {
    public static let idle: Double = 60 * 60
    static let atOnce = 8, mostHead = 8192

    /// The one address that gets answers.
    public let only: String
    public private(set) var port = 0
    /// "/4f9c.../0.m3u8"
    public let path: String
    private let root: String
    private let relay: WebRelay
    private let idleAfter: Double
    private let onIdle: @Sendable () -> Void
    private let lock = NSCondition()
    /// Oldest first.
    private var open: [Int32] = []
    private var stopped = false, accepting = false, again = false
    private var used = WebServer.now()
    private var out: Int64 = 0
    private var asked = 0

    /// Nil when no port could be opened.
    public init?(relay: WebRelay, only: String, port wanted: Int = 0, idle: Double = WebServer.idle, onIdle: @escaping @Sendable () -> Void = {}) {
        self.relay = relay
        self.only = only
        idleAfter = idle
        self.onIdle = onIdle
        var random = SystemRandomNumberGenerator()
        let secret = (0..<2).map { _ in String(format: "%016llx", random.next() as UInt64) }.joined()
        root = "/\(secret)/"
        path = root + relay.entry
        guard let (l, p) = Self.listen(wanted) else { return nil }
        port = p
        accepting = true
        let t = Thread { self.accept(l) }
        t.name = "web-server"
        t.start()
    }

    /// `local` is this device's address on the connection to the TV.
    public func url(local: String) -> String { "http://\(local):\(port)\(path)" }

    public var isStopped: Bool { lock.withLock { stopped } }
    public var requests: Int { lock.withLock { asked } }
    /// Bytes that went to the TV.
    public var sent: Int64 { lock.withLock { out } }

    public func stop() {
        lock.lock()
        defer { lock.unlock() }
        stopped = true
        for fd in open { _ = shutdown(fd, Int32(SHUT_RDWR)) }
        let end = Date().addingTimeInterval(2)
        while accepting, lock.wait(until: end) {}
    }

    /// iOS may take the listening socket away while the app sleeps. Opens it again, same port and path.
    public func reopen() { lock.withLock { again = true } }

    private static func now() -> Double { Double(DispatchTime.now().uptimeNanoseconds) / 1e9 }

    private static func listen(_ port: Int) -> (Int32, Int)? {
        #if canImport(Darwin)
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        #else
        let fd = socket(AF_INET, Int32(SOCK_STREAM.rawValue), 0)
        #endif
        guard fd >= 0 else { return nil }
        var one: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_REUSEADDR, &one, socklen_t(MemoryLayout<Int32>.size))
        var a = sockaddr_in()
        a.sin_family = sa_family_t(AF_INET)
        a.sin_port = UInt16(port).bigEndian
        var size = socklen_t(MemoryLayout<sockaddr_in>.size)
        let ok = withUnsafeMutablePointer(to: &a) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { p in
                bind(fd, p, size) == 0 && webListen(fd, Int32(atOnce)) == 0 && getsockname(fd, p, &size) == 0
            }
        }
        guard ok else { _ = close(fd); return nil }
        _ = fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) | O_NONBLOCK)
        return (fd, Int(UInt16(bigEndian: a.sin_port)))
    }

    private func accept(_ first: Int32) {
        var fd = first
        defer {
            if fd >= 0 { _ = close(fd) }
            lock.lock()
            accepting = false
            lock.broadcast()
            lock.unlock()
        }
        while true {
            let (stop, renew, rest) = lock.withLock {
                let r = again
                again = false
                return (stopped, r, Self.now() - used)
            }
            if stop { return }
            if rest >= idleAfter {
                lock.withLock {
                    stopped = true
                    for c in open { _ = shutdown(c, Int32(SHUT_RDWR)) }
                }
                onIdle()
                return
            }
            if renew || fd < 0 {
                if fd >= 0 { _ = close(fd) }
                fd = Self.listen(port)?.0 ?? -1
                if fd < 0 { Thread.sleep(forTimeInterval: 0.5); continue }
            }
            var p = pollfd(fd: fd, events: Int16(POLLIN), revents: 0)
            guard poll(&p, 1, 100) == 1 else { continue }
            if p.revents & Int16(POLLERR | POLLNVAL | POLLHUP) != 0 {
                lock.withLock { again = true }
                Thread.sleep(forTimeInterval: 0.2)
                continue
            }
            var from = sockaddr_in()
            var length = socklen_t(MemoryLayout<sockaddr_in>.size)
            let c = withUnsafeMutablePointer(to: &from) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { webAccept(fd, $0, &length) } }
            if c < 0 {
                if errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR && errno != ECONNABORTED { lock.withLock { again = true } }
                continue
            }
            guard Wire.text(from.sin_addr) == only else { _ = close(c); continue }
            _ = fcntl(c, F_SETFL, fcntl(c, F_GETFL) & ~O_NONBLOCK)
            var one: Int32 = 1
            #if canImport(Darwin)
            setsockopt(c, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
            #endif
            setsockopt(c, Int32(IPPROTO_TCP), TCP_NODELAY, &one, socklen_t(MemoryLayout<Int32>.size))
            // only reading has a limit: a paused player stops taking data for as long as it likes
            var quiet = timeval()
            quiet.tv_sec = 30
            setsockopt(c, SOL_SOCKET, SO_RCVTIMEO, &quiet, socklen_t(MemoryLayout<timeval>.size))
            lock.withLock {
                if open.count >= Self.atOnce { _ = shutdown(open.removeFirst(), Int32(SHUT_RDWR)) }
                open.append(c)
            }
            let t = Thread {
                self.serve(c)
                self.lock.withLock {
                    self.open.removeAll { $0 == c }
                    _ = close(c)
                }
            }
            t.name = "web-connection"
            t.start()
        }
    }

    private func serve(_ c: Int32) {
        var waiting: [UInt8] = []
        func answer(_ status: String, _ headers: String = "") {
            _ = Wire.write(c, Data("HTTP/1.1 \(status)\r\n\(headers)Content-Length: 0\r\nConnection: close\r\n\r\n".utf8))
        }
        while !isStopped {
            guard let head = Self.head(c, &waiting) else { return }
            let lines = head.components(separatedBy: "\r\n")
            let first = lines[0].split(separator: " ", omittingEmptySubsequences: false)
            guard first.count == 3, first[2].hasPrefix("HTTP/1.") else { return answer("400 Bad Request") }
            var range: String?, connection = "", body = false
            for l in lines.dropFirst() {
                guard let colon = l.firstIndex(of: ":") else { continue }
                let k = l[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
                let v = l[l.index(after: colon)...].trimmingCharacters(in: .whitespaces)
                if k == "range" { range = v }
                else if k == "connection" { connection = v.lowercased() }
                else if (k == "content-length" && v != "0") || k == "transfer-encoding" { body = true }
            }
            let keep = !body && (first[2] == "HTTP/1.1" ? !connection.contains("close") : connection.contains("keep-alive"))
            guard first[0] == "GET" || first[0] == "HEAD" else { return answer("405 Method Not Allowed", "Allow: GET, HEAD\r\n") }
            guard first[1].hasPrefix(root) else { return answer("404 Not Found") }
            lock.withLock { used = Self.now(); asked += 1 }
            let more = relay.serve(String(first[1].dropFirst(root.count)), head: first[0] == "HEAD", range: range,
                                   send: { !isStopped && Wire.write(c, $0) },
                                   sent: { n in lock.withLock { used = Self.now(); out += Int64(n) } })
            if !more || !keep { return }
        }
    }

    private static func head(_ c: Int32, _ waiting: inout [UInt8]) -> String? {
        var buffer = [UInt8](repeating: 0, count: 2048)
        while true {
            if waiting.count >= 4, let gap = (0...(waiting.count - 4)).first(where: { waiting[$0] == 13 && waiting[$0 + 1] == 10 && waiting[$0 + 2] == 13 && waiting[$0 + 3] == 10 }) {
                guard gap <= mostHead else { return nil }
                let head = String(decoding: waiting[0..<gap], as: UTF8.self)
                waiting.removeFirst(gap + 4)
                return head
            }
            guard waiting.count < mostHead else { return nil }
            let n = recv(c, &buffer, buffer.count, 0)
            if n < 0 && errno == EINTR { continue }
            guard n > 0 else { return nil }
            waiting.append(contentsOf: buffer[0..<n])
        }
    }
}

private func webListen(_ fd: Int32, _ n: Int32) -> Int32 { listen(fd, n) }
private func webAccept(_ fd: Int32, _ a: UnsafeMutablePointer<sockaddr>, _ l: UnsafeMutablePointer<socklen_t>) -> Int32 { accept(fd, a, l) }

/// The one web video that is being passed on, and its server, made when the address of the TV is known.
public final class WebShare: @unchecked Sendable {
    public let relay: WebRelay
    private let onIdle: @Sendable () -> Void
    private let lock = NSLock()
    private var server: WebServer?
    private var ended = false

    public init(relay: WebRelay, onIdle: @escaping @Sendable () -> Void = {}) {
        self.relay = relay
        self.onIdle = onIdle
    }

    /// The address for the TV. Both ends come from the socket that is about to send it. Nil when nothing can be served.
    public func url(local: String, tv: String) -> String? {
        lock.withLock {
            guard !ended else { return nil }
            if server == nil || server?.isStopped == true || server?.only != tv {
                server?.stop()
                server = WebServer(relay: relay, only: tv, onIdle: onIdle)
            }
            return server?.url(local: local)
        }
    }

    public var serving: WebServer? { lock.withLock { server?.isStopped == false ? server : nil } }

    public func reopen() { serving?.reopen() }

    public func stop() {
        lock.withLock {
            ended = true
            server?.stop()
            server = nil
        }
    }
}
