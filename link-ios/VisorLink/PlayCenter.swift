import PhotosUI
import SwiftUI
import VisorCore

/// Play on TV: the one video or link that was chosen last and what became of it. A file is served from this device for as
/// long as the TV plays it. Titles and addresses are never logged.
@MainActor @Observable
final class PlayCenter {
    struct Video: Equatable {
        var file: URL
        var title, type, urlName: String
        var bytes: Int64
        var picture = PlayFile.Picture()
    }

    typealias Link = PlayableLink

    enum Item: Equatable {
        case video(Video), link(Link)
        var title: String {
            switch self {
            case .video(let v): v.title
            case .link(let l): l.title
            }
        }
    }

    enum Phase: Equatable {
        case idle
        /// Fetching the file or looking at the link. Nil progress when nobody can say how far.
        case getting(String, Double?)
        /// Waits for a tap: a warning about the picture, a link from outside, or no TV yet.
        case ready
        case converting(Double)
        case sending
        /// The TV shows a question.
        case waiting(Play.Answer)
        case playing(Play.Answer)
        /// The head and the help line.
        case stopped(String, String)
        case failed(String, String)
    }

    private(set) var item: Item?
    private(set) var phase = Phase.idle { didSet { awake() } }
    /// A link from a Shortcut that waits for a tap. Whatever plays now goes on until then.
    var offered: String?
    /// The "Playing on the TV" view is up.
    var covering = false
    /// Stop was tapped and the TV is ending it.
    private(set) var stopping = false
    /// How much of the file the TV has read, 0 to 1. Nil before it asked for any of it.
    private(set) var read: Double?
    private(set) var menu: Play.Menu?
    private(set) var menuNote: String?
    /// The player to ask for, empty to let the TV decide.
    var player = UserDefaults.standard.string(forKey: "playPlayer") ?? "" {
        didSet { UserDefaults.standard.set(player, forKey: "playPlayer") }
    }

    @ObservationIgnored private var share: PlayShare?
    /// The browser uses it too: registering the background task twice ends the app.
    @ObservationIgnored let keep = PlayKeepAlive()
    /// Each choice and each send has its own number: an older one finds it changed and stops.
    @ObservationIgnored private var number = 0
    @ObservationIgnored private var work: Task<Void, Never>?
    /// The last request to the TV, taking it back included. The next one waits for it, or the late word of the old one
    /// would close the new one's question. The browser's videos stand in the same line.
    @ObservationIgnored var sending: Task<Void, Never>?
    @ObservationIgnored private weak var app: AppModel?
    @ObservationIgnored private var watching: Task<Void, Never>?
    @ObservationIgnored private var fetching: Progress?
    @ObservationIgnored private var away = false
    /// The file on offer played at least once: a later problem does not take it away from the TV.
    @ObservationIgnored private var played = false

    init() { PlayFolder.clear() }

    /// True while the file has to be there for the TV.
    var serving: Bool { share?.serving != nil }

    /// A locked screen would stop the app in the middle of it.
    var keepsAwake: Bool {
        switch phase {
        case .converting, .sending, .waiting: true
        case .getting: fetching != nil
        default: serving
        }
    }

    var warning: String? {
        if case .video(let v) = item { v.picture.warning } else { nil }
    }

    /// A choice that is still being worked on, so it can be cancelled.
    var busy: Bool {
        switch phase {
        case .getting, .converting, .sending, .waiting: true
        default: false
        }
    }

    // MARK: - Choosing

    private func begin() -> Int {
        end()
        BrowserPlay.shared.replaced()
        item = nil
        PlayFolder.clear()
        return number
    }

    /// Lets go of whatever is going on, the file too.
    private func end() {
        number += 1
        work?.cancel()
        work = nil
        fetching?.cancel()
        fetching = nil
        watching?.cancel()
        share?.stop()
        share = nil
        played = false
        read = nil
        covering = false
        stopping = false
        keep.end()
        awake()
    }

