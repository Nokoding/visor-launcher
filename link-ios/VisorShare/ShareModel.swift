import Observation
import UIKit
import UniformTypeIdentifiers
import VisorCore

/// Takes what was shared to the TV. A link goes there from here. A video has to be read from this device while it plays, and
/// an extension is gone in a moment, so it goes to the app. Nothing here logs a title or an address.
@MainActor @Observable
final class ShareModel {
    enum Phase: Equatable {
        case working(String)
        case waiting(Play.Answer)
        case playing(Play.Answer)
        case stopping
        /// The video waits for the app, which did not open by itself.
        case openApp
        /// The head, the help line, and whether trying again makes sense.
        case failed(String, String, again: Bool)
    }

    private(set) var phase = Phase.working("Looking at It")
    private(set) var title = ""

    @ObservationIgnored var close: () -> Void = {}
    @ObservationIgnored var open: (String) async -> Bool = { _ in false }
    @ObservationIgnored private var providers: [NSItemProvider] = []
    @ObservationIgnored private var work: Task<Void, Never>?
    @ObservationIgnored private var loading: Progress?
    /// The link, for the app when it does not work from here.
    @ObservationIgnored private var link: String?

    func start(_ shared: [NSItemProvider]) {
        providers = shared
        again()
    }

    func again() {
        phase = .working("Looking at It")
        work = Task { await run() }
    }

    private func run() async {
        let types = providers.map(\.registeredTypeIdentifiers)
        let found = SharedThing.pick(types) { name in
            guard let t = UTType(name) else { return false }
            return t.conforms(to: .movie) || t.conforms(to: .video)
        }
        guard let found else {
            phase = .failed("Nothing to Play", "Share a link or a video.", again: false)
            return
        }
        let provider = providers[found.index]
        switch found.thing {
        case .file(let type): await hand(over: provider, type)
        case .link: await play(await Self.link(provider))
        case .text: await play(await Self.text(provider))
        }
    }

    // MARK: - A video

    private func hand(over provider: NSItemProvider, _ type: String) async {
        phase = .working("Getting the Video")
        guard let box = ShareBox.here else {
            phase = .failed("Pick Visor Link Instead", "This copy of the app was signed without a shared folder. In the share sheet, tap Visor Link in place of Play on TV.", again: false)
            return
        }
        let ready = await file(provider, type, into: box)
        // cancelled: nothing may start later
        if Task.isCancelled { return box.clear() }
        guard ready, box.offer() else {
            phase = .failed("The Video Did Not Load", "Check the connection for iCloud videos and the free space on this device.", again: true)
            return
        }
        phase = .working("Opening Visor Link")
        if await open(ShareBox.link) { close() } else { phase = .openApp }
    }

    /// The file iOS hands out is gone when this call is over, so it is moved inside of it.
    private func file(_ provider: NSItemProvider, _ type: String, into box: ShareBox) async -> Bool {
        await withCheckedContinuation { done in
            loading = provider.loadFileRepresentation(forTypeIdentifier: type) { @Sendable url, _ in
                done.resume(returning: url.flatMap { try? box.put($0) } != nil)
            }
        }
    }

    // MARK: - A link

    private static func link(_ provider: NSItemProvider) async -> String {
        await withCheckedContinuation { done in
            _ = provider.loadObject(ofClass: URL.self) { @Sendable url, _ in done.resume(returning: url?.absoluteString ?? "") }
        }
    }

    private static func text(_ provider: NSItemProvider) async -> String {
        await withCheckedContinuation { done in
            _ = provider.loadObject(ofClass: String.self) { @Sendable text, _ in done.resume(returning: text ?? "") }
        }
    }

    private func play(_ said: String) async {
        guard let url = PlayLink.typed(said) else {
            phase = .failed("No Link in It", "Share a page of YouTube or Twitch, or a link to a video.", again: false)
            return
        }
        link = url
        guard let tv = PairedTV.shared(), let token = TokenStore.read() else {
            phase = .failed("No TV Yet", "Open Visor Link once and pair your TV there.", again: false)
            return
        }
        var look = PlayableLink.look(url)
        if case .ask(let asks) = look { look = asks.served(await LinkProbe.contentType(url)) }
        if Task.isCancelled { return }
        switch look {
        case .no(let head, let help): phase = .failed(head, help, again: false)
        case .ready(let link), .ask(let link): await send(link, tv, token)
        }
    }

    private func errand(_ tv: PairedTV, _ token: String) -> PlayErrand {
        PlayErrand { method, path, body, timeout in await TVClient.call(tv.address, method, path, body: body, token: token, timeout: timeout) }
    }

    private func send(_ link: PlayableLink, _ tv: PairedTV, _ token: String) async {
        title = link.title
        phase = .working("Sending to \(tv.name)")
        // no player is named: the TV takes the one it remembers
        let body = Play.body(url: link.url, title: link.title, type: link.type, player: "")
        let answer = await errand(tv, token).run(post: {
            let r = await TVClient.call(tv.address, "POST", Play.path, body: body, token: token)
            return Play.answer(status: r?.status, data: r?.data ?? Data())
        }, show: { asks in await self.show(asks) })
        switch answer.what {
        // taken back here with Cancel, and the TV knows it by now
        case .cancelled where Task.isCancelled: close()
        case .opened:
            phase = .playing(answer)
            try? await Task.sleep(for: .seconds(3))
            if !Task.isCancelled, case .playing = phase { close() }
        default: phase = .failed(answer.title, answer.help, again: true)
        }
    }

    private func show(_ asks: Play.Answer) { if !Task.isCancelled { phase = .waiting(asks) } }

    // MARK: - The buttons

    /// What was asked on the TV is taken back before this closes.
    func cancel() {
        loading?.cancel()
        work?.cancel()
        guard case .waiting = phase else {
            if case .working = phase, link != nil {
                phase = .working("Cancelling")
                closeSoon()
            } else {
                close()
            }
            return
        }
        phase = .working("Cancelling")
        closeSoon()
    }

    /// The TV may be silent. Nobody waits for that longer than a few seconds.
    private func closeSoon() {
        Task {
            try? await Task.sleep(for: .seconds(6))
            close()
        }
        let ending = work
        Task {
            await ending?.value
            close()
        }
    }

    func stop() {
        work?.cancel()
        guard let tv = PairedTV.shared(), let token = TokenStore.read() else { return close() }
        phase = .stopping
        work = Task {
            let end = await errand(tv, token).stop()
            if end.sure { close() } else { phase = .failed(end.title, end.help, again: false) }
        }
    }

    /// The app can look for the TV at a new address and offers more.
    var forApp: String? {
        guard let link, let u = link.addingPercentEncoding(withAllowedCharacters: .alphanumerics) else { return nil }
        return "visorlink://play?u=" + u
    }

    func toApp() {
        guard let forApp else { return }
        Task { if await open(forApp) { close() } else { phase = .openApp } }
    }
}
