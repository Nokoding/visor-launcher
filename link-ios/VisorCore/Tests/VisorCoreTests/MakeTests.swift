import Foundation
import Testing
@testable import VisorCore
#if canImport(Darwin)
import AVFAudio
import CoreGraphics
import Darwin
import ImageIO
#else
import Glibc
#endif

/// Answers one request on this computer and keeps what it was sent.
final class OneShot: @unchecked Sendable {
    let port: Int
    private(set) var got = Data()
    private let finished = DispatchSemaphore(value: 0)

    init(_ answer: String, hold: Bool = false) {
        #if canImport(Darwin)
        let own = socket(AF_INET, SOCK_STREAM, 0)
        #else
        let own = socket(AF_INET, Int32(SOCK_STREAM.rawValue), 0)
        #endif
        var a = sockaddr_in()
        a.sin_family = sa_family_t(AF_INET)
        a.sin_addr.s_addr = inet_addr("127.0.0.1")
        var n = socklen_t(MemoryLayout<sockaddr_in>.size)
        withUnsafeMutablePointer(to: &a) { p in
            p.withMemoryRebound(to: sockaddr.self, capacity: 1) { s in
                _ = bind(own, s, n)
                _ = listen(own, 1)
                _ = getsockname(own, s, &n)
            }
        }
        port = Int(UInt16(bigEndian: a.sin_port))
        // the app may hang up before the answer is out, which must not end the test run
        _ = signal(SIGPIPE, SIG_IGN)
        Thread.detachNewThread { [self] in
            let c = accept(own, nil, nil)
            var b = [UInt8](repeating: 0, count: 65536)
            while !whole() {
                let k = recv(c, &b, b.count, 0)
                if k <= 0 { break }
                got.append(contentsOf: b[0..<k])
            }
            if hold { Thread.sleep(forTimeInterval: 3) }
            // in two pieces, the way a network does it
            let out = Array(answer.utf8), half = out.count / 2
            _ = out.withUnsafeBytes { send(c, $0.baseAddress!, half, 0) }
            Thread.sleep(forTimeInterval: 0.02)
            _ = out.withUnsafeBytes { send(c, $0.baseAddress! + half, out.count - half, 0) }
            _ = close(c)
            _ = close(own)
            finished.signal()
        }
    }

    private func whole() -> Bool {
        guard let gap = got.range(of: Data("\r\n\r\n".utf8)) else { return false }
        let head = String(decoding: got[..<gap.lowerBound], as: UTF8.self)
        let n = head.components(separatedBy: "\r\n").first { $0.hasPrefix("Content-Length: ") }.flatMap { Int($0.dropFirst(16)) } ?? 0
        return got.count - gap.upperBound >= n
    }
    func text() -> String { finished.wait(); return String(decoding: got, as: UTF8.self) }
}

@Suite struct WireTests {
    @Test func roundTrip() {
        let s = OneShot("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 11\r\n\r\n{\"ok\":true}")
        let r = Wire.send(TVAddress(loopback: s.port), "POST", "/note", headers: ["X-Visor-Token": "abc"], body: .data(Data("hello".utf8)), timeout: 5)
        #expect(r == Wire.Reply(status: 200, data: Data("{\"ok\":true}".utf8)))
        let got = s.text()
        #expect(got.hasPrefix("POST /note HTTP/1.1\r\nHost: 127.0.0.1:\(s.port)\r\n") && got.contains("X-Visor-Token: abc\r\n") && got.hasSuffix("\r\n\r\nhello"))
    }

    @Test func file() throws {
        let u = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        let big = Data((0..<300_000).map { UInt8($0 % 251) })
        try big.write(to: u)
        let s = OneShot("HTTP/1.1 507 X\r\n\r\nfull")
        var parts: [Double] = []
        let r = Wire.send(TVAddress(loopback: s.port), "PUT", "/packs/x/theme", body: .file(u), timeout: 5) { parts.append($0) }
        #expect(r?.status == 507 && r?.data == Data("full".utf8))
        #expect(parts.last == 1 && parts == parts.sorted() && parts.count > 3)
        _ = s.text()
        #expect(s.got.suffix(big.count) == big)
    }

