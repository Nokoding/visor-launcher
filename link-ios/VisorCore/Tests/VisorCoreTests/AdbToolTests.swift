import Foundation
import Testing
@testable import VisorCore

/// A TV shell that remembers what it was asked.
private final class FakeShell {
    var services = "null", seen: [String] = [], refusePut = false, failAppops = false, breaks = false
    var lines: [String] = []

    func exec(_ wrapped: String) throws -> String {
        if breaks && seen.count >= 2 { throw AdbError.closed }
        guard let cut = wrapped.range(of: "; echo __VLEXIT__$?") else { return "no marker" }
        let c = String(wrapped[..<cut.lowerBound])
        seen.append(c)
        var out = "", code = 0
        if c == "settings get secure enabled_accessibility_services" { out = services + "\r\n" }
        else if c.hasPrefix("settings put secure enabled_accessibility_services '") {
            if !refusePut { services = String(c.split(separator: "'")[1]) }
        } else if c.hasPrefix("appops ") && failAppops { out = "Error: no such package\r\n"; code = 255 }
        return out + "__VLEXIT__\(code)\r\n"
    }

    func run(_ lists: [Setup.List], progress: (Setup.Progress) -> Void = { _ in }) async throws -> [String] {
        try await Setup.run(lists, shell: { try self.exec($0) }, log: { self.lines.append($0) }, progress: progress)
    }
}

@Suite struct AdbToolTests {
    @Test func theCommandsAreTheOnesOfSetupAll() {
        #expect(Setup.all.flatMap { $0.steps.compactMap(\.command) } == [
            "appops set com.nokoding.deck GET_USAGE_STATS allow",
            "appops get com.nokoding.deck GET_USAGE_STATS",
            "appops set com.nokoding.deck ACCESS_RESTRICTED_SETTINGS allow",
            "pm grant com.nokoding.deck android.permission.WRITE_SECURE_SETTINGS",
            "settings put secure screensaver_components com.nokoding.deck/com.nokoding.deck.DeckDream",
            "settings put secure screensaver_enabled 1",
            "settings put secure screensaver_activate_on_sleep 1",
            "cmd role add-role-holder --user 0 android.app.role.HOME com.nokoding.deck",
            "cmd package set-home-activity com.nokoding.deck/.HomeActivity",
            "cmd role get-role-holders android.app.role.HOME",
            "cmd notification allow_listener com.nokoding.deck/com.nokoding.deck.DeckNoteService",
            "appops set com.nokoding.deck TURN_SCREEN_ON allow",
        ])
        #expect(Setup.all.map(\.id) == ["access", "overlay", "display", "saver", "home", "notify"])
        for s in Setup.check.steps {
            let c = s.command!
            #expect(["settings get ", "appops get ", "pm path ", "cmd role get-role-holders"].contains { c.hasPrefix($0) })
        }
    }

    @Test func overlayKeepsTheOtherServices() async throws {
        let tv = FakeShell()
        tv.services = "com.other/.Remote:com.talk/.Back"
        #expect(try await tv.run([Setup.overlay]).isEmpty)
        #expect(tv.services == "com.other/.Remote:com.talk/.Back:com.nokoding.deck/com.nokoding.deck.PsService")
        let listed = FakeShell()
        listed.services = "x/y:com.nokoding.deck/.PsService"
        #expect(try await listed.run([Setup.overlay]).isEmpty)
        #expect(!listed.seen.contains { $0.hasPrefix("settings put secure enabled_accessibility_services") })
    }

    @Test func overlayTroubleIsReported() async throws {
        let stubborn = FakeShell()
        stubborn.services = "x/y"
        stubborn.refusePut = true
        #expect(try await stubborn.run([Setup.overlay]).count == 1)
        #expect(stubborn.lines.contains { $0.contains("did not keep the new list") })
        let odd = FakeShell()
        odd.services = "x/y;rm"
        #expect(try await odd.run([Setup.overlay]).count == 1)
        #expect(!odd.seen.contains { $0.hasPrefix("settings put secure enabled_accessibility_services") })
    }

    @Test func resultsPerStep() async throws {
        let tv = FakeShell()
        tv.failAppops = true
        var states: [Setup.State] = []
        let failed = try await tv.run([Setup.notify]) { if $0.state != .running { states.append($0.state) } }
        #expect(failed == ["allow turning the screen on"])
        #expect(states == [.done, .failed])
        #expect(tv.lines.first == "== Notifications")
        #expect(tv.lines.contains { $0.contains("exit 255") })
        states = []
        _ = try await tv.run([Setup.overlay]) { if $0.state != .running { states.append($0.state) } }
        #expect(states == [.ignored, .done])
    }

    @Test func aBrokenConnectionStopsTheRun() async {
        let tv = FakeShell()
        tv.breaks = true
        await #expect(throws: AdbError.self) { _ = try await tv.run(Setup.all) }
    }

    @Test func splitting() {
        #expect(Setup.split("hello\r\nworld\r\n__VLEXIT__3\r\n") == ("hello\nworld", 3))
        #expect(Setup.split("no marker here") == ("no marker here", -1))
    }

    @Test func terminal() {
        let t = TerminalBuffer(max: 5000)
        func feed(_ s: String) { t.append(Data(s.utf8)) }
        feed("hello\r\nworld\r\n")
        #expect(t.text == "hello\nworld\n")
        t.clear()
        feed("a\u{1b}[3")
        feed("1mb\u{1b}[0m \u{1b}]0;title\u{07}c\n")
        #expect(t.text == "ab c\n")
        t.clear()
        let euro = [UInt8]("€\n".utf8)
        t.append(Data(euro[0..<2]))
        #expect(t.text.isEmpty)
        t.append(Data(euro[2...]))
        #expect(t.text == "€\n")
        t.clear()
        feed("10%\r20%\r30%\n")
        #expect(t.text == "10%\n20%\n30%\n")
        t.clear()
        t.line("$ ls")
        feed("file1")
        t.line("[done]")
        #expect(t.text == "$ ls\nfile1\n[done]\n")
        let small = TerminalBuffer(max: 1000)
        small.append(Data((0..<400).map { "line \($0)\n" }.joined().utf8))
        #expect(small.text.unicodeScalars.count <= 1000 && small.text.hasSuffix("line 399\n") && small.text.hasPrefix("line "))
    }

    @Test func historyAndInput() {
        var h = CommandHistory(max: 3)
        for c in ["ls", "  pm list packages  ", "pm list packages", "", "a\nb", "id", "date"] { h.add(c) }
        #expect(h.items == ["pm list packages", "id", "date"])
        #expect(CommandHistory(stored: h.stored, max: 3) == h)
        #expect(AdbInput.host("192.168.1.50:37425") == nil && AdbInput.host("8.8.8.8") != nil && AdbInput.host("") != nil)
        #expect(AdbInput.port("37425") == 37425 && AdbInput.port("0") == nil && AdbInput.port("abc") == nil)
        #expect(AdbInput.code("123 456") == "123456" && AdbInput.code("12345") == nil && AdbInput.code("12345a") == nil)
        #expect(AdbInput.command("ls") == nil && AdbInput.command("  ") != nil && AdbInput.command("a\nb") != nil && AdbInput.command(String(repeating: "a", count: 1001)) != nil)
    }
}

