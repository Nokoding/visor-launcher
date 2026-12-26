import Foundation

/// A result that is handed over once, whoever gets there first. It may arrive before anybody waits for it.
final class Once<T: Sendable>: @unchecked Sendable {
    private let lock = NSLock()
    private var waiting: CheckedContinuation<T, Error>?
    private var early: Result<T, Error>?
    private var over = false

    /// False when somebody else was first.
    @discardableResult func finish(_ r: Result<T, Error>) -> Bool {
        lock.lock()
        if over { lock.unlock(); return false }
        over = true
        let w = waiting
        waiting = nil
        if w == nil { early = r }
        lock.unlock()
        w?.resume(with: r)
        return true
    }

    var isOver: Bool { lock.withLock { over } }

    /// Waits for it. Only one may wait.
    func value() async throws -> T {
        try await withCheckedThrowingContinuation { (c: CheckedContinuation<T, Error>) in
            lock.lock()
            if let r = early {
                early = nil
                lock.unlock()
                c.resume(with: r)
            } else {
                waiting = c
                lock.unlock()
            }
        }
    }
}

/// Work with an end: it is over when the work is done, when the time is up or when the task is cancelled, whichever is
/// first. Work that does not listen is told to stop and left behind, so nobody ever waits for it. The clock runs on a
/// queue of its own: a connection that blocks its queue must not stop the clock that watches it.
public enum Limited {
    private static let clock = DispatchQueue(label: "com.nokoding.visorlink.clock", attributes: .concurrent)

    static func after(_ seconds: Double, _ work: @escaping @Sendable () -> Void) { clock.asyncAfter(deadline: .now() + seconds, execute: work) }

    public static func run<T: Sendable>(_ seconds: Double, late: AdbError, _ work: @escaping @Sendable () async throws -> T) async throws -> T {
        let once = Once<T>()
        let job = Task.detached {
            do { once.finish(.success(try await work())) } catch { once.finish(.failure(error)) }
        }
        after(seconds) { if once.finish(.failure(late)) { job.cancel() } }
        return try await withTaskCancellationHandler {
            try await once.value()
        } onCancel: {
            once.finish(.failure(AdbError.stopped))
            job.cancel()
        }
    }

    /// The same for something that blocks its thread. `quit` tells it to stop, and `drop` gets what
    /// it brings too late.
    public static func blocking<T: Sendable>(_ seconds: Double, late: AdbError, quit: @escaping @Sendable () -> Void = {},
                                             drop: @escaping @Sendable (T) -> Void = { _ in }, _ work: @escaping @Sendable () throws -> T) async throws -> T {
        let once = Once<T>()
        DispatchQueue.global(qos: .userInitiated).async {
            let r = Result { try work() }
            if !once.finish(r), case .success(let late) = r { drop(late) }
        }
        after(seconds) { if once.finish(.failure(late)) { quit() } }
        return try await withTaskCancellationHandler {
            try await once.value()
        } onCancel: {
            if once.finish(.failure(AdbError.stopped)) { quit() }
        }
    }
}
