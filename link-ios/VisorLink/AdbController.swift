import Network
import SwiftUI
import UIKit
import VisorCore

/// Runs ADB Terminal's and Setup's work, one job at a time, and keeps the connection while the app runs. Nothing here
/// logs or shows the pairing password, the key or the token. Not run against a real TV.
@MainActor @Observable
final class AdbController {
    static let shared = AdbController()

    private(set) var output = ""
    private(set) var status = "Not connected"
    private(set) var connected = false
    /// The last failure, in words with what to tap and a code. Nil when all is well.
    private(set) var trouble: StepTrouble?
    /// What runs right now, nil when nothing does.
    private(set) var working: String?
    /// Which step of pairing or connecting that is.
    private(set) var step: AdbStep?
    private(set) var needsLab = false
    private(set) var needsPair = false
    private(set) var history = CommandHistory(stored: UserDefaults.standard.string(forKey: historyKey) ?? "")
    /// Results per setup step, by list id and step number.
    private(set) var steps: [String: [Int: Setup.State]] = [:]

    /// How OneTap begins what it says while its card is on the TV.
    private static let look = "Look at the TV"
    private static let historyKey = "adbHistory", tappedKey = "adbOneTap"
    /// The TV this device paired with by the TV's own code.
    private static let hostKey = "adbPairedHost"
    private let term = TerminalBuffer()
    private var session: AdbSession?
    /// Why the last pairing or connecting failed, for the one tap to tell.
    private var broke: StepTrouble?
    private var job: Task<Void, Never>?
    /// Each job has its own number. Stop takes it away, so whatever an old job still brings changes nothing.
    private var number = 0
    @TaskLocal private static var mine: Int?
    /// Stop was tapped and the TV was asked to end what runs.
    private var stopping = false
    /// This runs for a job that was stopped.
    private var stale: Bool { Self.mine.map { $0 != number } ?? false }
    private var drawing = false

    var busy: Bool { working != nil }

    private init() {
        line("ADB terminal. Tap Connect. The one tap has not been tried on a real TV.")
    }

    private func fail(_ t: StepTrouble) {
        if stale { return }
        trouble = t
        line("[\(t.words) Code: \(t.code)]")
    }

    private var deviceName: String { AdbPublicKey.name(model: UIDevice.current.model) }

    private func line(_ s: String) {
        if stale { return }
        term.line(s)
        output = term.text
    }

    /// Output comes in many small pieces, so the screen is redrawn at most ten times a second.
    private func redrawSoon() {
        guard !drawing else { return }
        drawing = true
        Task {
            try? await Task.sleep(for: .milliseconds(100))
            drawing = false
            output = term.text
        }
    }

    private var sink: AdbSession.Sink {
        let term = term
        return { data in
            term.append(data)
            Task { @MainActor in AdbController.shared.redrawSoon() }
        }
    }

    private func submit(_ what: String, _ work: @escaping @MainActor () async -> Void) {
        guard working == nil else { line("[Busy: \(working ?? ""). Tap Stop first. Code: A-RUN]"); return }
        number += 1
        let mine = number
        working = what
        stopping = false
        step = nil
        job = Task {
            await Self.$mine.withValue(mine) { await work() }
            guard mine == number else { return }
            working = nil
            step = nil
            output = term.text
        }
    }

    /// The next step of a job, on screen and in the terminal.
    private func enter(_ next: AdbStep) {
        if stale || step == next { return }
        step = next
        working = next.words
        line("[\(next.words)]")
    }

    /// AdbNet tells its steps from its own threads.
    private var tellStep: @Sendable (AdbStep) -> Void {
        let mine = number
        return { next in
            Task { @MainActor in
                let c = AdbController.shared
                if mine == c.number, c.working != nil { c.enter(next) }
            }
        }
    }

    private func say(status new: String) { if !stale { status = new } }

    private nonisolated static func identity() async throws -> AdbIdentity { try await AdbNet.identity() }

    // MARK: - Connect

