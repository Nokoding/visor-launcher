import Foundation
#if canImport(FoundationNetworking)
import FoundationNetworking
#endif

/// One GET from the web for the browser's relay, with the cookies, Referer, Origin and user agent the page had. This is the
/// internet side, so URLSession: it does TLS with certificates checked, the Wi-Fi proxy, and the browser's own proxy through
/// `configure`. Redirects are followed by hand so that every hop goes past NetGuard and gets its own cookies.
///
/// Known gap: URLSession looks the name up again itself, so a server that changes its answer between the check and the
/// connection is not caught. Such a request still only reads, and only the TV gets what comes back.
///
/// Blocking: never call it from the main thread or from a Swift task. Logs nothing.
public final class WebUpstream: @unchecked Sendable {
    /// What the page had. "" leaves a header out.
    public struct As: Sendable, Equatable {
        public var userAgent, referer, origin: String
        public init(userAgent: String = "", referer: String = "", origin: String = "") {
            self.userAgent = userAgent; self.referer = referer; self.origin = origin
        }
    }

    public enum Problem: Error, Equatable {
        /// The address is inside a home network, or not a web address.
        case blocked
        case failed
    }

    static let hops = 8

    private let jar: WebCookies?
    private let rule: NetGuard.Rule
    private let session: URLSession
    private let router: Router
    /// The browser's proxy is on: the TV cannot be given the plain link.
    public let proxied: Bool

    public init(jar: WebCookies?, rule: NetGuard.Rule = .everywhere, proxied: Bool = false, configure: (URLSessionConfiguration) -> Void = { _ in }) {
        self.jar = jar
        self.rule = rule
        self.proxied = proxied
        let c = URLSessionConfiguration.ephemeral
        c.httpShouldSetCookies = false
        c.httpCookieStorage = nil
        c.urlCache = nil
        c.urlCredentialStorage = nil
        c.requestCachePolicy = .reloadIgnoringLocalCacheData
        c.timeoutIntervalForRequest = 30
        configure(c)
        let router = Router()
        self.router = router
        let queue = OperationQueue()
        queue.maxConcurrentOperationCount = 1
        session = URLSession(configuration: c, delegate: router, delegateQueue: queue)
    }

    private init(_ other: WebUpstream) {
        jar = nil
        rule = other.rule
        session = other.session
        router = other.router
        proxied = other.proxied
    }

    public func withoutCookies() -> WebUpstream { WebUpstream(self) }

    /// Ends every request. The object is of no use afterwards.
    public func close() { session.invalidateAndCancel() }

    /// The URL to ask, once it has passed the guard.
    private func checked(_ raw: String) throws -> URL {
        let clean = WebURL.clean(raw)
        guard let p = WebURL.parts(clean), rule.name(p.host), let url = URL(string: clean), let host = url.host else { throw Problem.blocked }
        // Foundation has to read the address as it was checked
        var theirs = host.lowercased()
        if theirs.hasPrefix("["), theirs.hasSuffix("]") { theirs = String(theirs.dropFirst().dropLast()) }
        while theirs.hasSuffix(".") { theirs.removeLast() }
        guard theirs == p.host, (url.port ?? (p.scheme == "https" ? 443 : 80)) == p.port, url.user == nil, url.password == nil else { throw Problem.blocked }
        // behind a proxy the proxy looks the name up: what this device can see of it has to be public all the same
        let all = NetGuard.lookup(p.host)
        guard all.allSatisfy(rule.address), proxied || !all.isEmpty else { throw all.isEmpty ? Problem.failed : Problem.blocked }
        return url
    }

    /// A GET. range is a Range header or nil. The caller closes the answer.
    public func get(_ address: String, range: String? = nil, as who: As) throws -> Reply {
        var at = address
        for _ in 0..<Self.hops {
            let url = try checked(at)
            var r = URLRequest(url: url)
            func head(_ name: String, _ value: String?) {
                guard let value, !value.isEmpty, value.utf8.allSatisfy({ $0 >= 32 && $0 != 127 }) else { return }
                r.setValue(value, forHTTPHeaderField: name)
            }
            head("User-Agent", who.userAgent)
            head("Accept", "*/*")
            head("Accept-Encoding", "identity")
            head("Referer", who.referer)
            head("Origin", who.origin)
            head("Cookie", jar?.header(for: url.absoluteString))
            head("Range", range)
            let transfer = Transfer(session.dataTask(with: r))
            router.add(transfer)
            transfer.task.resume()
            guard let answer = transfer.answer() else {
                transfer.task.cancel()
                throw Problem.failed
            }
            if let set = answer.value(forHTTPHeaderField: "Set-Cookie") { jar?.keep(setCookie: set, url: url) }
            if [301, 302, 303, 307, 308].contains(answer.statusCode), let to = answer.value(forHTTPHeaderField: "Location"), !to.isEmpty {
                transfer.task.cancel()
                guard let next = WebURL.resolve(at, to) else { throw Problem.blocked }
                at = next
                continue
            }
            return Reply(transfer, answer, url: at)
        }
        throw Problem.failed
    }