    func pick(_ chosen: PhotosPickerItem, _ app: AppModel) {
        let mine = begin()
        // an iCloud video is downloaded first, which takes a while
        phase = .getting("Getting the Video", 0)
        let progress = chosen.loadTransferable(type: PickedMovie.self) { result in
            Task { @MainActor in
                guard mine == self.number else { return }
                self.fetching = nil
                if case .success(let movie?) = result { await self.take(movie.file, mine, app) }
                else { self.phase = .failed("The Video Did Not Load", "Check the connection for iCloud videos and the free space on this device, then choose it again.") }
            }
        }
        fetching = progress
        work = Task {
            while !Task.isCancelled, mine == number, fetching != nil {
                if case .getting(let what, _) = phase { phase = .getting(what, progress.fractionCompleted) }
                try? await Task.sleep(for: .milliseconds(200))
            }
        }
    }

    /// From the Files picker or from "Open in Visor Link".
    func open(file url: URL, _ app: AppModel) {
        // "Open in" leaves a copy of its own in the Inbox, which is ours to move
        let inbox = url.deletingLastPathComponent().lastPathComponent.hasSuffix("Inbox")
        // the file may sit in the folder that begin() clears
        let mine = begin()
        phase = .getting("Getting the File", nil)
        work = Task {
            let copy = await PlayFolder.keep(coordinated: url, move: inbox)
            guard mine == number else {
                if let copy { PlayFolder.remove(copy) }
                return
            }
            if let copy { await take(copy, mine, app) }
            else { phase = .failed("This File Could Not Be Opened", "Check the free space on this device, then choose it again.") }
        }
    }