    /// The one button. `mayAsk` false only tries the remembered way and is quiet when the TV has to be asked.
    func oneTap(_ app: AppModel, mayAsk: Bool) {
        needsLab = false
        needsPair = false
        submit("Connecting") { [self] in
            (trouble, broke) = (nil, nil)
            // paired by the TV's code before: that way needs nothing from Visor
            if let host = UserDefaults.standard.string(forKey: Self.hostKey), await connectFound(host) {
                UserDefaults.standard.set(true, forKey: Self.tappedKey)
                return
            }
            if stale { return }
            (trouble, broke) = (nil, nil)   // a failed own try must not hide the one tap's answer
            guard var tv = app.tv, TokenStore.read() != nil else {
                needsPair = true
                status = "Not connected"
                let none = StepTrouble("This device is not paired with Visor. Type the TV's code below and tap Pair With Code, or tap Pair a TV.", "A-PAIR")
                if mayAsk { fail(none) } else { trouble = none }
                return
            }
            var outcome = await OneTap(phone: TapPhone(address: tv.address)).run(mayAsk: mayAsk)
            // the router may have given the TV a new address
            if outcome.result == .noTV, let new = await TVFinder.address(named: tv.name), new != tv.address {
                await app.move(to: new)
                tv.address = new
                outcome = await OneTap(phone: TapPhone(address: new)).run(mayAsk: mayAsk)
            }
            if stale { return }
            if outcome.result == .connected {
                UserDefaults.standard.set(true, forKey: Self.tappedKey)
                trouble = nil
            } else if outcome.result == .askFirst {
                status = outcome.words
            } else {
                // when the connection itself failed, its own reason says more
                let why = (outcome.code == "A-LINK" || outcome.code == "A-CODE" ? broke : nil) ?? StepTrouble(outcome.words, outcome.code)
                status = "Not connected"
                if mayAsk { fail(why) } else { trouble = why }
            }
            needsLab = outcome.result == .needsLab
            needsPair = outcome.result == .notPaired
        }
    }

    /// The TV's own pairing: the code is typed, the address and both ports come from Bonjour. Needs nothing from Visor.
    /// The code is used once and never logged.
    func pairWithCode(_ app: AppModel, code: String) {
        needsLab = false
        needsPair = false
        submit("Pairing") { [self] in
            (trouble, broke) = (nil, nil)
            enter(.looking)
            var want: String?
            if let a = app.tv?.address { want = await Self.plain(a) }
            var look = await AdbFinder.address(AdbFinder.pairing, host: want)
            if look.address == nil && want != nil && !look.blocked { look = await AdbFinder.address(AdbFinder.pairing, host: nil) }
            if stale { return }
            guard let found = look.address else {
                fail(look.blocked
                    ? StepTrouble("Local Network is off for Visor Link. Turn it on in Settings → Apps → Visor Link, then tap Pair With Code.", "A-NET")
                    : StepTrouble("This device does not see the code pop up. Open Pair Device with Pairing Code on the TV, leave it open, then tap Pair With Code.", "A-FIND"))
                return
            }
            guard await pairNow(found, code: code) else { return }
            UserDefaults.standard.set(found.host, forKey: Self.hostKey)
            enter(.finding)
            if await connectFound(found.host) {
                UserDefaults.standard.set(true, forKey: Self.tappedKey)
            } else if !stale, trouble == nil {
                fail(StepTrouble("Paired, but the connect port did not show up. Tap Connect.", "A-CPORT"))
            }
        }
    }

    /// The TV's address in numbers. Looking a name up can take its time, so not on the main thread.
    private nonisolated static func plain(_ a: TVAddress) async -> String {
        (try? await Limited.blocking(6, late: .closed) { Wire.address(of: a.host, port: a.port)?.host ?? a.host }) ?? a.host
    }

    /// The TV's announced connect port at this address. No Visor, no card.
    private func connectFound(_ host: String) async -> Bool {
        guard let a = await AdbFinder.address(AdbFinder.connect, host: host).address else { return false }
        return await connectNow(a)
    }

    /// Opening the screen connects by itself once the one tap has worked. It runs no command.
    func connectByItself(_ app: AppModel) {
        guard !app.demo, !connected, !busy, UserDefaults.standard.bool(forKey: Self.tappedKey) else { return }
        oneTap(app, mayAsk: false)
    }

    func openLab(_ app: AppModel) {
        guard let tv = app.tv else { return }
        submit("Asking the TV") { [self] in
            let ok = await OneTap(phone: TapPhone(address: tv.address)).openLab()
            if ok {
                trouble = nil
                line("[The TV is opening ADB Lab. Do the step there, then tap Connect here.]")
            } else {
                fail(StepTrouble("The TV did not open ADB Lab. On the TV open Visor Setup → System → ADB Lab, then tap Connect here.", "A-NOLAB"))
            }
        }
    }