    public final class Reply: @unchecked Sendable {
        public let status: Int
        /// Where the answer came from, after redirects: relative addresses in a playlist start here.
        public let url: String
        /// Bytes of the body, -1 when not known.
        public let length: Int64
        private let answer: HTTPURLResponse
        private let transfer: Transfer
        private var got: Int64 = 0

        fileprivate init(_ transfer: Transfer, _ answer: HTTPURLResponse, url: String) {
            self.transfer = transfer
            self.answer = answer
            self.url = url
            status = answer.statusCode
            let encoding = (answer.value(forHTTPHeaderField: "Content-Encoding") ?? "").lowercased()
            // URLSession unpacks a packed body, then the length the server said is not the length that comes
            length = encoding.isEmpty || encoding == "identity" ? answer.value(forHTTPHeaderField: "Content-Length").flatMap(Int64.init) ?? -1 : -1
        }

        /// "" when there is none.
        public func header(_ name: String) -> String { answer.value(forHTTPHeaderField: name) ?? "" }

        /// The next piece of the body, nil at its end. A body cut short is an error, not the end.
        public func next() throws -> Data? {
            guard let d = try transfer.next() else {
                if length >= 0 && got < length { throw Problem.failed }
                return nil
            }
            got += Int64(d.count)
            return d
        }

        /// The whole body, for a playlist.
        public func text(most: Int) throws -> String {
            var all = Data()
            while let d = try next() {
                guard all.count + d.count <= most else { throw Problem.failed }
                all.append(d)
            }
            return String(decoding: all, as: UTF8.self)
        }

        public func close() { transfer.task.cancel() }
        deinit { transfer.task.cancel() }
    }

    /// One request's answer on its way. The network is paused while much is waiting for a slow TV.
    final class Transfer: @unchecked Sendable {
        static let high = 4 << 20, low = 1 << 20
        let task: URLSessionDataTask
        private let lock = NSCondition()
        private var response: HTTPURLResponse?
        private var pieces: [Data] = []
        private var waiting = 0
        private var done = false, failed = false, paused = false

        init(_ task: URLSessionDataTask) { self.task = task }

        func got(_ r: HTTPURLResponse) {
            lock.lock()
            if response == nil { response = r }
            lock.broadcast()
            lock.unlock()
        }

        func got(_ d: Data) {
            lock.lock()
            pieces.append(d)
            waiting += d.count
            if waiting > Self.high && !paused {
                paused = true
                task.suspend()
            }
            lock.broadcast()
            lock.unlock()
        }

        func ended(_ error: Bool) {
            lock.lock()
            if !done { done = true; failed = error }
            lock.broadcast()
            lock.unlock()
        }

        /// The status and headers, nil when none came.
        func answer() -> HTTPURLResponse? {
            lock.lock()
            defer { lock.unlock() }
            let end = Date().addingTimeInterval(45)
            while response == nil && !done {
                if !lock.wait(until: end) { break }
            }
            return response
        }

        func next() throws -> Data? {
            lock.lock()
            defer { lock.unlock() }
            while pieces.isEmpty && !done { lock.wait() }
            guard !pieces.isEmpty else {
                if failed { throw Problem.failed }
                return nil
            }
            let d = pieces.removeFirst()
            waiting -= d.count
            if paused && waiting < Self.low {
                paused = false
                task.resume()
            }
            return d
        }
    }

    final class Router: NSObject, URLSessionDataDelegate, @unchecked Sendable {
        private let lock = NSLock()
        private var all: [Int: Transfer] = [:]

        func add(_ t: Transfer) { lock.withLock { all[t.task.taskIdentifier] = t } }
        private func of(_ task: URLSessionTask) -> Transfer? { lock.withLock { all[task.taskIdentifier] } }

        func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive response: URLResponse,
                        completionHandler: @escaping @Sendable (URLSession.ResponseDisposition) -> Void) {
            if let h = response as? HTTPURLResponse { of(dataTask)?.got(h) }
            completionHandler(.allow)
        }

        func urlSession(_ session: URLSession, dataTask: URLSessionDataTask, didReceive data: Data) { of(dataTask)?.got(data) }

        /// Never followed here. The async form of this crashes the compiler of Xcode 27.1, see TVClient.
        func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                        newRequest request: URLRequest, completionHandler: @escaping @Sendable (URLRequest?) -> Void) {
            of(task)?.got(response)
            completionHandler(nil)
        }

        func urlSession(_ session: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
            of(task)?.ended(error != nil)
            lock.withLock { all[task.taskIdentifier] = nil }
        }

        func urlSession(_ session: URLSession, didBecomeInvalidWithError error: Error?) {
            let left = lock.withLock { let l = Array(all.values); all = [:]; return l }
            for t in left { t.ended(true) }
        }
    }
}