/// A phone and a TV for the one tap. The TV's answers are the ones Visor's TvAdbRoutes gives.
private final class FakePhone: OneTap.Phone, @unchecked Sendable {
    var replies: [String: [(Int, String)]] = [:]
    var said: [String] = [], connects: [Int] = [], paired: [Int] = [], asked: [String] = [], bodies: [String: String] = [:]
    var connectWorks: Set<Int> = [], pairWorks = true, announcedConnect = 0, announcedPair = 0

    func call(_ method: String, _ path: String, body: Data?, timeout: Double) async -> Wire.Reply? {
        let key = method + " " + path
        asked.append(key)
        if let body { bodies[key] = String(decoding: body, as: UTF8.self) }
        guard var list = replies[key], let first = list.first else { return nil }
        if list.count > 1 { list.removeFirst(); replies[key] = list }
        return Wire.Reply(status: first.0, data: Data(first.1.utf8))
    }
    func publicKey() async throws -> String { "PUBLIC" }
    func checkCode() async throws -> String { "AAAA BBBB CCCC" }
    func name() async -> String { "iPad" }
    func decrypt(_ data: Data) async throws -> Data { Data("secretpass".utf8) }
    func pair(port: Int, password: String) async -> Bool { paired.append(port); return pairWorks && password == "secretpass" }
    func connect(port: Int) async -> Bool { connects.append(port); return connectWorks.contains(port) }
    func findPairPort(_ service: String) async -> Int { announcedPair }
    func findConnectPort() async -> Int { announcedConnect }
    func say(_ line: String) async { said.append(line) }
    func cancelled() async -> Bool { false }
    func sleep(seconds: Double) async {}
}