    func pair(_ address: TVAddress, code: String) {
        submit("Pairing") { [self] in _ = await pairNow(address, code: code) }
    }

    /// `code` is the typed code or the one tap's password and is never logged.
    private func pairNow(_ address: TVAddress, code: String) async -> Bool {
        if stale { return false }
        say(status: "Pairing")
        line("pairing with \(address.host):\(address.port)")
        do {
            enter(.key)
            let identity = try await Self.identity()
            try await AdbNet.pair(address, identity: identity, code: code, name: deviceName, say: tellStep)
            if stale { return false }
            trouble = nil
            status = "Paired with \(address.host)"
            line("[Paired. This device is now an allowed computer on that TV.]")
            return true
        } catch {
            if stale { return false }
            status = "Pairing failed"
            broke = told(error, .pairing)
            if let broke { fail(broke) }
            return false
        }
    }

    /// The words, and at which step it ended.
    private func told(_ error: Error, _ doing: AdbTrouble.Doing) -> StepTrouble {
        let t = AdbTrouble.from(error, doing)
        return step.map { StepTrouble(t.words, "\(t.code)-\($0.code)") } ?? t
    }

    func connect(_ address: TVAddress) {
        submit("Connecting") { [self] in _ = await connectNow(address) }
    }

    private func connectNow(_ address: TVAddress) async -> Bool {
        if stale { return false }
        await closeSession()
        say(status: "Connecting")
        line("connecting to \(address.host):\(address.port)")
        do {
            enter(.key)
            let identity = try await Self.identity()
            let s = try await AdbNet.session(address, identity: identity, name: deviceName, say: tellStep)
            if stale {
                await s.close()
                return false
            }
            session = s
            connected = true
            trouble = nil
            status = "Connected to \(address.host):\(address.port)" + (s.isTLS ? " (TLS)" : "")
            line("[Connected] \(s.banner)")
            return true
        } catch {
            if stale { return false }
            status = "Not connected"
            broke = told(error, .connecting)
            if let broke { fail(broke) }
            return false
        }
    }

    private func closeSession() async {
        let s = session
        session = nil
        connected = false
        await s?.close()
    }

    func disconnect() {
        Task {
            await closeSession()
            status = "Not connected"
            trouble = nil
            line("[Disconnected]")
        }
    }

    /// Ends whatever runs, at once, and a new try can start right after. A command on the TV is first asked to end, so the
    /// connection stays. When the TV does not do that within two seconds, the connection goes.
    func stop() {
        guard busy else { return }
        guard connected, let s = session, step == nil, !stopping else { return drop() }
        let mine = number
        stopping = true
        working = "Stopping"
        line("[Stop sent]")
        Task { await s.stopCurrent() }
        Task {
            try? await Task.sleep(for: .seconds(2))
            if mine == number, busy { drop() }
        }
    }

    /// The job is over here and now. Its task is told to stop, which closes its connection, and nothing it still brings counts.
    private func drop() {
        number += 1
        job?.cancel()
        job = nil
        working = nil
        step = nil
        needsLab = false
        needsPair = false
        trouble = nil
        // the one in use may be in the middle of something
        let old = session
        session = nil
        connected = false
        if let old { Task { await old.close() } }
        // Visor has no way to take this card back
        let asked = status.hasPrefix(Self.look)
        status = "Not connected"
        line(asked ? "[Stopped. If the TV still asks, press Back on its remote.]" : "[Stopped]")
    }

    // MARK: - Commands

    private var ready: AdbSession? {
        if session == nil { fail(AdbTrouble.notConnected) }
        return session
    }

    /// A command typed or picked. It goes into the history.
    func run(_ command: String) {
        if let wrong = AdbInput.command(command) { line("[\(wrong)]"); return }
        history.add(command)
        UserDefaults.standard.set(history.stored, forKey: Self.historyKey)
        guard let s = ready else { return }
        let text = command.trimmingCharacters(in: .whitespaces)
        submit("Running") { [self] in
            line("$ " + text)
            do {
                try await s.shell(text, idleTimeout: 120, sink: sink)
            } catch {
                fail(AdbTrouble.from(error, .running))
                await afterBreak(s)
            }
        }
    }

