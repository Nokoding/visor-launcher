import Foundation
#if canImport(Darwin)
import Darwin
#else
import Glibc
#endif

/// A web server for exactly one file, for the TV's player. GET and HEAD, one byte range or a suffix range, several
/// connections at once, only for the TV's address, behind a random 128 bit path. No listing and no other path.
///
/// Plain POSIX sockets like `Wire`: a proxy in the Wi-Fi settings has no say in this. It logs nothing.
public final class FileServer: @unchecked Sendable {
    public static let idle: Double = 60 * 60
    static let atOnce = 8, mostHead = 8192, block = 64 << 10, coverBlock: Int64 = 256 << 10

    public let size: Int64
    public let type: String
    /// "/4f9c.../film.mp4"
    public let path: String
    /// The one address that gets answers.
    public let only: String
    public private(set) var port = 0

    private let file: Int32
    private let idleAfter: Double
    private let onIdle: @Sendable () -> Void
    private let lock = NSCondition()
    /// Oldest first.
    private var open: [Int32] = []
    private var listener: Int32 = -1
    private var stopped = false, accepting = false, again = false
    private var used = FileServer.now()
    private var covered: Set<Int64> = []
    private var asked = 0

    /// Nil when the file cannot be read or no port could be opened.
    public init?(file url: URL, name: String, type: String, only: String, port wanted: Int = 0, idle: Double = FileServer.idle,
                 onIdle: @escaping @Sendable () -> Void = {}) {
        let fd = url.withUnsafeFileSystemRepresentation { p in p.map { systemOpen($0) } ?? -1 }
        guard fd >= 0 else { return nil }
        let end = lseek(fd, 0, SEEK_END)
        guard end > 0 else { _ = close(fd); return nil }
        file = fd
        size = Int64(end)
        self.type = type
        self.only = only
        idleAfter = idle
        self.onIdle = onIdle
        var random = SystemRandomNumberGenerator()
        let secret = (0..<2).map { _ in String(format: "%016llx", random.next() as UInt64) }.joined()
        path = "/\(secret)/\(name)"
        guard let (l, p) = Self.listen(wanted) else { _ = close(fd); return nil }
        listener = l
        port = p
        accepting = true
        let t = Thread { self.accept() }
        t.name = "play-server"
        t.start()
    }

    deinit { _ = close(file) }

    /// `local` is this device's address on the connection to the TV.
    public func url(local: String) -> String { "http://\(local):\(port)\(path)" }

    public var isStopped: Bool { lock.withLock { stopped } }
    /// Requests for the file so far.
    public var requests: Int { lock.withLock { asked } }
    /// How many bytes of the file went out at least once, by blocks. Never more than `size`.
    public var delivered: Int64 { lock.withLock { min(size, Int64(covered.count) * Self.coverBlock) } }

    /// Ends for good. Waits a moment until the port is free again.
    public func stop() {
        lock.lock()
        defer { lock.unlock() }
        stopped = true
        for fd in open { _ = shutdown(fd, Int32(SHUT_RDWR)) }
        let end = Date().addingTimeInterval(2)
        while accepting, lock.wait(until: end) {}
    }

