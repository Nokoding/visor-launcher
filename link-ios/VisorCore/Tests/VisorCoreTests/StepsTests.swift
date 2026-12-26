import Foundation
import Testing
@testable import VisorCore

/// A TV that answers from a script.
private final class FakeTV: TVSteps.Phone, @unchecked Sendable {
    private let lock = NSLock()
    private var answers: [String: [Wire.Reply?]]
    private(set) var asked: [String] = []

    init(_ answers: [String: [(Int, String)?]]) {
        self.answers = answers.mapValues { $0.map { $0.map { Wire.Reply(status: $0.0, data: Data($0.1.utf8)) } } }
    }

    /// The last answer of a route repeats.
    func call(_ method: String, _ path: String, timeout: Double, most: Int) async -> Wire.Reply? {
        lock.withLock {
            let key = method + " " + path
            asked.append(key)
            guard var list = answers[key], let first = list.first else { return Wire.Reply(status: 404, data: Data(#"{"error":"no such route"}"#.utf8)) }
            if list.count > 1 { list.removeFirst(); answers[key] = list }
            return first
        }
    }
    func sleep(seconds: Double) async {}
}

private let run = "5b0e9a1f3c7d42aa"
private let started: (Int, String) = (202, #"{"run":"5b0e9a1f3c7d42aa","id":"setup.mic","state":"running"}"#)

@Suite struct StepsTests {
    @Test func list() throws {
        let data = Data(#"""
        {"v":1,"deck":"2.65","allowed":false,"adb":"unpaired","run":"","new":true,"steps":[
          {"id":"tv.picture","group":"fix","title":"TAKE A TV PICTURE","about":"One picture.","shell":false,"allow":true,"ok":false,"why":"notallowed","whyText":"Allow this phone on the TV first","gives":"image","tv":""},
          {"id":"test.play","group":"tests","title":"PLAY TEST","about":"A clip.","ok":true,"gives":"text","tv":"NOT RUN YET","extra":1},
          {"id":"../x","group":"tests","title":"BAD"},
          {"id":"test.play","group":"tests","title":"TWICE"},
          "junk",
          {"id":"later.one","group":"later"},
          {"id":"setup.mic","group":"setup","title":"MICROPHONE"}]}
        """#.utf8)
        let l = try #require(TVStepList.read(data))
        #expect(l.deck == "2.65" && !l.allowed && l.adb == "unpaired" && l.steps.count == 4)
        #expect(l.groups.map(\.title) == ["Tests", "Setup", "Fix and Report", "More"])
        #expect(l.groups[0].steps[0].title == "Play Test" && l.groups[0].steps[0].tv == "NOT RUN YET")
        #expect(l.groups[2].steps[0].why == "notallowed" && l.groups[2].steps[0].gives == "image")
        #expect(l.groups[3].steps[0].title == "later.one")
        #expect(TVStepList.read(Data("{}".utf8)) == nil && TVStepList.read(Data("x".utf8)) == nil)
    }

    @Test(arguments: [("IPHONE ALERTS TEST", "iPhone Alerts Test"), ("TAKE A TV PICTURE", "Take a TV Picture"), ("CONNECT VISOR'S ADB", "Connect Visor's ADB"),
                      ("MOUSE AND KEYBOARD CHECK", "Mouse and Keyboard Check"), ("Already Fine", "Already Fine")])
    func titles(_ from: String, _ to: String) { #expect(TVSteps.titleCase(from) == to) }

    @Test func oldTV() async {
        #expect(await TVSteps(phone: FakeTV([:])).load() == .old)
        #expect(await TVSteps(phone: FakeTV(["GET /steps": [nil]])).load() == .trouble(.noAnswer))
        #expect(await TVSteps(phone: FakeTV(["GET /steps": [(401, #"{"error":"unpaired"}"#)]])).load() == .trouble(.unpaired))
        #expect(await TVSteps(phone: FakeTV(["GET /steps": [(200, "nope")]])).load() == .trouble(.badAnswer))
        #expect(TVSteps.tooOld.words.contains("2.67"))
    }

    @Test func runsToTheEnd() async throws {
        let tv = FakeTV(["POST /steps/setup.mic": [started],
                         "GET /steps/run/\(run)": [(200, #"{"state":"running"}"#), nil,
                                                   (200, #"{"state":"done","code":"","text":"SET AND CHECKED","lines":["MICROPHONE: SET AND CHECKED"]}"#)]])
        let out = try #require(await TVSteps(phone: tv).run("setup.mic"))
        #expect(out.run == run && out.end.state == "done" && out.end.text == "SET AND CHECKED" && out.end.lines.count == 1)
        #expect(tv.asked.count == 4)
    }

    @Test func failures() async throws {
        func end(_ answers: [String: [(Int, String)?]], _ id: String = "setup.mic") async -> TVStepRun? {
            await TVSteps(phone: FakeTV(answers)).run(id)?.end
        }
        let post = "POST /steps/setup.mic", get = "GET /steps/run/\(run)"
        let unpaired = try #require(await end([post: [(503, #"{"error":"Visor never paired its own ADB","code":"adbunpaired"}"#)]]))
        #expect(unpaired.state == "failed" && unpaired.code == "adbunpaired" && unpaired.text == "Visor never paired its own ADB. Tap Start Pairing.")
        #expect(await end([post: [(403, "")]])?.code == "403")
        #expect(await end([post: [nil]])?.code == "noanswer")
        #expect(await end([post: [(202, #"{"run":"../../x"}"#)]])?.code == "badanswer")
        #expect(await end([post: [started], get: [(404, #"{"code":"gone"}"#)]])?.code == "gone")
        #expect(await end([post: [started], get: [nil]])?.code == "noanswer")
        #expect(await end([post: [started], get: [(200, #"{"state":"running"}"#)]])?.code == "timeout")
        let failed = try #require(await end([post: [started], get: [(200, #"{"state":"failed","code":"noadb","text":"The reconnect failed"}"#)]]))
        #expect(failed.text == "The reconnect failed. Tap Connect Visor's ADB, then Run again.")
        #expect(await end(["POST /steps/deck.restart": [started], get: [(404, "")]], "deck.restart")?.state == "done")
        #expect(await end([:], "no/such")?.code == "badanswer")
    }

    @Test func allow() async {
        let id = "9f2c51a0c4d94b7e"
        let card: (Int, String) = (202, #"{"id":"9f2c51a0c4d94b7e","code":"4F1A 09C2","state":"waiting"}"#)
        func ask(_ answers: [String: [(Int, String)?]]) async -> (TVSteps.Allowed, [String]) {
            let got = Cards()
            let a = await TVSteps(phone: FakeTV(answers)).allow { got.add($0) }
            return (a, got.all)
        }
        #expect(await ask(["POST /steps/allow": [(200, #"{"state":"allowed"}"#)]]).0 == .allowed)
        let ok = await ask(["POST /steps/allow": [card], "GET /steps/allow/\(id)": [(200, #"{"state":"waiting"}"#), (200, #"{"state":"allowed"}"#)]])
        #expect(ok.0 == .allowed && ok.1 == ["4F1A 09C2"])
        for (answer, code) in [(#"{"state":"refused"}"#, "refused"), (#"{"state":"expired"}"#, "expired"), (#"{"state":"failed","code":"nocard","why":"The TV could not show the card"}"#, "nocard")] {
            guard case .no(let why) = await ask(["POST /steps/allow": [card], "GET /steps/allow/\(id)": [(200, answer)]]).0 else { Issue.record("allowed"); continue }
            #expect(why.code == code)
        }
        for (status, code) in [(409, "busy"), (429, "wait"), (404, "oldtv"), (401, "unpaired")] {
            guard case .no(let why) = await ask(["POST /steps/allow": [(status, #"{"wait":30}"#)]]).0 else { Issue.record("allowed"); continue }
            #expect(why.code == code)
        }
    }

    @Test func files() async {
        let png = Wire.Reply(status: 200, data: Data([0x89, 0x50, 0x4E, 0x47, 1]))
        struct One: TVSteps.Phone {
            let reply: Wire.Reply
            func call(_ method: String, _ path: String, timeout: Double, most: Int) async -> Wire.Reply? { most > TVSteps.mostFile ? reply : nil }
            func sleep(seconds: Double) async {}
        }
        #expect(await TVSteps(phone: One(reply: png)).file(of: run, gives: "image") == png.data)
        #expect(await TVSteps(phone: One(reply: png)).file(of: run, gives: "zip") == nil)
        #expect(await TVSteps(phone: One(reply: png)).file(of: "../x", gives: "image") == nil)
        #expect(TVSteps.fileName("deck-report-20261226-000512.zip", gives: "zip") == "deck-report-20261226-000512.zip")
        #expect(TVSteps.fileName("../../.ssh", gives: "zip") == "visor-report.zip")
        #expect(TVSteps.fileName("x.exe", gives: "image") == "tv-picture.png")
    }

    @Test func reportNames() {
        // two empty files, stored, as a zip writer lays them out
        var zip = Data(), list = Data()
        func le(_ v: Int, _ n: Int) -> Data { Data((0..<n).map { UInt8((v >> (8 * $0)) & 0xFF) }) }
        for name in ["report.txt", "linklog.txt"] {
            let at = zip.count, n = Data(name.utf8)
            zip += le(0x0403_4b50, 4) + Data(count: 22) + le(n.count, 2) + le(0, 2) + n
            list += le(0x0201_4b50, 4) + Data(count: 24) + le(n.count, 2) + Data(count: 12) + le(at, 4) + n
        }
        let start = zip.count
        zip += list + le(0x0605_4b50, 4) + Data(count: 4) + le(2, 2) + le(2, 2) + le(list.count, 4) + le(start, 4) + le(0, 2)
        #expect(ZipPeek.names(in: zip) == ["report.txt", "linklog.txt"])
        #expect(ZipPeek.names(in: Data("PK nothing".utf8)).isEmpty && ZipPeek.names(in: Data()).isEmpty)
    }

    @Test func log() {
        var log = LinkLog()
        log.add("GET", "/steps", status: 200, ms: 1)
        log.add("GET", "/steps/run/\(run)", status: 200, ms: 1)
        log.add("GET", "/steps/allow/\(run)", status: 200, ms: 1)
        log.add("POST", "/steps/setup.mic", status: 202, ms: 1)
        log.add("POST", "/steps/allow", status: 202, ms: 1)
        #expect(log.lines.map(\.what) == ["Ask to be allowed for TV steps", "Run a TV step", "Read the TV steps"])
    }
}

private final class Cards: @unchecked Sendable {
    private let lock = NSLock()
    private var list: [String] = []
    func add(_ s: String) { lock.withLock { list.append(s) } }
    var all: [String] { lock.withLock { list } }
}

@Suite struct AdbTroubleTests {
    @Test func everyFailureSaysWhatToTap() {
        let kinds: [AdbError.Kind] = [.other, .unreachable, .timeout, .closed, .tls, .notTLS, .wrongCode, .blocked]
        for kind in kinds {
            for doing in [AdbTrouble.Doing.pairing, .connecting, .running] {
                let t = AdbTrouble.from(AdbError("Something.", kind), doing)
                #expect(t.words.localizedCaseInsensitiveContains("tap "), "\(t.words)")
                #expect(t.code.hasPrefix("A-"))
            }
        }
        #expect(AdbTrouble.from(AdbError.stopped, .connecting).code == "A-STOP")
        #expect(AdbTrouble.from(CancellationError(), .running).code == "A-APP")
        #expect(AdbTrouble.from(AdbError("x", .blocked), .connecting).words.contains("Local Network"))
    }
}

@Suite struct GuideTests {
    @Test func theTVsGuide() async throws {
        let json = #"""
        {"v":1,"ready":false,"current":"wireless","steps":[
         {"id":"allow","title":"ALLOW THIS PHONE","say":"Press OK.","button":"ASK THE TV","do":"allow","state":"done","page":"Visor","row":"OK"},
         {"id":"wireless","title":"WIRELESS DEBUGGING","say":"Turn it on.","button":"OPEN IT ON THE TV","do":"wireless","state":"failed","code":"wifioff","why":"Android did not keep it on.","page":"Developer options","row":"Wireless debugging"}]}
        """#
        let g = try #require(TVGuide.read(Data(json.utf8)))
        #expect(g.now?.id == "wireless" && g.progress == 0.5)
        #expect(g.now?.button == "Open It on the TV" && g.now?.title == "Wireless Debugging" && g.now?.code == "wifioff")
        let done = try #require(TVGuide.read(Data(#"{"ready":true,"current":"","steps":[]}"#.utf8)))
        #expect(done.now == nil && done.progress == 1)
        #expect(TVGuide.read(Data("{}".utf8)) == nil)
    }

    @Test func talking() async {
        let tv = FakeTV(["GET /steps/setup": [(200, #"{"ready":true,"steps":[]}"#)], "POST /steps/setup/pair": [(202, #"{"ok":1}"#)],
                         "POST /steps/setup/connect": [(403, #"{"error":"Not allowed","code":"notallowed"}"#)]])
        let steps = TVSteps(phone: tv)
        guard case .guide(let g) = await steps.guide() else { Issue.record("no guide"); return }
        #expect(g.ready)
        #expect(await steps.guideDo("pair") == nil)
        #expect(await steps.guideDo("connect")?.code == "notallowed")
        #expect(await steps.guideDo("../x")?.code == "badanswer")
        #expect(await TVSteps(phone: FakeTV([:])).guide() == .trouble(TVSteps.tooOld))
    }

    @Test func whenItOpens() {
        #expect(TVGuide.opens(why: "adbunpaired") && !TVGuide.opens(why: "android") && TVGuide.opens(failed: "noadb") && !TVGuide.opens(failed: "check"))
    }

    @Test func alertsResume() {
        #expect(AlertsGuide.resume(saved: 0, tvLine: "") == .show)
        #expect(AlertsGuide.resume(saved: 2, tvLine: "NOT RUN YET") == .pair)
        #expect(AlertsGuide.resume(saved: 2, tvLine: "WORKS OVER BLUETOOTH LE, 3 ALERTS") == .test)
        #expect(AlertsGuide.resume(saved: 4, tvLine: "WORKS OVER BLUETOOTH LE, 3 ALERTS") == .done)
        #expect(AlertsGuide.resume(saved: 1, tvLine: "WORKS OVER CLASSIC BLUETOOTH, 1 ALERT") == .show)
    }
}

@Suite struct AdbRefusedKeyTests {
    /// A TV that closes as soon as TLS stands.
    private struct Shut: AdbTransport {
        func read(_ count: Int, timeout: Double) async throws -> Data { throw AdbError.closed }
        func write(_ data: Data) async throws {}
        func close() {}
    }

    @Test func closedRightAfterTLSMeansTheKey() async {
        for (upgraded, kind) in [(true, AdbError.Kind.tls), (false, .closed)] {
            do {
                _ = try await AdbSession.open(Shut(), upgraded: upgraded)
                Issue.record("opened")
            } catch {
                #expect((error as? AdbError)?.kind == kind)
            }
        }
        let words = AdbTrouble.from(AdbError("x", .tls), .connecting).words
        #expect(words.contains("Pair With Code"))
    }
}