    /// Setup lists one after the other, every command printed first.
    func runSetup(_ lists: [Setup.List]) {
        guard let s = ready else { return }
        submit("Setup") { [self] in
            for l in lists { steps[l.id] = nil }
            do {
                _ = try await Setup.run(lists, shell: { command in
                    if self.stopping { throw AdbError.stopped }
                    let got = Collected()
                    try await s.shell(command, idleTimeout: 30) { got.add($0) }
                    return got.text
                }, log: { self.line($0) }, progress: { p in
                    self.steps[p.list, default: [:]][p.step] = p.state
                })
            } catch {
                if stopping, !(await s.isClosed) { return line("[Stopped]") }
                fail(AdbTrouble.from(error, .running))
                await afterBreak(s)
            }
        }
    }

    /// An APK picked on this device, with `cmd package install`.
    func install(_ url: URL) {
        guard let s = ready else { return }
        submit("Installing") { [self] in
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            let name = url.lastPathComponent
            guard let size = try? url.resourceValues(forKeys: [.fileSizeKey]).fileSize, size > 0, let file = try? FileHandle(forReadingFrom: url) else {
                fail(StepTrouble("This device could not open \(name). Tap Install an APK and pick it again.", "A-FILE"))
                return
            }
            defer { try? file.close() }
            line("installing \(name) (\(size) bytes) with cmd package install -r -S \(size)")
            let said = Collected(), sent = Collected(), show = self.sink
            do {
                try await s.install(size: size, next: { count in
                    let part = try file.read(upToCount: count)
                    let percent = min(100, sent.count(part?.count ?? 0) * 100 / size)
                    Task { @MainActor in AdbController.shared.progress(percent) }
                    return part
                }, idleTimeout: 180) { data in
                    said.add(data)
                    show(data)
                }
                if stopping {
                    line("[Stopped. Nothing was installed.]")
                } else if said.text.contains("Success") {
                    trouble = nil
                    line("[Installed]")
                } else {
                    fail(StepTrouble("The TV did not say it installed. Tap See the Terminal and read the last lines.", "A-APK"))
                }
            } catch {
                fail(AdbTrouble.from(error, .running))
                await afterBreak(s)
            }
        }
    }

    private func progress(_ percent: Int) {
        if working?.hasPrefix("Installing") == true { working = "Installing \(percent)%" }
    }

    /// A timeout or a read error closes the session, so the screen has to say so.
    private func afterBreak(_ s: AdbSession) async {
        guard await s.isClosed, !stale, session === s else { return }
        session = nil
        connected = false
        status = "Not connected"
    }

    // MARK: - Tidying

    func clearOutput() {
        term.clear()
        output = ""
    }

    func clearHistory() {
        history.clear()
        UserDefaults.standard.removeObject(forKey: Self.historyKey)
    }

    func forgetKey() {
        Task {
            await closeSession()
            status = "Not connected"
            UserDefaults.standard.removeObject(forKey: Self.tappedKey)
            UserDefaults.standard.removeObject(forKey: Self.hostKey)
            line(AdbIdentity.forget() ? "[Key deleted. Every TV needs pairing again.]" : "[There was no key.]")
        }
    }

    // MARK: - One tap

    /// What OneTap needs from this device.
    private nonisolated struct TapPhone: OneTap.Phone {
        let address: TVAddress

        func call(_ method: String, _ path: String, body: Data?, timeout: Double) async -> Wire.Reply? {
            guard let token = await TokenStore.read() else { return nil }
            var headers = [PairToken.header: token]
            if body != nil { headers["Content-Type"] = "application/json; charset=utf-8" }
            let stop = Wire.Stop(), address = address, all = headers
            return await withTaskCancellationHandler {
                await withCheckedContinuation { done in
                    DispatchQueue.global(qos: .userInitiated).async {
                        done.resume(returning: Wire.send(address, method, path, headers: all, body: body.map { .data($0) } ?? .none, timeout: timeout, stop: stop))
                    }
                }
            } onCancel: {
                stop.now()
            }
        }

        func publicKey() async throws -> String { try await AdbController.identity().publicKey.base64 }
        func checkCode() async throws -> String { try await AdbController.identity().publicKey.checkCode }
        func name() async -> String { await UIDevice.current.name }
        func decrypt(_ data: Data) async throws -> Data { try await AdbController.identity().decrypt(data) }

        func pair(port: Int, password: String) async -> Bool {
            guard let a = TVAddress(host: address.host, port: port) else { return false }
            return await AdbController.shared.pairNow(a, code: password)
        }

        func connect(port: Int) async -> Bool {
            guard let a = TVAddress(host: address.host, port: port) else { return false }
            return await AdbController.shared.connectNow(a)
        }

        func findPairPort(_ service: String) async -> Int {
            await AdbFinder.first(AdbFinder.pairing) { name, _ in name == service || name.hasPrefix(service + " (") }
        }

        func findConnectPort() async -> Int {
            let mine = await AdbController.plain(address)
            return await AdbFinder.first(AdbFinder.connect) { _, a in a.host == mine }
        }

        func say(_ line: String) async { await AdbController.shared.say(line) }
        func cancelled() async -> Bool { Task.isCancelled }
        func sleep(seconds: Double) async { try? await Task.sleep(for: .seconds(seconds)) }
    }

