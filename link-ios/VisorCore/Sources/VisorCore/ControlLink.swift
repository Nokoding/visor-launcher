import Foundation
#if canImport(Darwin)
import Darwin
#else
import Glibc
#endif

#if canImport(CryptoKit)
/// The one connection of a session, over a plain socket like `Wire` and for the same reason: no proxy ever sees it.
/// Its own threads send and listen, the calls here only put things in line.
public final class ControlLink: @unchecked Sendable {
    public enum End: Equatable, Sendable {
        /// `close` was called.
        case closed
        case tvDone, stoppedOnTV, helperGone, takenOver
        case noConnection, lost

        public var words: String {
            switch self {
            case .closed, .tvDone: "The TV ended the control."
            case .stoppedOnTV: "Control was stopped on the TV."
            case .helperGone: "The mouse and keyboard stopped on the TV."
            case .takenOver: "A newer connection took over."
            case .noConnection: "The TV did not take the connection."
            case .lost: "The connection to the TV was lost."
            }
        }
    }

    private let address: TVAddress
    private let session: Data, key: Data
    private let pingEvery: Double, silence: Double
    private let ready: @Sendable () -> Void
    private let ended: @Sendable (End) -> Void
    private let focus: @Sendable (TVField) -> Void

    private let lock = NSCondition()
    private let stop = Wire.Stop()
    private var outbox = Outbox()
    private var closing = false, started = false
    /// Set by whoever sees the end first.
    private var why: End?
    private var readerDone = false

    public init(address: TVAddress, port: Int, session: Data, key: Data, pingEvery: Double = 5, silence: Double = 12,
                ready: @escaping @Sendable () -> Void = {}, focus: @escaping @Sendable (TVField) -> Void = { _ in }, ended: @escaping @Sendable (End) -> Void) {
        self.address = TVAddress(sameHost: address, port: port)
        self.session = session
        self.key = key
        self.pingEvery = pingEvery
        self.silence = silence
        self.ready = ready
        self.focus = focus
        self.ended = ended
    }

    public func start() {
        let first = lock.withLock { let f = !started; started = true; return f }
        guard first else { return }
        let t = Thread { self.run() }
        t.name = "control-send"
        t.qualityOfService = .userInteractive
        t.start()
    }

    public func move(_ dx: Int, _ dy: Int) { put { $0.move(dx, dy) } }
    public func scroll(vertical: Int, horizontal: Int) { put { $0.scroll(vertical, horizontal) } }
    public func send(_ messages: [Data]) { put { box in for m in messages { box.add(m) } } }
    public func send(_ message: Data) { send([message]) }

    /// Lets go of everything, says goodbye and ends.
    public func close() {
        lock.lock()
        defer { lock.unlock() }
        guard !closing else { return }
        closing = true
        outbox.finish()
        // still dialing: there is nobody to say goodbye to
        if !connected { stop.now() }
        lock.broadcast()
    }

    private var connected = false

    private func put(_ change: (inout Outbox) -> Void) {
        lock.lock()
        defer { lock.unlock() }
        guard !closing, why == nil else { return }
        change(&outbox)
        lock.broadcast()
    }

    private static func now() -> Double { Double(DispatchTime.now().uptimeNanoseconds) / 1e9 }

    private func finish(_ end: End) {
        lock.lock()
        if why == nil { why = closing ? .closed : end }
        lock.broadcast()
        lock.unlock()
    }

    private func run() {
        defer { ended(lock.withLock { why ?? .closed }) }
        guard let fd = Wire.dial(address, within: 5, stop: stop) else { return finish(.noConnection) }
        defer { stop.done(fd) }
        guard stop.hold(fd) else { return finish(.closed) }
        Wire.wait(fd, silence)
        guard Wire.write(fd, session), lock.withLock({ if closing { return false }; connected = true; return true }) else {
            return finish(.noConnection)
        }
        let reader = Thread { self.listen(fd) }
        reader.name = "control-read"
        reader.start()
        ready()
        talk(fd)
        // the TV reads the goodbye and closes, which ends the reader
        shutdown(fd, Int32(SHUT_WR))
        lock.lock()
        let soon = Date().addingTimeInterval(1)
        while !readerDone, lock.wait(until: soon) {}
        if !readerDone {
            shutdown(fd, Int32(SHUT_RDWR))
            while !readerDone { lock.wait() }
        }
        lock.unlock()
    }

    private func talk(_ fd: Int32) {
        var frames = ControlFrames(key: key, .toTV)
        var lastPing = Self.now(), pings: UInt32 = 0
        while true {
            lock.lock()
            if why != nil { lock.unlock(); return }
            let now = Self.now()
            if !closing && now - lastPing >= pingEvery {
                pings &+= 1
                outbox.add(ControlMessage.ping(pings))
                lastPing = now
            }
            guard let batch = outbox.take(now: now) else {
                if closing && outbox.isEmpty { lock.unlock(); return }
                let next = min(outbox.due(now: now) ?? .infinity, lastPing + pingEvery)
                _ = lock.wait(until: Date().addingTimeInterval(max(0.001, next - now)))
                lock.unlock()
                continue
            }
            lock.unlock()
            var bytes = Data()
            for m in batch {
                guard let f = try? frames.seal(m) else { continue }
                bytes.append(f)
            }
            guard Wire.write(fd, bytes) else { return finish(.lost) }
        }
    }

    private func listen(_ fd: Int32) {
        var frames = ControlFrames(key: key, .toPhone)
        defer {
            lock.lock()
            readerDone = true
            lock.broadcast()
            lock.unlock()
        }
        while true {
            guard let head = Self.read(fd, 2) else { return finish(.lost) }
            let length = Int(head[0]) << 8 | Int(head[1])
            guard (ControlFrames.fewest...ControlFrames.most).contains(length), let sealed = Self.read(fd, length),
                  let m = try? frames.open(Data(sealed)), let type = m.first else { return finish(.lost) }
            if type == ControlMessage.bye {
                let reason = m.count > 1 ? m[m.startIndex + 1] : 0
                return finish(reason == 1 ? .stoppedOnTV : reason == 2 ? .helperGone : reason == 3 ? .takenOver : .tvDone)
            }
            if let field = TVField(m) { focus(field) }
            // a ping back says the TV is there. Anything else is ignored
        }
    }

    /// Exactly `count` bytes, nil at the end, on an error or after the silence.
    private static func read(_ fd: Int32, _ count: Int) -> [UInt8]? {
        var out = [UInt8](repeating: 0, count: count), at = 0
        while at < count {
            let n = out.withUnsafeMutableBytes { recv(fd, $0.baseAddress! + at, count - at, 0) }
            if n < 0 && errno == EINTR { continue }
            guard n > 0 else { return nil }
            at += n
        }
        return out
    }
}
#endif