    @Test func nobody() { #expect(Wire.send(TVAddress(loopback: 1), "GET", "/ping", timeout: 1, connect: 1) == nil) }

    @Test func tooSlow() {
        let s = OneShot("HTTP/1.1 200 OK\r\n\r\n", hold: true)
        #expect(Wire.send(TVAddress(loopback: s.port), "GET", "/ping", timeout: 1) == nil)
    }

    @Test func stopped() {
        let s = OneShot("HTTP/1.1 200 OK\r\n\r\n", hold: true), stop = Wire.Stop(), start = Date()
        Thread.detachNewThread { Thread.sleep(forTimeInterval: 0.2); stop.now() }
        #expect(Wire.send(TVAddress(loopback: s.port), "GET", "/ping", timeout: 10, stop: stop) == nil)
        #expect(Date().timeIntervalSince(start) < 2)
    }

    @Test func badLines() {
        let a = TVAddress(host: "192.168.1.20")!
        #expect(Wire.head(a, "GET", "/ping", ["X": "a\r\nY: b"], length: 0, hasBody: false) == nil)
        #expect(Wire.head(a, "GET", "ping", [:], length: 0, hasBody: false) == nil)
        #expect(Wire.parse(Data("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n0".utf8), ended: true) == nil)
        #expect(Wire.parse(Data("nonsense\r\n\r\n".utf8), ended: true) == nil)
        #expect(Wire.parse(Data("HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nabc".utf8), ended: true) == nil)
    }
}

@Suite struct SlotTests {
    @Test func names() {
        #expect(Slot.allSounds.count == 23)
        #expect(Slot("sound.wheel_tick")?.title == "Wheel Tick" && Slot("sound.note")?.title == "Notification")
        #expect(Slot("icon.com.netflix.ninja")?.title == "Netflix" && Slot("icon.com.some.app")?.title == "com.some.app")
        for bad in ["sound.boom", "icon.", "icon..a", "icon.a/b", "icon.a..b", "theme2", "wallpaper.video", ""] { #expect(Slot(bad) == nil) }
        #expect(Slot.wallpaper.ending("JPEG") == "jpg" && Slot.wallpaper.ending("heic") == nil)
        for a in TVApp.known { #expect(Slot.icon(a.package) != nil) }
    }

    @Test func packNames() {
        for good in ["Night Drive", "a", "9.b-c_d"] { #expect(MyPack.validName(good)) }
        for bad in ["", " a", "a..b", "ä", "a/b", String(repeating: "a", count: 25)] { #expect(!MyPack.validName(bad)) }
        #expect((0..<50).allSatisfy { _ in Preset(id: MyPack.newID(), name: "", bytes: 0, favorite: false, active: false, slots: []).isUsable })
    }

    @Test func record() throws {
        var p = MyPack(id: "a1b2c3d4e5f6", name: "Night Drive")
        p.files["sound.note"] = .init(ending: "wav", bytes: 100, label: "ding.wav")
        p.files["theme"] = .init(ending: "json", bytes: 50, label: "t.json")
        #expect(try JSONDecoder().decode(MyPack.self, from: JSONEncoder().encode(p)) == p)
        #expect(p.bytes == 150 && p.summary == "Sounds and theme" && p.slots.map(\.raw) == ["sound.note", "theme"])
    }

    func tv(_ p: [Preset], used: Int64 = 0, most: Int = 8) -> PackState { PackState(budget: 1000, used: used, maxPresets: most, active: "", presets: p, zip: 1) }
    func on(_ id: String, _ bytes: Int64, fav: Bool = false, active: Bool = false, slots: [String] = [], used: Int64 = 0) -> Preset {
        Preset(id: id, name: id, bytes: bytes, favorite: fav, active: active, slots: slots, used: used)
    }

    @Test func plan() {
        var p = MyPack(id: "a1b2c3d4e5f6", name: "x")
        p.files["theme"] = .init(ending: "json", bytes: 400, label: "")
        #expect(SendPlan(tv([]), p).fits)
        #expect(SendPlan(tv([on(p.id, 300, slots: ["theme", "sound.note"])], used: 900), p).fits)
        #expect(SendPlan(tv([on(p.id, 300, slots: ["theme", "sound.note"])], used: 900), p).stale == ["sound.note"])
        let full = SendPlan(tv([on("b", 200, active: true, used: 1), on("c", 200, used: 9), on("d", 200, used: 5), on("e", 200, fav: true)], used: 800), p)
        #expect(!full.fits && full.goes.map(\.id) == ["d"] && full.short == 200)
        #expect(SendPlan(tv([on("b", 100), on("e", 900, fav: true)], used: 1000), p).goes.isEmpty)
        let places = SendPlan(tv([on("b", 10), on("c", 10, used: 3)], used: 20, most: 2), p)
        #expect(places.needsPlace && places.goes.map(\.id) == ["b"])
    }
}

@Suite struct PrepareTests {
    let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    init() throws { try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true) }
    func put(_ name: String, _ d: Data) throws -> URL { let u = folder.appendingPathComponent(name); try d.write(to: u); return u }

    @Test func themes() throws {
        let good = ##"{"format":1,"colors":{"accent":"#FF2E97","accent2":"22E3FF","background":"#000000","panel":"#111111","text":"#FFFFFF"}}"##
        #expect(try Prepare.file(put("t.json", Data(good.utf8)), for: .theme, in: folder).ending == "json")
        #expect(Prepare.themeProblem(Data(good.replacingOccurrences(of: "22E3FF", with: "22E3F").utf8))?.contains("accent2") == true)
        #expect(Prepare.themeProblem(Data(good.replacingOccurrences(of: ":1,", with: ":2,").utf8)) != nil)
        #expect(Prepare.themeProblem(Data("[]".utf8)) != nil)
        #expect(throws: Prepare.Problem.self) { try Prepare.file(put("big.json", Data(count: 9000)), for: .theme, in: folder) }
    }

    @Test func models() {
        #expect(Prepare.modelProblem(Data("v 0 0 0\nv 1 0 0\nv 0 1 0\nv 0 0 1\nf 1 2 3\n".utf8)) == nil)
        #expect(Prepare.modelProblem(Data("hello".utf8)) != nil && Prepare.modelProblem(Data([0, 1, 2])) != nil)
    }

    @Test func numbers() {
        #expect(Prepare.bitrate(call: false, channels: 2, seconds: 10) == 128_000 && Prepare.bitrate(call: true, channels: 1, seconds: 30) == 96_000)
        #expect(Prepare.fit(3840, 2160, into: 1920, 1080) == (1920, 1080) && Prepare.fit(100, 50, into: 1920, 1080) == (100, 50) && Prepare.fit(3000, 4000, into: 1920, 1080) == (810, 1080))
    }

    @Test func smallSoundStays() throws {
        let d = try Prepare.file(put("a.wav", Data(count: 1000)), for: Slot("sound.note")!, in: folder)
        #expect(d.ending == "wav" && d.bytes == 1000)
    }

    #if canImport(AVFAudio)
    /// A wav with a tone in it.
    static func wav(seconds: Double, rate: Int, channels: Int) -> Data {
        let frames = Int(seconds * Double(rate)), bytes = frames * channels * 2
        func le(_ v: Int, _ n: Int) -> Data { Data((0..<n).map { UInt8(v >> (8 * $0) & 255) }) }
        var d = Data("RIFF".utf8) + le(36 + bytes, 4) + Data("WAVEfmt ".utf8) + le(16, 4) + le(1, 2) + le(channels, 2) + le(rate, 4)
        d += le(rate * channels * 2, 4) + le(channels * 2, 2) + le(16, 2) + Data("data".utf8) + le(bytes, 4)
        for i in 0..<frames {
            let v = Int(8000 * sin(Double(i) * 440 * 2 * .pi / Double(rate))) & 0xffff
            for _ in 0..<channels { d.append(UInt8(v & 255)); d.append(UInt8(v >> 8)) }
        }
        return d
    }

    @Test(arguments: [(30.0, 48_000, 2, "sound.note", 10.0), (20.0, 96_000, 1, "sound.call", 20.0), (40.0, 22_050, 1, "sound.select", 10.0)])
    func sounds(seconds: Double, rate: Int, channels: Int, slot: String, long: Double) throws {
        let s = Slot(slot)!
        let d = try Prepare.file(put("a\(rate).wav", Self.wav(seconds: seconds, rate: rate, channels: channels)), for: s, in: folder)
        let f = try AVAudioFile(forReading: d.url)
        #expect(d.ending == "m4a" && d.bytes < s.cap && d.bytes > 10_000)
        #expect(abs(Double(f.length) / f.processingFormat.sampleRate - long) < 0.3)
        #expect(f.processingFormat.sampleRate <= 44_100)
    }

    @Test func notASound() { #expect(throws: Prepare.Problem.self) { try Prepare.file(put("x.flac", Data("no sound".utf8)), for: Slot("sound.note")!, in: folder) } }

    func shot(_ w: Int, _ h: Int, type: String, turned: Int = 1) throws -> URL {
        let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
        c.setFillColor(red: 1, green: 0.2, blue: 0.6, alpha: 1)
        c.fill(CGRect(x: 0, y: 0, width: w, height: h / 2))
        let u = folder.appendingPathComponent(UUID().uuidString), out = CGImageDestinationCreateWithURL(u as CFURL, type as CFString, 1, nil)!
        CGImageDestinationAddImage(out, c.makeImage()!, [kCGImagePropertyOrientation: turned] as CFDictionary)
        #expect(CGImageDestinationFinalize(out))
        return u
    }
    func size(_ u: URL) -> [Int] {
        let p = CGImageSourceCopyPropertiesAtIndex(CGImageSourceCreateWithURL(u as CFURL, nil)!, 0, nil) as! [CFString: Any]
        return [p[kCGImagePropertyPixelWidth] as! Int, p[kCGImagePropertyPixelHeight] as! Int]
    }

    @Test func pictures() throws {
        let wide = try Prepare.file(shot(4000, 2250, type: "public.jpeg"), for: .wallpaper, in: folder)
        #expect(wide.ending == "jpg" && size(wide.url) == [1920, 1080])
        // held upright: stored on its side with a note to turn it
        let tall = try Prepare.file(shot(4000, 3000, type: "public.jpeg", turned: 6), for: .wallpaper, in: folder)
        #expect(size(tall.url) == [810, 1080])
        let icon = try Prepare.file(shot(1000, 500, type: "public.png"), for: Slot.icon("com.netflix.ninja")!, in: folder)
        #expect(icon.ending == "png" && size(icon.url) == [384, 192])
        let small = try Prepare.file(shot(200, 200, type: "public.png"), for: Slot.icon("com.netflix.ninja")!, in: folder)
        #expect(small.how == "Sent as it is" && size(small.url) == [200, 200])
    }
    #endif
}

@Suite struct GitHubTests {
    @Test func releases() throws {
        let json = Data(#"""
        [{"html_url":"https://github.com/a/b/1","draft":false,"body":"x","assets":[{"name":"visor-launcher-v2.61.apk"},{"name":"visor-link-v9.apk"}]},
         {"html_url":"https://github.com/a/b/2","draft":true,"body":"","assets":[{"name":"visor-link-v9.ipa"}]},
         {"html_url":"https://github.com/a/b/3","draft":false,"prerelease":true,"body":"","assets":[{"name":"visor-link-v8.ipa"}]},
         {"html_url":"https://github.com/a/b/4","draft":false,"body":"Intro\n\n## Visor on the TV\n- no\n\n## Visor Link for iPhone and iPad\n\n- **One**\n- Two\n\n## Check the files\n- no","assets":[{"name":"visor-launcher-v2.67.apk"},{"name":"visor-link-v1.17.apk"},{"name":"visor-link-v1.17.ipa"},{"name":"SHA256SUMS.txt"}]},
         {"html_url":"https://github.com/a/b/5","draft":false,"body":null,"assets":[{"name":"visor-link-v1.9.ipa"}]}]
        """#.utf8)
        let answer = try #require(AppRelease.newest(json))
        let r = try #require(answer)
        #expect(r.version == "1.17" && r.notes == ["One", "Two"] && r.page.absoluteString.hasSuffix("/4"))
        #expect(r.update(for: "1.17") == nil && r.update(for: "1.18") == nil && r.update(for: "1.9")?.version == "1.17")
        #expect(AppRelease.newest(Data("{}".utf8)) == nil)
        let none = try #require(AppRelease.newest(Data("[]".utf8)))
        #expect(none == nil)
        #expect(AppRelease.isNewer("1.20", than: "1.17") && AppRelease.isNewer("2.0", than: "1.17") && !AppRelease.isNewer("0.3", than: "0.3.0") && !AppRelease.isNewer("1.9", than: "1.17"))
        for bad in ["visor-link-v1.17-beta.ipa", "visor-link-ios-v0.12.ipa", "visor-link-v1.17.apk", "visor-link-v.ipa"] { #expect(AppRelease.version(ofFile: bad) == nil) }
    }

    @Test func aPageElsewhereIsNotOpened() throws {
        let json = Data(#"[{"html_url":"https://github.com.evil.com/a","assets":[{"name":"visor-link-v9.ipa"}]}]"#.utf8)
        let answer = try #require(AppRelease.newest(json))
        #expect(answer == nil)
    }

    @Test func log() {
        var l = LinkLog()
        l.add("PUT", "/packs/a1b2c3d4e5f6/icon.com.secret.app", status: 200, ms: 5)
        l.add("GET", "/spotify/begin/1234", status: 200, ms: 5)
        l.add("GET", "/ping", status: 200, ms: 12)
        l.add("GET", "/ping", status: 0, ms: 5000)
        #expect(l.lines.map(\.what) == ["Ping", "Ping", "Send an icon"] && l.times() == [12])
        for _ in 0..<300 { l.add("GET", "/ping", status: 200, ms: 1) }
        #expect(l.lines.count == LinkLog.most && l.times().count == 20)
    }
}