    private func say(_ text: String) {
        if stale { return }
        status = text
        line("[\(text)]")
    }
}

/// Bytes collected from a running service.
private nonisolated final class Collected: @unchecked Sendable {
    private let lock = NSLock()
    private var data = Data()
    private var total = 0
    func add(_ d: Data) { lock.withLock { if data.count < 1 << 20 { data += d } } }
    func count(_ more: Int) -> Int { lock.withLock { total += more; return total } }
    var text: String { lock.withLock { String(decoding: data, as: UTF8.self) } }
}

/// The TV's Wireless debugging ports as it announces them on the network: the pairing port only while the pairing pop up
/// is open, and the connect port.
@MainActor @Observable
final class AdbFinder {
    nonisolated static let pairing = "_adb-tls-pairing._tcp", connect = "_adb-tls-connect._tcp"

    struct Found: Identifiable, Equatable {
        let name: String
        let endpoint: NWEndpoint
        var id: String { name }
    }

    private(set) var found: [Found] = []
    /// iOS said no to the local network, or there is no network.
    private(set) var blocked = false
    private var browser: NWBrowser?

    func start(_ type: String) {
        stop()
        let p = NWParameters.tcp
        p.preferNoProxies = true
        let b = NWBrowser(for: .bonjour(type: type, domain: nil), using: p)
        b.browseResultsChangedHandler = { [weak self] results, _ in
            let list = results.compactMap { r -> Found? in
                guard case .service(let name, _, _, _) = r.endpoint else { return nil }
                return Found(name: name, endpoint: r.endpoint)
            }.sorted { $0.name < $1.name }
            MainActor.assumeIsolated { self?.found = list }
        }
        b.stateUpdateHandler = { [weak self] state in
            var no = false
            switch state {
            case .waiting, .failed: no = true
            default: break
            }
            MainActor.assumeIsolated { self?.blocked = no }
        }
        browser = b
        b.start(queue: .main)
    }

    func stop() {
        browser?.cancel()
        browser = nil
        found = []
        blocked = false
    }

    /// The first announcement's whole address, at this host when one is given. Nil after 8 seconds. `blocked`: this
    /// device may not look on the network.
    static func address(_ type: String, host: String?) async -> (address: TVAddress?, blocked: Bool) {
        let finder = AdbFinder()
        finder.start(type)
        defer { finder.stop() }
        let end = ContinuousClock.now + .seconds(8)
        while ContinuousClock.now < end, !Task.isCancelled {
            for f in finder.found {
                if let a = await TVFinder.address(of: f.endpoint), host == nil || a.host == host { return (a, false) }
            }
            try? await Task.sleep(for: .milliseconds(200))
        }
        return (nil, finder.blocked)
    }

    /// The port of the first announcement that matches, 0 after 8 seconds.
    static func first(_ type: String, where matches: @Sendable (String, TVAddress) -> Bool) async -> Int {
        let finder = AdbFinder()
        finder.start(type)
        defer { finder.stop() }
        let end = ContinuousClock.now + .seconds(8)
        while ContinuousClock.now < end, !Task.isCancelled {
            for f in finder.found {
                if let a = await TVFinder.address(of: f.endpoint), matches(f.name, a) { return a.port }
            }
            try? await Task.sleep(for: .milliseconds(200))
        }
        return 0
    }
}
