import Foundation
#if canImport(Darwin)
import Darwin
#else
import Glibc
#endif

/// One HTTP request to the TV over a plain socket.
///
/// Why not URLSession: it sends everything through the proxy of the Wi-Fi settings, the proxy cannot reach a TV at home, and
/// the switch that should turn that off (connectionProxyDictionary) is reported broken on iOS 26. A socket knows no proxy,
/// so the pairing token never passes one either. Blocking, so call it off the main thread.
public enum Wire {
    public struct Reply: Sendable, Equatable {
        public let status: Int
        public let data: Data
        public init(status: Int, data: Data) { self.status = status; self.data = data }
    }

    public enum Body: Sendable {
        case none, data(Data), file(URL)
        /// Made once the connection stands, from its two ends: this device's address and the TV's. Nil sends nothing.
        case made(@Sendable (_ local: String, _ peer: String) -> Data?)
    }

    /// Stops a request from another thread.
    public final class Stop: @unchecked Sendable {
        private let lock = NSLock()
        private var fd: Int32 = -1
        private var stopped = false
        public init() {}

        public func now() {
            lock.withLock {
                stopped = true
                if fd >= 0 { shutdown(fd, Int32(SHUT_RDWR)) }
            }
        }
        var isStopped: Bool { lock.withLock { stopped } }
        func hold(_ new: Int32) -> Bool { lock.withLock { fd = new; return !stopped } }
        /// The connection belongs to somebody else from now on.
        func letGo() { lock.withLock { fd = -1 } }
        /// Closed under the lock, so `now` never touches a number that belongs to something else by then.
        func done(_ old: Int32) { lock.withLock { fd = -1; _ = close(old) } }
    }

    public static let mostAnswer = 4 << 20
    static let mostHead = 32 << 10

    /// Nil when there was no complete answer.
    public static func send(_ address: TVAddress, _ method: String, _ path: String, headers: [String: String] = [:], body: Body = .none,
                            timeout: Double, connect: Double = 5, most: Int = mostAnswer, stop: Stop = Stop(), progress: ((Double) -> Void)? = nil) -> Reply? {
        guard let fd = dial(address, within: connect, stop: stop) else { return nil }
        defer { stop.done(fd) }
        guard stop.hold(fd) else { return nil }
        wait(fd, timeout)
        var body = body
        if case .made(let make) = body {
            guard let ends = ends(fd), let made = make(ends.local, ends.peer) else { return nil }
            body = .data(made)
        }
        guard let (length, file) = open(body) else { return nil }
        defer { try? file?.close() }
        guard let head = head(address, method, path, headers, length: length, hasBody: { if case .none = body { false } else { true } }()) else { return nil }
        guard write(fd, head) else { return nil }
        // the TV may refuse early and stop reading. Its answer is still worth reading then
        switch body {
        case .none, .made: break
        case .data(let d): _ = write(fd, d)
        case .file:
            var sent = 0
            while sent < length, !stop.isStopped, let part = try? file?.read(upToCount: 64 << 10), !part.isEmpty {
                guard write(fd, part) else { break }
                sent += part.count
                progress?(Double(sent) / Double(length))
            }
        }
        return stop.isStopped ? nil : read(fd, most: most)
    }

    private static func open(_ body: Body) -> (Int, FileHandle?)? {
        switch body {
        case .none, .made: return (0, nil)
        case .data(let d): return (d.count, nil)
        case .file(let url):
            guard let f = try? FileHandle(forReadingFrom: url), let end = try? f.seekToEnd(), (try? f.seek(toOffset: 0)) != nil else { return nil }
            return (Int(end), f)
        }
    }

    /// Nil when a value would break out of its line.
    static func head(_ a: TVAddress, _ method: String, _ path: String, _ headers: [String: String], length: Int, hasBody: Bool) -> Data? {
        var lines = ["\(method) \(path) HTTP/1.1", "Host: \(a.host):\(a.port)", "Connection: close", "Accept: */*"]
        if hasBody || method != "GET" { lines.append("Content-Length: \(length)") }
        for (k, v) in headers.sorted(by: { $0.key < $1.key }) { lines.append("\(k): \(v)") }
        guard path.hasPrefix("/"), !path.contains(" "), lines.allSatisfy({ $0.utf8.allSatisfy { $0 >= 32 && $0 < 127 } }) else { return nil }
        return Data((lines.joined(separator: "\r\n") + "\r\n\r\n").utf8)
    }