    private func take(_ file: URL, _ mine: Int, _ app: AppModel) async {
        let name = file.lastPathComponent
        let bytes = Int64((try? file.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0)
        guard bytes > 0 else {
            phase = .failed("The Video Is Empty", "Choose another one.")
            return
        }
        let ending = PlayFile.ending(name: name, type: "")
        let picture = await PlayPicture.look(file)
        guard mine == number else { return }
        item = .video(Video(file: file, title: PlayFile.title(name), type: PlayFile.type(ending: ending),
                            urlName: PlayFile.urlName(name, ending: ending), bytes: bytes, picture: picture))
        if picture.warning == nil { send(app) } else { phase = .ready }
    }

    /// A link the person pasted or confirmed: it goes by itself.
    func paste(_ text: String, _ app: AppModel) {
        let mine = begin()
        guard let url = PlayLink.typed(text) else {
            settle(PlayableLink.none, app)
            return
        }
        work = Task { await look(url, mine, app) }
    }

    private func look(_ url: String, _ mine: Int, _ app: AppModel) async {
        var found = PlayableLink.look(url)
        if case .ask(let link) = found {
            phase = .getting("Looking at the Link", nil)
            // asks the server what a link is
            found = link.served(await LinkProbe.contentType(url))
        }
        if mine == number { settle(found, app) }
    }

    private func settle(_ look: PlayableLink.Look, _ app: AppModel) {
        switch look {
        case .ready(let link), .ask(let link):
            item = .link(link)
            send(app)
        case .no(let head, let help): phase = .failed(head, help)
        }
    }

    // MARK: - Sending

    /// Sends what is chosen. Again for Play Again, Try Again and Play Anyway.
    func send(_ app: AppModel) {
        guard let item else { return }
        work?.cancel()
        number += 1
        let mine = number
        guard app.tv != nil else {
            phase = .ready
            return
        }
        phase = .sending
        stopping = false
        self.app = app
        let before = sending
        let now = Task {
            await before?.value
            if mine == number, !Task.isCancelled { await run(item, mine, app) }
        }
        sending = now
        work = now
    }

    func errand(_ app: AppModel) -> PlayErrand {
        PlayErrand { method, path, body, timeout in await app.ask(method, path, body: body, timeout: timeout) }
    }

    private func run(_ item: Item, _ mine: Int, _ app: AppModel) async {
        if app.demo {
            phase = .playing(Play.Answer(.opened, "Playing in VLC", player: "VLC"))
            started(app)
            return
        }
        let answer = await errand(app).run(post: { await self.ask(item, mine, app) }, show: { asks in await self.show(asks, mine) })
        // cancelled: it is told how that went, unless something else is going on by now
        if number == mine + 1, answer.what == .cancelled, case .stopped = phase { phase = .stopped(answer.title, answer.help) }
        guard mine == number, !Task.isCancelled else { return }
        if answer.what == .opened {
            phase = .playing(answer)
            started(app)
        } else {
            phase = .failed(answer.title, answer.help)
            // nothing plays from here, so nothing is offered
            if !played { stopServing() }
        }
    }

    private func show(_ asks: Play.Answer, _ mine: Int) { if mine == number { phase = .waiting(asks) } }

    /// The request, with a second try where that can help.
    private func ask(_ item: Item, _ mine: Int, _ app: AppModel) async -> Play.Answer {
        var (answer, reached) = await post(item, app, mine)
        // the TV may have a new address: search once, only when nothing reached it
        if answer.what == .notFound, !reached, mine == number {
            let before = app.tv?.address
            await app.check()
            if app.tv?.address != before, mine == number { (answer, reached) = await post(item, app, mine) }
        }
        if answer.what == .badPlayer, !player.isEmpty, mine == number {
            player = ""
            (answer, _) = await post(item, app, mine)
        }
        return answer
    }

    /// One POST /play. The address of a file is put together on the connection that sends it.
    private func post(_ item: Item, _ app: AppModel, _ mine: Int) async -> (Play.Answer, reached: Bool) {
        let made: @Sendable (String, String) -> Data?
        let player: String
        switch item {
        case .video(let v):
            player = self.player
            if share == nil {
                share = PlayShare(file: v.file, name: v.urlName, type: v.type) { [weak self] in
                    Task { @MainActor in self?.idle() }
                }
            }
            let share = share!, title = v.title, type = v.type
            made = { local, tv in share.url(local: local, tv: tv).map { Play.body(url: $0, title: title, type: type, player: player) } }
        case .link(let l):
            player = l.site ? "" : self.player
            let body = Play.body(url: l.url, title: l.title, type: l.type, player: player)
            made = { _, _ in body }
        }
        let reached = Reached()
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

    private func started(_ app: AppModel) {
        guard case .video(let v) = item else { return }
        played = true
        awake()
        covering = true
        read = app.demo ? 0.35 : nil
        if app.demo { return }
        keep.begin(size: v.bytes) { [weak self] in self?.share?.serving?.delivered ?? 0 }
        watching?.cancel()
        watching = Task {
            while !Task.isCancelled {
                if let s = share?.serving, s.requests > 0 { read = Double(s.delivered) / Double(s.size) }
                try? await Task.sleep(for: .seconds(1))
            }
        }
    }

    private func awake() { UIApplication.shared.isIdleTimerDisabled = keepsAwake }

    private func stopServing() {
        watching?.cancel()
        share?.stop()
        share = nil
        played = false
        read = nil
        covering = false
        keep.end()
        awake()
    }

    private func idle() {
        guard share != nil else { return }
        stopServing()
        phase = .stopped("Sending Stopped", "Nothing asked for the video for an hour.")
    }

    /// Stops the video on the TV. The file stays there for the TV until it has answered. A second tap does not wait for that.
    func stop(_ from: AppModel? = nil) {
        guard let app = app ?? from, !app.demo, !stopping else {
            number += 1
            let silent = stopping
            stopping = false
            stopServing()
            phase = silent ? .stopped("Sending Stopped", "The TV has not answered yet. If it still plays, stop it with the TV's remote.") : .stopped("Stopped on the TV", "")
            return
        }
        number += 1
        let mine = number, before = sending
        work?.cancel()
        stopping = true
        sending = Task {
            await before?.value
            let end = await errand(app).stop()
            guard mine == number else { return }
            stopping = false
            stopServing()
            phase = .stopped(end.title, end.help)
        }
    }

    /// Cancel while something is being fetched, converted or sent. What the TV was asked already is taken back there.
    func cancel() {
        switch phase {
        case .getting:
            _ = begin()
            phase = .idle
        case .converting:
            number += 1
            work?.cancel()
            phase = .ready
        case .sending, .waiting:
            number += 1
            work?.cancel()
            stopServing()
            phase = .stopped("Cancelled", "")
        default: stop()
        }
    }

    func clear() {
        _ = begin()
        phase = .idle
    }

    /// iOS stops the app, and with it the server, a little while after it goes to the background.
    func scene(_ now: ScenePhase) {
        switch now {
        case .background where serving:
            away = true
            keep.enterBackground()
        case .active where away:
            away = false
            keep.enterForeground()
            // same port and same path, so the player can go on
            share?.reopen()
            awake()
        default: break
        }
    }

    // MARK: - Convert

    func convert(_ app: AppModel) {
        guard case .video(let v) = item else { return }
        stopServing()
        number += 1
        let mine = number
        phase = .converting(0)
        work?.cancel()
        work = Task {
            let out = await PlayConvert.run(v.file) { p in if mine == self.number { self.phase = .converting(p) } }
            guard mine == number else {
                if let out { PlayFolder.remove(out) }
                return
            }
            guard let out else {
                phase = .failed("It Could Not Be Converted", "Check the free space on this device and keep Visor Link open. Try Again plays it as it is.")
                return
            }
            // the copy of the original is ours, the converted one takes its place
            PlayFolder.remove(v.file)
            var new = v
            new.file = out
            new.type = PlayFile.type(ending: "mp4")
            new.urlName = PlayFile.urlName(out.lastPathComponent, ending: "mp4")
            new.bytes = Int64((try? out.resourceValues(forKeys: [.fileSizeKey]))?.fileSize ?? 0)
            new.picture = await PlayPicture.look(out)
            guard mine == number else { return }
            item = .video(new)
            send(app)
        }
    }

    // MARK: - The TV's players

    func loadPlayers(_ app: AppModel) async {
        if app.demo {
            menu = Play.Menu(players: [.init(name: "VLC", id: "org.videolan.vlc"), .init(name: "MX Player", id: "com.mxtech.videoplayer.ad"),
                                       .init(name: "Nova", id: "org.courville.nova")], ask: false)
            menuNote = nil
            return
        }
        guard app.tv != nil else {
            menu = nil
            menuNote = "Pair your TV to see its players."
            return
        }
        let r = await app.ask("GET", Play.path)
        if let m = Play.Menu.read(status: r?.status, data: r?.data ?? Data()) {
            menu = m
            menuNote = m.players.isEmpty ? "The TV has no video player. Install VLC, MX Player or Nova there."
                : m.ask ? "The TV is set to ask every time." : nil
        } else {
            menu = nil
            menuNote = r == nil ? TVResult.notFound.message : r?.status == 401 ? TVResult.removed.message : "The TV needs Visor 2.67 or newer."
        }
    }

    #if DEBUG
    /// For the pictures.
    func pose(_ open: String, _ app: AppModel) {
        let sample = Video(file: URL.temporaryDirectory, title: "Beach Day", type: "video/mp4", urlName: "Beach_Day.mp4", bytes: 418 << 20)
        switch open {
        case "playstopped":
            item = .video(sample)
            phase = .stopped("Sending Stopped", "The TV can no longer read the video.")
        case "playing":
            item = .video(sample)
            send(app)
        default: break
        }
    }
    #endif
}

/// Whether the request got as far as a connection.
private nonisolated final class Reached: @unchecked Sendable {
    private let lock = NSLock()
    private var got = false
    func set() { lock.withLock { got = true } }
    var value: Bool { lock.withLock { got } }
}
