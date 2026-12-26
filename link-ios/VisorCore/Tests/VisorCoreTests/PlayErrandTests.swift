import Foundation
import Testing
@testable import VisorCore

/// Visor 2.67's side of Play on TV, as far as the phone sees it.
private actor FakeDeck {
    enum Card { case none, choosing, opened }
    var card = Card.none
    var old = false
    private(set) var heard: [String] = []
    private var id = 0

    func call(_ method: String, _ path: String) -> Wire.Reply? {
        heard.append(method + " " + path)
        func say(_ status: Int, _ json: String) -> Wire.Reply { Wire.Reply(status: status, data: Data(json.utf8)) }
        switch (method, path) {
        case ("GET", _):
            let state = card == .choosing ? "choosing" : card == .opened ? "opened" : "cancelled"
            return say(200, #"{"v":1,"players":[],"last":{"id":\#(id),"state":"\#(state)","player":"VLC"}}"#)
        case ("DELETE", _):
            if old { return say(405, "{}") }
            guard card == .choosing else { return say(200, #"{"state":"none"}"#) }
            card = .none
            return say(200, #"{"state":"cancelled","id":7}"#)
        default:
            if old { return say(404, "{}") }
            guard card == .opened else { return say(200, #"{"state":"nothing"}"#) }
            card = .none
            return say(200, #"{"state":"stopped","how":"session","player":"VLC"}"#)
        }
    }

    func post(_ card: Card) -> Play.Answer {
        heard.append("POST /play")
        id = 7
        self.card = card
        return card == .choosing ? Play.answer(status: 202, data: Data(#"{"id":7}"#.utf8)) : Play.opened(7, "VLC")
    }

    func set(_ c: Card) { card = c }
    func getOld() { old = true }
}

private func errand(_ deck: FakeDeck) -> PlayErrand {
    PlayErrand(pause: { _ in try? await Task.sleep(for: .milliseconds(20)) }) { method, path, _, _ in await deck.call(method, path) }
}

@Suite struct PlayErrandTests {
    private func run(_ deck: FakeDeck, _ card: FakeDeck.Card, slow: Double = 0, after: Double) async -> Play.Answer {
        let e = errand(deck)
        let job = Task {
            await e.run(post: {
                if slow > 0 { try? await Task.sleep(for: .seconds(slow)) }
                return await deck.post(card)
            }, show: { _ in })
        }
        try? await Task.sleep(for: .seconds(after))
        job.cancel()
        return await job.value
    }

    @Test(.timeLimit(.minutes(1))) func opensAndWaits() async {
        let deck = FakeDeck()
        let at = await errand(deck).run(post: { await deck.post(.opened) }, show: { _ in Issue.record("nothing to show") })
        #expect(at.what == .opened)
        let other = FakeDeck()
        let job = Task { await errand(other).run(post: { await other.post(.choosing) }, show: { #expect($0.what == .choosing) }) }
        try? await Task.sleep(for: .milliseconds(150))
        await other.set(.opened)
        #expect(await job.value.player == "VLC")
        #expect(await !other.heard.contains("DELETE /play"))
    }

    @Test(.timeLimit(.minutes(1))) func cancelWhileTheTVAsks() async {
        let deck = FakeDeck()
        let a = await run(deck, .choosing, after: 0.2)
        #expect(a.what == .cancelled && a.title == "Cancelled" && a.help == "The question on the TV is gone.")
        #expect(await deck.card == .none)
        #expect(await deck.heard.count(where: { $0 == "DELETE /play" }) == 1)
    }

    /// Cancel before the TV has answered: DELETE at once and again after the answer.
    @Test(.timeLimit(.minutes(1))) func cancelBeforeTheAnswer() async {
        let deck = FakeDeck()
        let a = await run(deck, .choosing, slow: 1.5, after: 0.1)
        #expect(a.what == .cancelled)
        #expect(await deck.heard == ["DELETE /play", "POST /play", "DELETE /play"])
        #expect(await deck.card == .none)
        // it opened without asking: then it is stopped
        let quick = FakeDeck()
        let b = await run(quick, .opened, slow: 1.5, after: 0.1)
        #expect(b.title == "Stopped on the TV")
        #expect(await quick.heard == ["DELETE /play", "POST /play", "POST /play/stop"])
        #expect(await quick.card == .none)
    }

    @Test(.timeLimit(.minutes(1))) func anOldDeckIsSaidPlainly() async {
        let deck = FakeDeck()
        await deck.getOld()
        let a = await run(deck, .choosing, after: 0.2)
        #expect(a.what == .cancelled && a.help.contains("Not Now"))
        #expect(await errand(deck).stop().title == "Stop It on the TV")
    }

    @Test func stopAnswers() {
        func say(_ s: Int?, _ j: String = "{}") -> Play.End { Play.stopped(status: s, data: Data(j.utf8)) }
        #expect(say(200, #"{"state":"stopped","how":"closed","player":"VLC"}"#) == Play.End(.stopped, "Stopped on the TV", "Visor closed VLC."))
        #expect(say(200, #"{"state":"withdrawn"}"#).what == .cancelled)
        #expect(say(200, #"{"state":"nothing"}"#).what == .nothing)
        #expect(say(200, #"{"state":"still","player":"MX Player"}"#).help.contains("MX Player"))
        for odd in [say(nil), say(404), say(405), say(401), say(500), say(200, "junk")] { #expect(!odd.sure && !odd.help.isEmpty) }
        #expect(Play.answer(status: 409, data: Data(#"{"error":"cancelled"}"#.utf8)).what == .cancelled)
        #expect(LinkLog.words("POST", Play.stopPath) == "Stop on the TV" && LinkLog.words("DELETE", Play.path) == "Take back Play on TV")
        #expect(String(decoding: Play.stopBody, as: UTF8.self) == #"{"v":1}"#)
    }
}