@Suite struct OneTapTests {
    private let ready = #"{"state":"ready","service":"deck-0a0b0c","secret":"AAAA","pair":40001,"connect":40002}"#

    @Test func anAllowedDeviceJustConnects() async {
        let p = FakePhone()
        p.replies["GET /adb/port"] = [(200, #"{"port":37000}"#)]
        p.connectWorks = [37000]
        let o = await OneTap(phone: p).run(mayAsk: false)
        #expect(o.result == .connected && p.asked == ["GET /adb/port"])
    }

    @Test func openingTheScreenNeverPutsACardOnTheTV() async {
        let p = FakePhone()
        p.replies["GET /adb/port"] = [(404, #"{"code":"unknown"}"#)]
        #expect(await OneTap(phone: p).run(mayAsk: false).result == .askFirst)
        #expect(p.asked == ["GET /adb/port"])
    }

    @Test func theFirstTime() async {
        let p = FakePhone()
        p.replies["GET /adb/port"] = [(404, #"{"code":"unknown"}"#)]
        p.replies["POST /adb/pair"] = [(202, #"{"id":"0123456789abcdef","check":"AAAA BBBB CCCC"}"#)]
        p.replies["GET /adb/pair/0123456789abcdef"] = [(200, #"{"state":"waiting","card":1}"#), (200, ready)]
        p.replies["POST /adb/pair/0123456789abcdef/done"] = [(200, #"{"ok":1}"#)]
        p.connectWorks = [40002]
        let o = await OneTap(phone: p).run(mayAsk: true)
        #expect(o.result == .connected)
        #expect(p.paired == [40001] && p.connects == [40002])
        #expect(p.said.first?.contains("AAAA BBBB CCCC") == true)
        #expect(p.bodies["POST /adb/pair/0123456789abcdef/done"] == #"{"ok":true}"#)
        #expect(p.bodies["POST /adb/pair"]?.contains(#""key":"PUBLIC""#) == true)
    }

    @Test func pairingThatFailsIsTold() async {
        let p = FakePhone()
        p.replies["GET /adb/port"] = [(404, #"{"code":"unknown"}"#)]
        p.replies["POST /adb/pair"] = [(202, #"{"id":"0123456789abcdef"}"#)]
        p.replies["GET /adb/pair/0123456789abcdef"] = [(200, ready)]
        p.pairWorks = false
        #expect(await OneTap(phone: p).run(mayAsk: true).result == .failed)
        #expect(p.bodies["POST /adb/pair/0123456789abcdef/done"] == #"{"ok":false}"#)
        #expect(p.connects.isEmpty)
    }

    @Test func theOtherAnswers() async {
        func run(_ replies: [String: [(Int, String)]]) async -> OneTap.Result {
            let p = FakePhone()
            p.replies = replies
            return await OneTap(phone: p).run(mayAsk: true).result
        }
        let unknown = [(404, #"{"code":"unknown"}"#)]
        #expect(await run([:]) == .noTV)
        #expect(await run(["GET /adb/port": [(401, "{}")]]) == .notPaired)
        #expect(await run(["GET /adb/port": [(404, "{}")]]) == .oldDeck)
        #expect(await run(["GET /adb/port": [(503, #"{"code":"wifioff","error":"off"}"#)]]) == .needsLab)
        #expect(await run(["GET /adb/port": unknown, "POST /adb/pair": [(429, #"{"wait":600}"#)]]) == .failed)
        let asked = [(202, #"{"id":"0123456789abcdef"}"#)]
        #expect(await run(["GET /adb/port": unknown, "POST /adb/pair": asked, "GET /adb/pair/0123456789abcdef": [(200, #"{"state":"refused"}"#)]]) == .refused)
        #expect(await run(["GET /adb/port": unknown, "POST /adb/pair": asked,
                           "GET /adb/pair/0123456789abcdef": [(200, #"{"state":"failed","code":"noadb","why":"x"}"#)]]) == .needsLab)
        #expect(await run(["GET /adb/port": unknown, "POST /adb/pair": asked]) == .failed)
    }

    @Test func noAdbOnTheTVFallsBackToItsAnnouncement() async {
        let p = FakePhone()
        p.replies["GET /adb/port"] = [(503, #"{"code":"noadb","error":"x"}"#)]
        p.announcedConnect = 41000
        p.connectWorks = [41000]
        #expect(await OneTap(phone: p).run(mayAsk: false).result == .connected)
    }
}
