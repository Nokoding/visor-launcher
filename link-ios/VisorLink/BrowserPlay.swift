import SwiftUI
import VisorCore

/// Play on TV from the browser. The TV gets the video's own address when it can fetch it by itself, else it gets it through
/// this device for as long as it plays. The same words and retries as PlayCenter. Titles and addresses are never logged.
@MainActor @Observable
final class BrowserPlay {
    static let shared = BrowserPlay()

    enum Phase: Equatable {
        case idle, sending
        case waiting(Play.Answer)
        case playing(Play.Answer)
        case stopped(String, String)
        case failed(String, String)
    }

    private(set) var phase = Phase.idle
    private(set) var title = ""
    /// The video comes through this device.
    private(set) var through = false
    /// Sent as a plain address: passing it through this device is still a way if the TV shows nothing.
    private(set) var direct: WebVideo?
    /// Stop was tapped and the TV is ending it.
    private(set) var stopping = false

    private struct Job {
        var url = "", type = ""
        /// A page's TV app has no player to pick.
        var picksPlayer = true
    }

    @ObservationIgnored private var job = Job()
    @ObservationIgnored private var share: WebShare?
    @ObservationIgnored private var up: WebUpstream?
    @ObservationIgnored private var keep: PlayKeepAlive?
    /// Each send, stop and cancel has its own number: an older one finds it changed and stops.
    @ObservationIgnored private var number = 0
    /// The video that was chosen. Play Again keeps it, so its link can still run out.
    @ObservationIgnored private var chosen = 0
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var away = false
    @ObservationIgnored private weak var app: AppModel?