    /// iOS may take the listening socket away while the app sleeps. Opens it again, same port and path.
    /// Connections that still live go on.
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
                bind(fd, p, size) == 0 && systemListen(fd, Int32(atOnce)) == 0 && getsockname(fd, p, &size) == 0
            }
        }
        guard ok else { _ = close(fd); return nil }
        // accept must never block: a caller may hang up between poll and accept
        _ = fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) | O_NONBLOCK)
        return (fd, Int(UInt16(bigEndian: a.sin_port)))
    }

    /// One thread: takes callers, watches the idle time and owns the listening socket.
    private func accept() {
        var fd = lock.withLock { listener }
        defer {
            if fd >= 0 { _ = close(fd) }
            lock.lock()
            listener = -1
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
            let c = withUnsafeMutablePointer(to: &from) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { systemAccept(fd, $0, &length) } }
            if c < 0 {
                if errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR && errno != ECONNABORTED { lock.withLock { again = true } }
                continue
            }
            guard Wire.text(from.sin_addr) == only else { _ = close(c); continue }
            // Darwin hands the listener's flags to the caller's socket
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
                // a player that jumps leaves old connections behind: the oldest one goes
                if open.count >= Self.atOnce { _ = shutdown(open.removeFirst(), Int32(SHUT_RDWR)) }
                open.append(c)
            }
            let t = Thread {
                self.serve(c)
                self.lock.withLock {
                    self.open.removeAll { $0 == c }
                    // closed under the lock, so stop() never touches a number that belongs to something else by then
                    _ = close(c)
                }
            }
            t.name = "play-connection"
            t.start()
        }
    }

    private func serve(_ c: Int32) {
        var waiting: [UInt8] = []
        var block = [UInt8](repeating: 0, count: Self.block)
        while !isStopped {
            guard let head = Self.head(c, &waiting) else { return }
            let lines = head.components(separatedBy: "\r\n")
            let first = lines[0].split(separator: " ", omittingEmptySubsequences: false)
            guard first.count == 3, first[2].hasPrefix("HTTP/1.") else {
                _ = reply(c, "400 Bad Request", "Content-Length: 0\r\n", keep: false)
                return
            }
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
            let get = first[0] == "GET"
            guard get || first[0] == "HEAD" else {
                _ = reply(c, "405 Method Not Allowed", "Allow: GET, HEAD\r\nContent-Length: 0\r\n", keep: false)
                return
            }
            guard first[1] == path else {
                _ = reply(c, "404 Not Found", "Content-Length: 0\r\n", keep: false)
                return
            }
            lock.withLock { used = Self.now(); asked += 1 }
            guard let r = Self.range(range, size: size) else {
                guard reply(c, "416 Range Not Satisfiable", "Content-Range: bytes */\(size)\r\nContent-Length: 0\r\n", keep: keep), keep else { return }
                continue
            }
            var headers = "Content-Type: \(type)\r\nAccept-Ranges: bytes\r\n"
            if r.part { headers += "Content-Range: bytes \(r.from)-\(r.to)/\(size)\r\n" }
            headers += "Content-Length: \(r.to - r.from + 1)\r\n"
            guard reply(c, r.part ? "206 Partial Content" : "200 OK", headers, keep: keep) else { return }
            if get {
                var at = r.from
                while at <= r.to {
                    if isStopped { return }
                    let want = Int(min(Int64(Self.block), r.to - at + 1))
                    let n = block.withUnsafeMutableBytes { pread(file, $0.baseAddress, want, off_t(at)) }
                    // the file got shorter: the player sees a cut connection, never wrong bytes
                    guard n > 0, Wire.write(c, Data(block[0..<n])) else { return }
                    lock.withLock {
                        used = Self.now()
                        // a block counts once its last byte went out
                        var b = at / Self.coverBlock
                        while b * Self.coverBlock < at + Int64(n) {
                            if at + Int64(n) >= min(size, (b + 1) * Self.coverBlock) { covered.insert(b) }
                            b += 1
                        }
                    }
                    at += Int64(n)
                }
            }
            if !keep { return }
        }
    }

    /// The request up to the blank line. Nil at the end of the connection or when it is too long.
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

    private func reply(_ c: Int32, _ status: String, _ headers: String, keep: Bool) -> Bool {
        Wire.write(c, Data("HTTP/1.1 \(status)\r\n\(headers)Cache-Control: no-store\r\nConnection: \(keep ? "keep-alive" : "close")\r\n\r\n".utf8))
    }

    /// Nil when the range is past the end. One that cannot be read is ignored: the whole file.
    static func range(_ header: String?, size: Int64) -> (from: Int64, to: Int64, part: Bool)? {
        let whole = (from: Int64(0), to: size - 1, part: false)
        guard let header, header.hasPrefix("bytes=") else { return whole }
        let parts = header.dropFirst(6).split(separator: "-", omittingEmptySubsequences: false)
        func number(_ s: Substring) -> Int64? { (1...18).contains(s.utf8.count) && s.isDigits ? Int64(s) : nil }
        guard parts.count == 2 else { return whole }
        if parts[0].isEmpty {
            guard let n = number(parts[1]) else { return whole }
            return n == 0 || size == 0 ? nil : (max(0, size - n), size - 1, true)
        }
        guard let from = number(parts[0]) else { return whole }
        let to: Int64
        if parts[1].isEmpty { to = .max } else {
            guard let n = number(parts[1]) else { return whole }
            to = n
        }
        if to < from { return whole }
        if from >= size { return nil }
        return (from, min(to, size - 1), true)
    }
}

/// The names `FileServer` uses for its own things are taken from the system here.
private func systemOpen(_ p: UnsafePointer<CChar>) -> Int32 { open(p, O_RDONLY) }
private func systemListen(_ fd: Int32, _ n: Int32) -> Int32 { listen(fd, n) }
private func systemAccept(_ fd: Int32, _ a: UnsafeMutablePointer<sockaddr>, _ l: UnsafeMutablePointer<socklen_t>) -> Int32 { accept(fd, a, l) }

/// The one file that is being offered, and its server. The server is made when the address of the TV is known: on the
/// connection that tells the TV where to look.
public final class PlayShare: @unchecked Sendable {
    public let file: URL
    public let name: String
    public let type: String
    private let onIdle: @Sendable () -> Void
    private let lock = NSLock()
    private var server: FileServer?
    private var ended = false

    public init(file: URL, name: String, type: String, onIdle: @escaping @Sendable () -> Void = {}) {
        self.file = file
        self.name = name
        self.type = type
        self.onIdle = onIdle
    }

    /// The address for the TV. Both ends come from the socket that is about to send it. Nil when nothing can be served.
    public func url(local: String, tv: String) -> String? {
        lock.withLock {
            guard !ended else { return nil }
            if server == nil || server?.isStopped == true || server?.only != tv {
                // the TV moved: a new server for its new address
                server?.stop()
                server = FileServer(file: file, name: name, type: type, only: tv, onIdle: onIdle)
            }
            return server?.url(local: local)
        }
    }

    /// The running server, nil before the first send and after `stop`.
    public var serving: FileServer? { lock.withLock { server?.isStopped == false ? server : nil } }

    public func reopen() { serving?.reopen() }

    public func stop() {
        lock.withLock {
            ended = true
            server?.stop()
            server = nil
        }
    }
}