    // MARK: - Socket

    /// Asked from the socket itself, never guessed from the names of the network interfaces.
    static func ends(_ fd: Int32) -> (local: String, peer: String)? {
        var mine = sockaddr_in(), theirs = sockaddr_in()
        var a = socklen_t(MemoryLayout<sockaddr_in>.size), b = a
        let one = withUnsafeMutablePointer(to: &mine) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { getsockname(fd, $0, &a) } }
        let two = withUnsafeMutablePointer(to: &theirs) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { getpeername(fd, $0, &b) } }
        return one == 0 && two == 0 ? (text(mine.sin_addr), text(theirs.sin_addr)) : nil
    }

    static func dial(_ a: TVAddress, within: Double, stop: Stop) -> Int32? { try? reach(a, within: within, stop: stop).get() }

    /// Why nobody answered.
    enum Miss: Error { case stopped, noRoute, refused, silent }

    static func reach(_ a: TVAddress, within: Double, stop: Stop) -> Result<Int32, Miss> {
        let end = Date().addingTimeInterval(within)
        var miss = Miss.silent
        repeat {
            guard !stop.isStopped else { return .failure(.stopped) }
            miss = .silent
            for var address in lookup(a) {
                let left = end.timeIntervalSinceNow
                guard left > 0 else { return .failure(miss) }
                switch open(&address, within: left) {
                case .open(let fd): return .success(fd)
                // iOS says "no route" while its question about the local network is still on screen
                case .noRoute: miss = .noRoute
                case .refused: if miss == .silent { miss = .refused }
                case .silent: break
                }
            }
            guard miss == .noRoute else { return .failure(miss) }
            Thread.sleep(forTimeInterval: 0.5)
        } while Date() < end
        return .failure(miss)
    }

    private enum Dialed { case open(Int32), noRoute, refused, silent }

    private static func open(_ address: inout sockaddr_in, within: Double) -> Dialed {
        #if canImport(Darwin)
        let fd = socket(AF_INET, SOCK_STREAM, 0)
        #else
        let fd = socket(AF_INET, Int32(SOCK_STREAM.rawValue), 0)
        #endif
        guard fd >= 0 else { return .silent }
        var one: Int32 = 1
        #if canImport(Darwin)
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &one, socklen_t(MemoryLayout<Int32>.size))
        #endif
        setsockopt(fd, Int32(IPPROTO_TCP), TCP_NODELAY, &one, socklen_t(MemoryLayout<Int32>.size))
        let flags = fcntl(fd, F_GETFL)
        _ = fcntl(fd, F_SETFL, flags | O_NONBLOCK)
        let size = socklen_t(MemoryLayout<sockaddr_in>.size)
        let r = withUnsafePointer(to: &address) { $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { connect(fd, $0, size) } }
        var why = r == 0 ? 0 : errno
        if why == EINPROGRESS {
            var p = pollfd(fd: fd, events: Int16(POLLOUT), revents: 0)
            var n = socklen_t(MemoryLayout<Int32>.size)
            why = ETIMEDOUT
            if poll(&p, 1, Int32(max(1, within * 1000))) == 1 { getsockopt(fd, SOL_SOCKET, SO_ERROR, &why, &n) }
        }
        guard why == 0 else {
            _ = close(fd)
            return why == EHOSTUNREACH || why == ENETUNREACH || why == EPERM ? .noRoute : why == ECONNREFUSED ? .refused : .silent
        }
        _ = fcntl(fd, F_SETFL, flags)
        return .open(fd)
    }

    private static func lookup(_ a: TVAddress) -> [sockaddr_in] {
        var hints = addrinfo()
        hints.ai_family = AF_INET
        #if canImport(Darwin)
        hints.ai_socktype = SOCK_STREAM
        #else
        hints.ai_socktype = Int32(SOCK_STREAM.rawValue)
        #endif
        var list: UnsafeMutablePointer<addrinfo>?
        guard getaddrinfo(a.host, String(a.port), &hints, &list) == 0 else { return [] }
        defer { freeaddrinfo(list) }
        var out: [sockaddr_in] = [], next = list
        while let n = next {
            if let raw = n.pointee.ai_addr {
                let s = raw.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee }
                // a name can point anywhere, the token only goes to a home network. Loopback is for the tests, no public init makes it
                if TVAddress.isPrivate(text(s.sin_addr)) || a.host == "127.0.0.1" { out.append(s) }
            }
            next = n.pointee.ai_next
        }
        return out
    }

    /// "192.168.1.20"
    static func text(_ a: in_addr) -> String {
        withUnsafeBytes(of: a.s_addr) { $0.map { String($0) }.joined(separator: ".") }
    }

    /// The first home network address of a name, for a TV found on the network.
    public static func address(of name: String, port: Int) -> TVAddress? {
        var plain = name
        while plain.hasSuffix(".") { plain.removeLast() }
        guard let a = TVAddress(host: plain, port: port), let first = lookup(a).first else { return nil }
        return TVAddress(host: text(first.sin_addr), port: port)
    }

    static func wait(_ fd: Int32, _ seconds: Double) {
        var t = timeval()
        t.tv_sec = .init(seconds)
        t.tv_usec = .init((seconds - seconds.rounded(.down)) * 1_000_000)
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &t, socklen_t(MemoryLayout<timeval>.size))
        setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &t, socklen_t(MemoryLayout<timeval>.size))
    }

    static func write(_ fd: Int32, _ data: Data) -> Bool {
        #if canImport(Darwin)
        let flags: Int32 = 0
        #else
        let flags = Int32(MSG_NOSIGNAL)
        #endif
        return data.withUnsafeBytes { raw in
            var at = 0
            while at < raw.count {
                let n = systemSend(fd, raw.baseAddress! + at, raw.count - at, flags)
                if n < 0 && errno == EINTR { continue }
                guard n > 0 else { return false }
                at += n
            }
            return true
        }
    }

    private static func read(_ fd: Int32, most: Int) -> Reply? {
        var got = Data(), buffer = [UInt8](repeating: 0, count: 32 << 10)
        while got.count <= most {
            if let r = parse(got, ended: false) { return r }
            let n = recv(fd, &buffer, buffer.count, 0)
            if n < 0 && errno == EINTR { continue }
            if n < 0 { return nil }
            if n == 0 { return parse(got, ended: true) }
            got.append(contentsOf: buffer[0..<n])
        }
        return nil
    }

    /// The answer once it is complete, nil before that and for anything that is not one.
    static func parse(_ d: Data, ended: Bool) -> Reply? {
        guard let gap = d.range(of: Data("\r\n\r\n".utf8)), gap.lowerBound - d.startIndex <= mostHead,
              let head = String(data: d[..<gap.lowerBound], encoding: .isoLatin1) else { return nil }
        let lines = head.components(separatedBy: "\r\n"), first = lines[0].split(separator: " ", maxSplits: 2)
        guard first.count >= 2, first[0].hasPrefix("HTTP/1."), first[1].utf8.count == 3, first[1].isDigits, let status = Int(first[1]) else { return nil }
        var length: Int?
        for l in lines.dropFirst() {
            guard let colon = l.firstIndex(of: ":") else { continue }
            let name = l[..<colon].lowercased(), value = l[l.index(after: colon)...].trimmingCharacters(in: .whitespaces)
            if name == "content-length" {
                guard value.isDigits, value.utf8.count < 10 else { return nil }
                length = Int(value)
            }
            // the TV never sends pieces
            if name == "transfer-encoding" { return nil }
        }
        let body = d[gap.upperBound...]
        if let length { return body.count >= length ? Reply(status: status, data: Data(body.prefix(length))) : nil }
        return ended ? Reply(status: status, data: Data(body)) : nil
    }
}

/// `send` inside Wire means its own function.
private func systemSend(_ fd: Int32, _ p: UnsafeRawPointer, _ n: Int, _ flags: Int32) -> Int { send(fd, p, n, flags) }