    private init() {
        let center = NotificationCenter.default
        _ = center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.background() }
        }
        _ = center.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.foreground() }
        }
    }

    var serving: Bool { share?.serving != nil }

    // MARK: - Choosing

    func send(page: String, title: String, _ app: AppModel) {
        begin(title, app)
        job = Job(url: page, picksPlayer: false)
        send(app)
    }

    func send(direct video: WebVideo, title: String, _ app: AppModel) {
        begin(title, app)
        direct = video
        job = Job(url: video.url, type: video.kind == .hls ? PlayFile.hls : PlayFile.type(ending: video.kind == .webm ? "webm" : "mp4"))
        send(app)
    }

    func send(through video: WebVideo, up: WebUpstream, title: String, _ app: AppModel) {
        begin(title, app)
        through = true
        self.up = up
        let who = WebUpstream.As(userAgent: video.userAgent, referer: video.referer, origin: video.origin)
        let relay = WebRelay(up: up, as: who, url: video.url, hls: video.kind == .hls)
        let mine = chosen
        relay.onExpired = { [weak self] in
            Task { @MainActor in self?.over(mine, "The Video Link Ran Out", "Reload the page and press play again.") }
        }
        share = WebShare(relay: relay) { [weak self] in
            Task { @MainActor in self?.over(mine, "Sending Stopped", "Nothing asked for the video for an hour.") }
        }
        job = Job(type: video.kind == .hls ? PlayFile.hls : PlayFile.type(ending: PlayFile.ending(name: relay.entry, type: "")))
        send(app)
    }

    /// One thing at a time goes to the TV: what Play on TV had is let go.
    private func begin(_ title: String, _ app: AppModel) {
        app.play.clear()
        end()
        keep = app.play.keep
        self.title = title
        through = false
        direct = nil
    }

    /// Play on TV took over.
    func replaced() {
        end()
        phase = .idle
    }

    private func end() {
        number += 1
        chosen += 1
        work?.cancel()
        work = nil
        share?.stop()
        share = nil
        up?.close()
        up = nil
        away = false
        stopping = false
        UIApplication.shared.isIdleTimerDisabled = false
    }

    /// Stops the video on the TV. It goes on passing through here until the TV has answered. A second tap does not wait.
    func stop() {
        guard let app, !app.demo, !stopping else {
            let silent = stopping
            end()
            keep?.end()
            phase = silent ? .stopped("Sending Stopped", "The TV has not answered yet. If it still plays, stop it with the TV's remote.")
                : .stopped("Stopped on the TV", "")
            return
        }
        number += 1
        let mine = number, before = app.play.sending
        work?.cancel()
        stopping = true
        app.play.sending = Task {
            await before?.value
            let told = await app.play.errand(app).stop()
            guard mine == number else { return }
            end()
            keep?.end()
            phase = .stopped(told.title, told.help)
        }
    }

    /// Cancel while it is being sent. What the TV was asked already is taken back there.
    func cancel() {
        guard phase != .idle, !stopping else { return }
        end()
        keep?.end()
        phase = .stopped("Cancelled", "")
    }

    func clear() {
        end()
        keep?.end()
        phase = .idle
    }

    private func over(_ mine: Int, _ head: String, _ help: String) {
        guard mine == chosen else { return }
        end()
        keep?.end()
        phase = .failed(head, help)
    }

    // MARK: - Sending

    /// Also Play Again and Try Again, while what was chosen is still there.
    func send(_ app: AppModel) {
        work?.cancel()
        guard app.tv != nil else {
            phase = .failed("Pair Your TV First", "The video can go to the TV once it is paired.")
            return
        }
        self.app = app
        number += 1
        stopping = false
        phase = .sending
        UIApplication.shared.isIdleTimerDisabled = true
        let mine = number, before = app.play.sending
        let now = Task {
            await before?.value
            if mine == number, !Task.isCancelled { await run(app, mine) }
        }
        app.play.sending = now
        work = now
    }

    var canRepeat: Bool { share != nil || !job.url.isEmpty && !through }

    private func run(_ app: AppModel, _ mine: Int) async {
        if app.demo {
            phase = .playing(Play.Answer(.opened, "Playing in VLC", player: "VLC"))
            return
        }
        let answer = await app.play.errand(app).run(post: { await self.ask(app, mine) }, show: { asks in await self.show(asks, mine) })
        // cancelled: it is told how that went, unless something else is going on by now
        if number == mine + 1, answer.what == .cancelled, case .stopped = phase { phase = .stopped(answer.title, answer.help) }
        guard mine == number, !Task.isCancelled else { return }
        if answer.what == .opened {
            phase = .playing(answer)
            if through { started() } else { UIApplication.shared.isIdleTimerDisabled = false }
        } else {
            phase = .failed(answer.title, answer.help)
            UIApplication.shared.isIdleTimerDisabled = serving
        }
    }

    private func show(_ asks: Play.Answer, _ mine: Int) { if mine == number { phase = .waiting(asks) } }

    /// The request, with a second try where that can help.
    private func ask(_ app: AppModel, _ mine: Int) async -> Play.Answer {
        var (answer, reached) = await post(app, mine)
        // the TV may have a new address: search once, only when nothing reached it
        if answer.what == .notFound, !reached, mine == number {
            let before = app.tv?.address
            await app.check()
            if app.tv?.address != before, mine == number { (answer, reached) = await post(app, mine) }
        }
        if answer.what == .badPlayer, !app.play.player.isEmpty, mine == number {
            app.play.player = ""
            (answer, _) = await post(app, mine)
        }
        return answer
    }

    private func post(_ app: AppModel, _ mine: Int) async -> (Play.Answer, reached: Bool) {
        let title = title, url = job.url, type = job.type, share = share
        let player = job.picksPlayer ? app.play.player : ""
        let made: @Sendable (String, String) -> Data?
        if let share {
            made = { local, tv in share.url(local: local, tv: tv).map { Play.body(url: $0, title: title, type: type, player: player) } }
        } else {
            let body = Play.body(url: url, title: title, type: type, player: player)
            made = { _, _ in body }
        }
        let reached = Arrived()
        var r = await app.ask("POST", Play.path) { local, tv in
            reached.set()
            return made(local, tv)
        }
        for _ in 0..<2 where r?.status == 429 && mine == number {
            try? await Task.sleep(for: .seconds(1))
            r = await app.ask("POST", Play.path, made: made)
        }
        if app.tv == nil { return (Play.unpaired, true) }
        return (Play.answer(status: r?.status, data: r?.data ?? Data()), reached.value)
    }

    // MARK: - While it plays

    /// The background rules are the ones for files. Nobody knows the size of a stream, so the progress never says done.
    private func started() {
        let size: Int64 = 4 << 30
        keep?.begin(size: size) { [weak self] in min(size - 1, self?.share?.serving?.sent ?? 0) }
    }

    private func background() {
        guard serving else { return }
        away = true
        keep?.enterBackground()
    }

    private func foreground() {
        guard away else { return }
        away = false
        keep?.enterForeground()
        // same port and same path, so the player can go on
        share?.reopen()
        UIApplication.shared.isIdleTimerDisabled = true
    }

    #if DEBUG
    /// For the pictures.
    func pose() {
        title = "Beach Day"
        through = true
        phase = .playing(Play.Answer(.opened, "Playing in VLC", player: "VLC"))
    }
    #endif
}

/// Whether the request got as far as a connection.
private nonisolated final class Arrived: @unchecked Sendable {
    private let lock = NSLock()
    private var got = false
    func set() { lock.withLock { got = true } }
    var value: Bool { lock.withLock { got } }
}
