import SwiftUI
import UniformTypeIdentifiers
import VisorCore

enum AppTab: String { case tv, packs, settings }

/// The screens that open from the TV tab.
enum TVRoute: Hashable { case play, spotify, alerts }

/// Apple: one sheet at a time.
enum AppSheet: Identifiable {
    case pair(PairLink?)
    case zip(PickedZip)
    /// A pack made here, by its id.
    case send(String)

    var id: String {
        switch self {
        case .pair: "pair"
        case .zip(let z): z.id.uuidString
        case .send(let id): "send" + id
        }
    }
}

@MainActor @Observable
final class AppModel {
    enum Link: Equatable {
        case checking, connected
        case trouble(String)
    }

    private(set) var tv: PairedTV?
    private(set) var link = Link.checking
    var tab = AppTab.tv
    var tvPath: [TVRoute] = []
    /// The row of Settings that is open, and what was opened from its page.
    var settingsPage: SettingsRoute?
    var settingsPath: [SettingsRoute] = []
    /// The app icon in use, nil for the one it came with.
    var iconName: String? = UIApplication.shared.alternateIconName
    let play = PlayCenter()
    let steps = StepsModel()
    var sheet: AppSheet?
    /// A zip from another app that could not be taken.
    var openProblem: String?

    private(set) var log = LinkLog()

    let demo: Bool
    /// For the pictures: the screen to open first.
    private(set) var demoOpen: String?
    private static let key = "tv"

    init() {
        #if DEBUG
        let args = ProcessInfo.processInfo.arguments
        demo = args.contains("--demo")
        if let i = args.firstIndex(of: "--open"), i + 1 < args.count { demoOpen = args[i + 1] }
        if let i = args.firstIndex(of: "--tab"), i + 1 < args.count { tab = AppTab(rawValue: args[i + 1]) ?? .tv }
        #else
        demo = false
        #endif
        if demo {
            tv = PairedTV(name: "Living Room TV", address: TVAddress(host: "192.168.1.50")!)
            link = .connected
            for ms in [21, 14, 12, 35, 13, 11, 16, 12] { log.add("GET", "/ping", status: 200, ms: ms) }
            log.add("GET", "/packs", status: 200, ms: 18)
            log.add("POST", "/note", status: 200, ms: 24)
        } else if let data = UserDefaults.standard.data(forKey: Self.key), TokenStore.read() != nil {
            tv = try? JSONDecoder().decode(PairedTV.self, from: data)
        }
        if !demo { PairedTV.share(tv) }
        if !demo, let old = try? Data(contentsOf: Self.logFile), let l = try? JSONDecoder().decode(LinkLog.self, from: old) { log = l }
    }

    /// The camera opened the TV's QR code, another app shared a zip or a video, or a Shortcut handed over a link. Any web
    /// page could open a visorlink: address, so nothing pairs and no such link is sent before a tap.
    func open(_ url: URL) {
        if ShareBox.isLink(url.absoluteString) {
            takeShared()
        } else if url.isFileURL, PlayFile.isVideoName(url.lastPathComponent) || UTType(filenameExtension: url.pathExtension)?.conforms(to: .movie) == true {
            showPlay()
            // the person shared this file to the TV: it goes by itself
            play.open(file: url, self)
        } else if let link = PlayLink.fromAppLink(url.absoluteString) {
            showPlay()
            play.covering = false
            play.offered = link
        } else if url.isFileURL {
            tab = .packs
            Task { await offer(zip: url) }
        } else if let link = PairLink(url.absoluteString) {
            sheet = .pair(link)
        }
    }

    /// The share extension left a video. It was shared to the TV, so it goes by itself. Also looked for whenever the app
    /// comes to the front, in case iOS did not let the extension open it.
    func takeShared() {
        guard !demo, let box = ShareBox.here, let file = box.waiting() else { return }
        // out of the box first, so it is taken once. A folder named Inbox is ours to move from
        let folder = URL.temporaryDirectory.appending(path: UUID().uuidString + "-Inbox", directoryHint: .isDirectory)
        let mine = folder.appending(path: file.lastPathComponent)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let moved = (try? FileManager.default.moveItem(at: file, to: mine)) != nil
        box.clear()
        guard moved else { return }
        showPlay()
        play.open(file: mine, self)
    }

    private func showPlay() {
        sheet = nil
        tab = .tv
        tvPath = [.play]
    }

    func offer(zip url: URL) async {
        if let z = await PickedZip.take(url) { sheet = .zip(z) } else { openProblem = "This file could not be opened." }
    }

    func pair(address: TVAddress, name: String, code: String) async -> TVResult {
        let start = ContinuousClock.now
        let (result, token) = await TVClient.pair(address: address, code: code)
        note("POST", "/pair", result == .ok ? 200 : result == .notFound ? 0 : 400, since: start)
        // cancelled while the TV was answering: nothing is kept
        if Task.isCancelled { return .notFound }
        guard result == .ok, let token else { return result }
        guard TokenStore.write(token) else { return .badAnswer }
        let shown = TVName.clean(name)
        let new = PairedTV(name: shown.isEmpty ? "TV" : shown, address: address)
        keep(new)
        link = .connected
        steps.forgetSetup()
        return .ok
    }

