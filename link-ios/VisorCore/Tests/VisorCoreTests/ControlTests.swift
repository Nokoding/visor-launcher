import Foundation
import Testing
@testable import VisorCore

private func data(_ hex: String) -> Data {
    Control.bytes(hex, hex.utf8.count / 2)!
}

private func hex(_ d: Data) -> String { d.map { String(format: "%02x", $0) }.joined() }

private let token = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"

@Suite struct ControlTests {
    @Test func keyIsTheContracts() {
        let key = Control.key(token: token, salt: data("00112233445566778899aabbccddeeff"), session: data("a1a2a3a4a5a6a7a8"))
        #expect(hex(key) == "3f081644415fea3382183bfc5f85ee645cd4e2e84c5e11d51bcd062780be476e")
    }

    @Test func messages() {
        #expect(hex(ControlMessage.move(10, -3)) == "01000afffd")
        #expect(hex(ControlMessage.keyboard(open: true)) == "0901")
        #expect(hex(ControlMessage.bye(1)) == "0801")
        #expect(hex(ControlMessage.ping(0x01020304)) == "0701020304")
        #expect(hex(ControlMessage.button(.right, down: true)) == "020201")
        #expect(hex(ControlMessage.scroll(vertical: -120, horizontal: 40_000)) == "03ff887fff")
        #expect(hex(ControlMessage.key(Keys.enter, down: false)) == "04002800")
        #expect(hex(ControlMessage.media(.home, down: true)) == "06022301")
        #expect(hex(ControlMessage.media(.volumeDown, down: false)) == "0600ea00")
    }

    @Test func longTextIsCutBetweenLetters() {
        let parts = ControlMessage.text(String(repeating: "é", count: 600) + "a")
        #expect(parts.map(\.count) == [1001, 202])
        #expect(parts.allSatisfy { $0.first == 5 && String(data: $0.dropFirst(), encoding: .utf8) != nil })
        #expect(ControlMessage.text("").isEmpty)
    }