    func check() async {
        guard !demo, let tv, let token = TokenStore.read() else { return }
        if link != .connected { link = .checking }
        if await ping(tv.address, token) || link != .trouble(TVResult.notFound.message) { return }
        // the router may have given it a new address
        guard let a = await TVFinder.address(named: tv.name), a != tv.address, self.tv == tv else { return }
        if await ping(a, token) { keep(PairedTV(name: tv.name, address: a)) }
    }

    @discardableResult private func ping(_ a: TVAddress, _ token: String) async -> Bool {
        let start = ContinuousClock.now
        let r = await TVClient.call(a, "GET", "/ping", token: token)
        note("GET", "/ping", r?.status ?? 0, since: start)
        settle(r.map { .forToken(status: $0.status) } ?? .notFound)
        return link == .connected
    }

    /// Typed by hand. The pairing stays.
    func move(to a: TVAddress) async {
        guard let tv else { return }
        keep(PairedTV(name: tv.name, address: a))
        link = .checking
        await check()
    }

    private func keep(_ new: PairedTV) {
        UserDefaults.standard.set(try? JSONEncoder().encode(new), forKey: Self.key)
        tv = new
        PairedTV.share(new)
    }

    func clearLog() {
        log.clear()
        try? FileManager.default.removeItem(at: Self.logFile)
    }

    private func note(_ method: String, _ path: String, _ status: Int, since: ContinuousClock.Instant) {
        log.add(method, path, status: status, ms: Int((ContinuousClock.now - since) / .milliseconds(1)))
        try? JSONEncoder().encode(log).write(to: Self.logFile)
    }

    private static let logFile = URL.applicationSupportDirectory.appending(path: "linklog.json")

    func sendTest() async -> TVResult {
        if demo { return .ok }
        guard TokenStore.read() != nil, let body = try? Messages.testNote(now: .now) else { return .removed }
        return await ask("POST", "/note", body: body).map { .forToken(status: $0.status) } ?? .notFound
    }

    /// A request to the paired TV. Nil when it did not answer.
    func ask(_ method: String, _ path: String, body: Data? = nil, headers: [String: String] = [:], timeout: Double = 8) async -> TVClient.Reply? {
        guard let tv, let token = TokenStore.read() else { return nil }
        let start = ContinuousClock.now
        let r = await TVClient.call(tv.address, method, path, body: body, token: token, headers: headers, timeout: timeout)
        // cut off here, which says nothing about the TV
        if r == nil, Task.isCancelled { return nil }
        note(method, path, r?.status ?? 0, since: start)
        if r == nil { settle(.notFound) } else if r?.status == 401 { settle(.removed) } else { settle(.ok) }
        return r
    }

    /// A request with an empty body that may take longer or bring more, for Visor's one tap jobs.
    func ask(_ method: String, _ path: String, timeout: Double, most: Int, quiet: Bool = false) async -> TVClient.Reply? {
        guard let tv, let token = TokenStore.read() else { return nil }
        let start = ContinuousClock.now
        let r = await TVClient.call(tv.address, method, path, token: token, timeout: timeout, most: most)
        if !quiet { note(method, path, r?.status ?? 0, since: start) }
        // a step that was cancelled here says nothing about the TV
        if Task.isCancelled { return r }
        if r == nil { settle(.notFound) } else if r?.status == 401 { settle(.removed) } else { settle(.ok) }
        return r
    }

    func ask(_ method: String, _ path: String, made: @escaping @Sendable (String, String) -> Data?) async -> TVClient.Reply? {
        guard let tv, let token = TokenStore.read() else { return nil }
        let start = ContinuousClock.now
        let r = await TVClient.call(tv.address, method, path, token: token, made: made)
        note(method, path, r?.status ?? 0, since: start)
        if r == nil { settle(.notFound) } else if r?.status == 401 { settle(.removed) } else { settle(.ok) }
        return r
    }

    func send(file: URL, _ path: String, headers: [String: String], progress: @escaping @Sendable (Double) -> Void) async -> TVClient.Reply? {
        guard let tv, let token = TokenStore.read() else { return nil }
        let start = ContinuousClock.now
        let r = await TVClient.send(file: file, to: tv.address, path, token: token, headers: headers, progress: progress)
        note("PUT", path, r?.status ?? 0, since: start)
        return r
    }

    private func settle(_ result: TVResult) {
        switch result {
        case .ok: link = .connected
        case .removed: unpair()
        default: link = .trouble(result.message)
        }
    }

    /// Only this device forgets. The TV keeps its entry until it is removed there.
    func unpair() {
        TokenStore.clear()
        UserDefaults.standard.removeObject(forKey: Self.key)
        PairedTV.share(nil)
        tv = nil
        link = .checking
        steps.forgetSetup()
    }

    /// Goes to a page of Settings from another tab.
    func openSettings(_ page: SettingsRoute, then path: [SettingsRoute] = []) {
        settingsPage = page
        settingsPath = path
        tab = .settings
    }

    /// How far this device's alerts are set up, for the rows that lead there.
    func alertsState(saved: Int) -> String {
        AlertsGuide.resume(saved: saved, tvLine: steps.step("test.iphone")?.tv ?? "") == .done ? "Set up" : "Not set up"
    }
}