    @Test func usKeys() {
        func stroke(_ c: Character) -> [Int]? { Keys.stroke(for: c).map { [Int($0.usage), $0.shift ? 1 : 0] } }
        #expect(stroke("a") == [0x04, 0])
        #expect(stroke("Z") == [0x1D, 1])
        #expect(stroke("1") == [0x1E, 0])
        #expect(stroke("0") == [0x27, 0])
        #expect(stroke("!") == [0x1E, 1])
        #expect(stroke(")") == [0x27, 1])
        #expect(stroke("?") == [0x38, 1])
        #expect(stroke("\\") == [0x31, 0])
        #expect(stroke("~") == [0x35, 1])
        #expect(stroke("\"") == [0x34, 1])
        #expect(stroke("\n") == [0x28, 0])
        #expect(stroke("\t") == [0x2B, 0])
        #expect(stroke("é") == nil)
        #expect(stroke("’") == nil)
        for c in (32...126).map({ Character(UnicodeScalar($0)!) }) { #expect(Keys.stroke(for: c) != nil) }
    }

    @Test func typing() {
        let a = Keys.type("A", textWorks: true)
        #expect(a.messages.map(hex) == ["0400e101", "04000401", "04000400", "0400e100"])
        #expect(!a.lost)
        // what has no key goes as text, in its place
        let mixed = Keys.type("aé€b", textWorks: true)
        #expect(mixed.messages.map(hex) == ["04000401", "04000400", "05c3a9e282ac", "04000501", "04000500"])
        let no = Keys.type("é", textWorks: false)
        #expect(no.messages.isEmpty && no.lost)
        // a paste goes in one piece, or key by key when the TV takes no text
        #expect(Keys.type("hello there", textWorks: true).messages.count == 1)
        #expect(Keys.type("hello there", textWorks: false).messages.count == 22)
    }

    @Test func answers() {
        let yes = Data(#"{"port":41000,"session":"a1a2a3a4a5a6a7a8","salt":"00112233445566778899aabbccddeeff","mouse":true,"keyboard":true,"text":false}"#.utf8)
        guard case .session(let s) = Control.answer(status: 200, data: yes) else {
            Issue.record("no session")
            return
        }
        #expect(s.port == 41000 && s.session == data("a1a2a3a4a5a6a7a8") && s.salt.count == 16 && s.mouse && s.keyboard && !s.text)
        #expect(Control.answer(status: 200, data: Data(#"{"port":0,"session":"a1","salt":"00"}"#.utf8)) == .unreadable)
        #expect(Control.answer(status: 202, data: Data()) == .asking)
        #expect(Control.answer(status: 403, data: Data()) == .refused)
        #expect(Control.answer(status: 409, data: Data()) == .busy)
        #expect(Control.answer(status: 503, data: Data(#"{"code":"noadb","error":"x"}"#.utf8)) == .noADB)
        #expect(Control.answer(status: 503, data: Data(#"{"code":"nohid","error":"x"}"#.utf8)) == .notAllowed)
        #expect(Control.answer(status: 404, data: Data()) == .oldDeck)
        #expect(Control.answer(status: 401, data: Data()) == .unpaired)
        #expect(Control.answer(status: nil, data: Data()) == .noAnswer)
        #expect(Control.Answer.oldDeck.words?.contains("2.67") == true)
        #expect(Control.Answer.noADB.words?.contains("Visor Setup → System → ADB Lab") == true)
    }

    @Test func askingStopsAfterSixty() {
        var a = Control.Asking()
        for i in 1..<60 {
            #expect(a.take(.asking) == nil)
            #expect(a.cardIsUp == (i >= 2))
        }
        #expect(a.take(.asking) == .neverAnswered)
        var b = Control.Asking()
        #expect(b.take(.busy) == .busy)
    }

    @Test func slowMovementIsKept() {
        var p = PointerFeel()
        var total = 0
        for _ in 0..<10 { total += p.move(dx: 0.3, dy: 0, dt: 1.0 / 60).x }
        #expect(total == 3)   // 10 × 0.3 × 1.3
        var fast = PointerFeel(), slow = PointerFeel()
        #expect(fast.move(dx: 20, dy: 0, dt: 1.0 / 120).x > 2 * slow.move(dx: 20, dy: 0, dt: 0.05).x - 20)
        #expect(PointerFeel.gain(3000) > PointerFeel.gain(400) && PointerFeel.gain(10_000) == PointerFeel.gain(20_000))
        var twice = PointerFeel(speed: 2)
        #expect(twice.move(dx: 3, dy: -3, dt: 0.05) == (7, -7))
        #expect(p.move(dx: .nan, dy: 1, dt: 0.01) == (0, 0))
    }

    @Test func scrollFollowsTheFingers() {
        var s = ScrollFeel()
        #expect(s.move(dx: 0, dy: 30) == (120, 0))
        #expect(s.move(dx: 30, dy: 0) == (0, -120))
        var total = 0
        for _ in 0..<8 { total += s.move(dx: 0, dy: -0.1).vertical }
        #expect(total == -3)
    }

    @Test func gyro() {
        var g = GyroFeel()
        let flat = (x: 0.0, y: 0.0, z: -1.0), portrait = (x: 1.0, y: 0.0, z: 0.0)
        // a resting hand
        #expect(g.move(rate: (0.02, 0, -0.02), gravity: flat, right: portrait, dt: 0.02) == (0, 0))
        // the top turns right: clockwise from above
        let right = g.move(rate: (0, 0, -1), gravity: flat, right: portrait, dt: 0.02)
        #expect(right.x > 10 && right.y == 0)
        // the top tips up: the pointer goes up
        let up = g.move(rate: (1, 0, 0), gravity: flat, right: portrait, dt: 0.02)
        #expect(up.y < -10 && up.x == 0)
        // held upright, turning about its own long side is turning right or left
        let upright = g.move(rate: (0, -1, 0), gravity: (0, -1, 0), right: portrait, dt: 0.02)
        #expect(upright.x > 10 && upright.y == 0)
        #expect(g.move(rate: (1, 1, 1), gravity: (0, 0, 0), right: portrait, dt: 0.02) == (0, 0))
    }

    /// The device's own axes as the hand sees them, for each way to hold it: the same hand movement, the same pointer movement.
    @Test func gyroHeldAnyWay() {
        // a vector of the hand (right, up on the screen, towards the face) in the device's axes
        func device(_ v: GyroFeel.Vector, _ t: ScreenTurn) -> GyroFeel.Vector {
            let r = t.right, up = (x: -r.y, y: r.x)
            return (v.x * r.x + v.y * up.x, v.x * r.y + v.y * up.y, v.z)
        }
        // leaning back a little, and flat like a remote
        for down in [(x: 0.0, y: -0.9, z: -0.4), (x: 0.0, y: -0.1, z: -1.0)] {
            for t in ScreenTurn.allCases {
                func moved(_ hand: GyroFeel.Vector) -> (x: Int, y: Int) {
                    var g = GyroFeel()
                    return g.move(rate: device(hand, t), gravity: device(down, t), picture: t, dt: 0.02)
                }
                let length = (down.y * down.y + down.z * down.z).squareRoot()
                let right = moved((0, down.y / length, down.z / length))
                #expect(right.x > 10 && right.y == 0, "\(t)")
                let up = moved((1, 0, 0))
                #expect(up.y < -10 && up.x == 0, "\(t)")
            }
        }
        #expect(ScreenTurn(gravity: (0, -1, 0)) == .upright && ScreenTurn(gravity: (0, 1, 0)) == .upsideDown)
        // the top edge at the left means that the right edge is up, so the weight pulls to the left edge
        #expect(ScreenTurn(gravity: (-1, 0, 0)) == .topLeft && ScreenTurn(gravity: (0.8, 0.1, -0.5)) == .topRight)
        #expect(ScreenTurn(gravity: (0.1, -0.2, -1)) == nil && ScreenTurn(gravity: (0.7, -0.7, 0)) == nil)
    }

    @Test func howThePictureSits() {
        #expect(ScreenTurn(stepRight: 100, 0) == .upright && ScreenTurn(stepRight: -100, 0) == .upsideDown)
        #expect(ScreenTurn(stepRight: 0, 100) == .topLeft && ScreenTurn(stepRight: 0.001, -100) == .topRight)
        #expect(ScreenTurn(stepRight: 0, 0) == nil && ScreenTurn(stepRight: 5, 5) == nil && ScreenTurn(stepRight: .nan, 1) == nil)
        #expect(ScreenTurn.picture(nil, nil) == .upright && ScreenTurn.picture(.upright, .topLeft) == .topLeft && ScreenTurn.picture(.topRight, nil) == .topRight)
    }

    @Test func turningTheDeviceDoesNotJump() {
        var g = GyroFeel()
        let flat = (x: 0.0, y: -0.1, z: -1.0)
        #expect(g.move(rate: (0, 0, -1), gravity: flat, picture: .topLeft, dt: 0.02).x > 10)
        // on its side now: a rest, then on in the new axes
        var still = 0
        while still < 100, g.move(rate: (0, 1, 0), gravity: (0.9, 0, -0.4), picture: .topLeft, dt: 0.02) == (0, 0) { still += 1 }
        #expect(still > 5 && still < 40)
        let up = g.move(rate: (0, 1, 0), gravity: (0.9, 0, -0.4), picture: .topLeft, dt: 0.02)
        #expect(up.y < -10 && up.x == 0)
        // laid flat it stays what it was
        let same = g.move(rate: (0, 1, 0), gravity: (0, 0, -1), picture: .upright, dt: 0.02)
        #expect(same.y < -10 && same.x == 0)
    }

    @Test func fieldsOnTheTV() {
        #expect(TVField(data("0a0105")) == TVField(on: true, kind: .password) && TVField(data("0a0000")) == TVField(on: false))
        #expect(TVField(data("0a0109"))?.kind == .unknown)
        #expect(TVField(data("0a01")) == nil && TVField(data("0a0200")) == nil && TVField(data("0701020304")) == nil)
        #expect(String(decoding: Control.request(focus: true), as: UTF8.self) == #"{"v":1,"focus":true}"#)
        let yes = #"{"port":4000,"session":"a1a2a3a4a5a6a7a8","salt":"00112233445566778899aabbccddeeff","focus":true}"#
        guard case .session(let s) = Control.answer(status: 200, data: Data(yes.utf8)) else { Issue.record("no session"); return }
        #expect(s.focus)
    }

    @Test func theKeyboardFollowsTheField() {
        let text = TVField(on: true, kind: .text), off = TVField(on: false)
        var k = FieldKeyboard()
        #expect(k.tv(text) == .open)
        k.changed(open: true)
        #expect(k.tv(TVField(on: true, kind: .number)) == .none && k.kind == .number)
        #expect(k.tv(off) == .close)
        k.changed(open: false)
        // closed by hand: not until the next field
        #expect(k.tv(text) == .open)
        k.changed(open: true)
        k.changed(open: false)
        #expect(k.tv(TVField(on: true, kind: .search)) == .none)
        #expect(k.back() == .none)
        #expect(k.tv(off) == .none && k.tv(text) == .open)
        // opened by hand: stays when the field goes
        var own = FieldKeyboard()
        own.changed(open: true)
        #expect(own.tv(text) == .none && own.tv(off) == .none)
        // leaving the app is no hand
        var away = FieldKeyboard()
        _ = away.tv(text)
        away.changed(open: true)
        away.left()
        away.changed(open: false)
        #expect(away.back() == .open)
        // switched off
        var not = FieldKeyboard(follows: false)
        #expect(not.tv(text) == .none && not.kind == .text)
    }

    @Test func movesAreCollected() {
        var o = Outbox()
        o.move(3, 1)
        o.move(2, -4)
        #expect(o.take(now: 10)?.map(hex) == ["010005fffd"])
        o.move(1, 1)
        #expect(o.take(now: 10.005) == nil)   // not yet, 90 a second
        #expect(abs((o.due(now: 10.005) ?? 0) - (10 + 1.0 / 90)) < 1e-9)
        o.move(1, 1)
        #expect(o.take(now: 10.02)?.map(hex) == ["0100020002"])
        // a click keeps its place between two moves
        o.move(1, 0)
        o.add(ControlMessage.button(.left, down: true))
        o.move(0, 1)
        #expect(o.take(now: 11)?.map(hex) == ["0100010000", "020101", "0100000001"])
        // keys alone do not wait
        o.add(ControlMessage.keyboard(open: true))
        #expect(o.take(now: 11.0001) != nil)
        o.move(70_000, 0)
        #expect(o.take(now: 12)?.count == 3)
        o.scroll(60, 0)
        o.scroll(60, 0)
        #expect(o.take(now: 13)?.map(hex) == ["0300780000"])
    }

    @Test func everythingIsLetGo() {
        var o = Outbox()
        o.add(ControlMessage.button(.left, down: true))
        o.add(ControlMessage.key(Keys.shift, down: true))
        o.add(ControlMessage.key(Keys.enter, down: true))
        o.add(ControlMessage.key(Keys.enter, down: false))
        o.add(ControlMessage.keyboard(open: true))
        _ = o.take(now: 1)
        o.finish()
        #expect(o.take(now: 2)?.map(hex) == ["020100", "0400e100", "0900", "0800"])
    }

    @Test func moveAndTap() {
        var t = Touches()
        #expect(t.began(1, x: 100, y: 100, at: 0) == [])
        #expect(t.moved(1, x: 103, y: 100, at: 0.01) == [])   // inside the slop
        #expect(t.moved(1, x: 110, y: 100, at: 0.02) == [])   // leaves it, no jump
        #expect(t.moved(1, x: 114, y: 98, at: 0.03).count == 1)
        #expect(t.ended(1, at: 0.04) == [])
        _ = t.began(2, x: 10, y: 10, at: 1)
        #expect(t.ended(2, at: 1.1) == [.click(.left)])
        _ = t.began(3, x: 10, y: 10, at: 3)
        #expect(t.ended(3, at: 3.6) == [])   // too long for a tap
    }

    @Test func twoFingers() {
        var t = Touches()
        _ = t.began(1, x: 100, y: 100, at: 0)
        _ = t.began(2, x: 160, y: 100, at: 0.02)
        #expect(t.ended(1, at: 0.15) == [])
        #expect(t.ended(2, at: 0.16) == [.click(.right)])

        _ = t.began(1, x: 100, y: 100, at: 1)
        _ = t.began(2, x: 160, y: 100, at: 1)
        _ = t.moved(1, x: 100, y: 120, at: 1.02)
        #expect(t.moved(2, x: 160, y: 120, at: 1.02) == [.scroll(dx: 0, dy: 10)])
        #expect(t.moved(1, x: 100, y: 130, at: 1.04) == [.scroll(dx: 0, dy: 5)])
        _ = t.ended(2, at: 1.1)
        // the finger left over moves nothing
        #expect(t.moved(1, x: 100, y: 160, at: 1.12) == [])
        #expect(t.ended(1, at: 1.2) == [])
    }

    @Test func doubleTap() {
        var t = Touches()
        _ = t.began(1, x: 10, y: 10, at: 0)
        #expect(t.ended(1, at: 0.1) == [.click(.left)])
        _ = t.began(2, x: 10, y: 10, at: 0.2)
        #expect(t.ended(2, at: 0.3) == [.click(.left)])
        _ = t.began(3, x: 10, y: 10, at: 0.4)
        #expect(!t.waitsToDrag)
    }

    @Test func tapThenMoveDrags() {
        var t = Touches()
        _ = t.began(1, x: 10, y: 10, at: 0)
        _ = t.ended(1, at: 0.1)
        _ = t.began(2, x: 10, y: 10, at: 0.2)
        #expect(t.moved(2, x: 30, y: 10, at: 0.25) == [.down(.left)])
        #expect(t.moved(2, x: 35, y: 10, at: 0.26).count == 1)
        #expect(t.isDragging)
        #expect(t.ended(2, at: 0.5) == [.up(.left)])
    }

    @Test func tapThenHoldDrags() {
        var t = Touches()
        _ = t.began(1, x: 10, y: 10, at: 0)
        _ = t.ended(1, at: 0.1)
        _ = t.began(2, x: 10, y: 10, at: 0.2)
        #expect(t.waitsToDrag)
        #expect(t.tick(at: 0.3) == [])
        #expect(t.tick(at: 0.45) == [.down(.left)])
        #expect(t.cancelled() == [.up(.left)])
        // without a tap before it, resting a finger does nothing
        _ = t.began(3, x: 10, y: 10, at: 5)
        #expect(t.tick(at: 6) == [])
    }
}

#if canImport(CryptoKit)
/// The frames need AES-GCM, so these run on the Mac.
@Suite struct ControlFrameTests {
    private let key = data("3f081644415fea3382183bfc5f85ee645cd4e2e84c5e11d51bcd062780be476e")
    private let up0 = "00156e34179f3c71960a301109c3a136a7a8cecf76fbb7", up1 = "0012de51f8c1f07b41fc3a30eda247f42915cd4a"
    private let down2 = "0013f1ac20ecdf097775c7c614686da4066ad62a50"
    private let down0 = "0015c49285f3b1f6c691c248052b2fd097388fbad838d3", down1 = "0012852d884fb2d37c497096499a560ff6267221"

    @Test func theContractsFramesBothWays() throws {
        var up = ControlFrames(key: key, .toTV), down = ControlFrames(key: key, .toPhone)
        #expect(hex(try up.seal(data("01000afffd"))) == up0)
        #expect(hex(try up.seal(data("0901"))) == up1)
        #expect(hex(try down.seal(data("0701020304"))) == down0)
        #expect(hex(try down.seal(data("0801"))) == down1)
        var tv = ControlFrames(key: key, .toTV), phone = ControlFrames(key: key, .toPhone)
        #expect(hex(try tv.open(data(String(up0.dropFirst(4))))) == "01000afffd")
        #expect(hex(try tv.open(data(String(up1.dropFirst(4))))) == "0901")
        #expect(hex(try phone.open(data(String(down0.dropFirst(4))))) == "0701020304")
        #expect(hex(try phone.open(data(String(down1.dropFirst(4))))) == "0801")
        #expect(TVField(try phone.open(data(String(down2.dropFirst(4))))) == TVField(on: true, kind: .password))
    }

    @Test func whatDoesNotOpen() {
        var wrong = ControlFrames(key: key, .toPhone), late = ControlFrames(key: key, .toTV), short = ControlFrames(key: key, .toTV)
        #expect(throws: (any Error).self) { try wrong.open(data(String(up0.dropFirst(4)))) }
        #expect(throws: (any Error).self) { try late.open(data(String(up1.dropFirst(4)))) }
        #expect(throws: (any Error).self) { try short.open(Data(count: 16)) }
        #expect(throws: (any Error).self) { try short.seal(Data(count: 1025)) }
    }
}
#endif
