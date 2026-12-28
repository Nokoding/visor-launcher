import Foundation
import Testing
@testable import VisorCore
#if canImport(Darwin)
import Darwin
#else
import Glibc
#endif

@Suite struct PlayLinkTests {
    @Test func linkInText() {
        #expect(PlayLink.first(in: "Look: https://youtu.be/dQw4w9WgXcQ?t=3.") == "https://youtu.be/dQw4w9WgXcQ?t=3")
        #expect(PlayLink.first(in: "(see http://a.example/x_(1).mp4) and https://b.example") == "http://a.example/x_(1).mp4")
        #expect(PlayLink.first(in: "HTTPS://A.EXAMPLE/V.MP4") == "HTTPS://A.EXAMPLE/V.MP4")
        #expect(PlayLink.first(in: "file:///etc/passwd ftp://y javascript:alert(1)") == nil)
        #expect(PlayLink.first(in: "https://user:pw@example.com/a.mp4") == nil)
        #expect(PlayLink.first(in: "no link") == nil)
        #expect(PlayLink.typed("  youtu.be/abcdefg ") == "https://youtu.be/abcdefg")
        #expect(PlayLink.typed("hello there.") == nil && PlayLink.typed("file://a.b") == nil && PlayLink.typed(".hidden") == nil)
    }

    @Test func kinds() {
        for u in ["https://www.youtube.com/shorts/abc", "https://m.youtube.com/watch?v=x", "https://clips.twitch.tv/x"] { #expect(PlayLink.kind(u) == .site) }
        for u in ["https://notyoutube.com/x", "https://youtube.com.evil.example/x", "https://a.example/watch?f=a.mp4", "https://a.mp4"] { #expect(PlayLink.kind(u) == .unknown) }
        #expect(PlayLink.kind("https://www.netflix.com/watch/1") == .protected)
        #expect(PlayLink.kind("https://a.example/film.mkv?token=1") == .direct && PlayLink.kind("https://a.example/live/index.m3u8") == .direct)
        #expect(PlayLink.pathType("https://a.example/x.mpd") == PlayFile.dash)
    }

    @Test func served() {
        let u = "https://a.example/x"
        #expect(PlayLink.served(contentType: "text/html; charset=utf-8", url: u) == nil)
        #expect(PlayLink.served(contentType: "video/webm", url: u) == "video/webm")
        #expect(PlayLink.served(contentType: "application/vnd.apple.mpegurl", url: u) == PlayFile.hls)
        #expect(PlayLink.served(contentType: "application/octet-stream", url: u + ".mp4") == "video/mp4")
        #expect(PlayLink.served(contentType: "application/octet-stream", url: u) == nil && PlayLink.served(contentType: "", url: u) == nil)
        #expect(PlayLink.name(of: "https://a.example/d/My%20Film.mp4?x=1") == "My Film" && PlayLink.name(of: "https://a.example/") == "")
    }

    @Test func fromAShortcut() {
        #expect(PlayLink.fromAppLink("visorlink://play?u=https%3A%2F%2Fyoutu.be%2Fabcdefg%3Ft%3D3") == "https://youtu.be/abcdefg?t=3")
        #expect(PlayLink.fromAppLink("visorlink://play?u=https://youtube.com/watch?v=abcdefg&t=3") == "https://youtube.com/watch?v=abcdefg&t=3")
        for bad in ["visorlink://pair?u=https://a.example", "visorlink://play?u=file:///x", "visorlink://play?u=", "visorlink://play?u=hello%20https://a.example",
                    "https://play?u=https://a.example", "visorlink://play?u=javascript%3Aalert(1)"] {
            #expect(PlayLink.fromAppLink(bad) == nil)
        }
    }

    @Test func names() {
        #expect(PlayFile.ending(name: "Film.MKV", type: "video/mp4") == "mkv" && PlayFile.ending(name: "1000012345", type: "video/quicktime") == "mov")
        #expect(PlayFile.ending(name: "", type: "") == "mp4")
        #expect(PlayFile.type(given: "video/*", ending: "mkv") == "video/x-matroska" && PlayFile.type(given: "video/mp4; codecs=x", ending: "mov") == "video/mp4")
        #expect(PlayFile.title("/a/x/My Film.mp4") == "My Film" && PlayFile.title("a\u{202E}b\nc.mp4") == "ab c" && PlayFile.title("") == "Video")
        #expect(PlayFile.title(String(repeating: "x", count: 500)).count == 200)
        #expect(PlayFile.urlName("My Film (2024) ü.mp4", ending: "mp4") == "My_Film_2024.mp4")
        #expect(PlayFile.urlName("../..", ending: "mp4") == "video.mp4" && PlayFile.urlName("日本.mkv", ending: "mkv") == "video.mkv")
        #expect(PlayFile.urlName("x y?z#w%20&.mp4", ending: "mp4").isPlain(and: "._-"))
    }

    @Test func bitDepth() {
        var main = [UInt8](repeating: 0, count: 23)
        main[0] = 1; main[1] = 1; main[17] = 0xF8; main[18] = 0xF8
        var main10 = main
        main10[1] = 2; main10[17] = 0xFA; main10[18] = 0xFA
        #expect(!PlayFile.tenBit(hvcC: Data(main)) && PlayFile.tenBit(hvcC: Data(main10)) && !PlayFile.tenBit(hvcC: Data()))
        #expect(PlayFile.tenBit(avcC: Data([1, 110])) && !PlayFile.tenBit(avcC: Data([1, 100])) && !PlayFile.tenBit(avcC: Data([1])))
    }

    @Test func pictures() {
        typealias P = PlayFile.Picture
        #expect(P(width: 1920, height: 1080).warning == nil && P(width: 1080, height: 1920).warning == nil && P().warning == nil)
        #expect(P(width: 3840, height: 2160).warning?.contains("3840 by 2160") == true)
        #expect(P(width: 2560, height: 1440).warning?.contains("above Full HD") == true)
        #expect(P(width: 1920, height: 1080, dolbyVision: true, hdr: true).warning?.contains("Dolby Vision") == true)
        #expect(P(width: 1920, height: 1080, hdr: true).warning?.contains("HDR") == true)
        #expect(P(width: 1280, height: 720, tenBit: true).warning?.contains("10 bit") == true)
        #expect(P(width: 1920, height: 1080, proRes: true).warning?.contains("ProRes") == true)
    }
}

@Suite struct PlayWireTests {
    private func object(_ d: Data) -> [String: Any] { (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] ?? [:] }
    private func data(_ s: String) -> Data { Data(s.utf8) }

    @Test func body() {
        let d = Play.body(url: "http://192.168.1.20:41234/4f9c/film.mp4", title: "Film", type: "video/mp4", player: "")
        #expect(String(decoding: d, as: UTF8.self) == #"{"title":"Film","type":"video/mp4","url":"http://192.168.1.20:41234/4f9c/film.mp4","v":1}"#)
        let o = object(Play.body(url: "https://a.example/x", title: "", type: "", player: "org.videolan.vlc", pos: 1500))
        #expect(o["title"] == nil && o["type"] == nil && o["player"] as? String == "org.videolan.vlc" && o["pos"] as? Int == 1500)
        let long = Play.body(url: "https://a.example/" + String(repeating: "a", count: 1980), title: String(repeating: "€", count: 3000), type: "", player: "")
        #expect(long.count <= Play.mostBody && object(long)["title"] == nil)
    }

    @Test(arguments: [
        (200, #"{"state":"opened","id":7,"player":"VLC"}"#, Play.What.opened, "Playing in VLC"),
        (202, #"{"state":"choosing","id":7}"#, .choosing, "Pick a Player on the TV"),
        (409, #"{"state":"asking","id":7,"why":"game"}"#, .asking, "A game is on the TV"),
        (409, #"{"state":"asking","id":7,"why":"call"}"#, .asking, "A call is on the TV"),
        (409, #"{"state":"asking","id":7,"why":"cast"}"#, .asking, "A cast is on the TV"),
        (404, #"{"error":"noplayer","hint":"VLC"}"#, .noPlayer, "No Video Player on the TV"),
        (404, #"{"error":"noapp","hint":"YouTube"}"#, .noApp, "No YouTube App on the TV"),
        (404, #"{"error":"not found"}"#, .oldDeck, "Visor Is Too Old"),
        (400, #"{"error":"player"}"#, .badPlayer, "That Player Is Gone"),
        (400, #"{"error":"host"}"#, .refused, "The TV Refused the Link"),
        (400, #"{"error":"type"}"#, .refused, "The TV Refused It"),
        (400, #"{"error":"url"}"#, .refused, "The TV Refused the Link"),
        (400, #"{"error":"version"}"#, .error, "The TV Did Not Understand"),
        (503, #"{"error":"busy"}"#, .busy, "The TV Is Busy"),
        (503, #"{"error":"overlay"}"#, .overlay, "The TV Cannot Show It"),
        (500, #"{"error":"open"}"#, .failed, "The Player Did Not Start"),
        (401, "{}", .unpaired, "Not Paired"),
        (429, "junk", .error, "TV Error 429"),
    ])
    func answers(_ status: Int, _ json: String, _ what: Play.What, _ title: String) {
        let a = Play.answer(status: status, data: data(json))
        #expect(a.what == what && a.title == title)
        #expect(a.waiting == (status == 202 || status == 409))
        if a.waiting { #expect(a.id == 7) }
    }

    @Test func noAnswer() { #expect(Play.answer(status: nil, data: Data()).what == .notFound) }

    private func last(_ id: Int, _ state: String) -> Data { data(#"{"v":1,"players":[],"last":{"id":\#(id),"state":"\#(state)","player":"MX PLAYER"}}"#) }

    @Test func waiting() {
        var w = Play.Wait(Play.answer(status: 409, data: data(#"{"id":7,"why":"game"}"#)))
        #expect(w.take(status: 200, data: last(7, "asking")) == nil && w.current.what == .asking)
        #expect(w.take(status: 200, data: last(7, "choosing")) == nil && w.current.what == .choosing && w.current.id == 7)
        #expect(w.take(status: 200, data: last(7, "opened"))?.player == "MX PLAYER")
        for (state, what) in [("cancelled", Play.What.cancelled), ("expired", .expired), ("failed", .failed)] {
            var x = Play.Wait(Play.answer(status: 202, data: data(#"{"id":3}"#)))
            #expect(x.take(status: 200, data: last(3, state))?.what == what)
        }
        var y = Play.Wait(Play.answer(status: 202, data: data(#"{"id":3}"#)))
        #expect(y.take(status: 200, data: last(4, "opened"))?.what == .cancelled)
        #expect(y.take(status: 200, data: last(2, "opened"))?.what == .expired)
        #expect(y.take(status: 200, data: data(#"{"v":1}"#))?.what == .expired)
        #expect(y.take(status: 401, data: Data())?.what == .unpaired)
    }

    @Test func waitingEnds() {
        var silent = Play.Wait(Play.choosing)
        for _ in 0..<4 { #expect(silent.take(status: nil, data: Data()) == nil) }
        #expect(silent.take(status: nil, data: Data())?.what == .notFound)
        var long = Play.Wait(Play.choosing)
        for _ in 0..<Play.Wait.most { #expect(long.take(status: 429, data: Data()) == nil) }
        #expect(long.take(status: 429, data: Data())?.what == .expired)
    }

    @Test func menu() {
        let m = Play.Menu.read(status: 200, data: data(#"{"v":1,"players":[{"name":"VLC","package":"org.videolan.vlc"},{"name":"Bad","package":"a b"},{"name":"","package":"x.y"},{"name":"NOVA","package":"org.courville.nova"}],"player":"org.videolan.vlc","ask":true}"#))
        #expect(m?.players.map(\.name) == ["VLC", "NOVA"] && m?.ask == true)
        #expect(Play.Menu.read(status: 200, data: data("{}")) == nil && Play.Menu.read(status: 404, data: Data()) == nil)
    }

    @Test func log() {
        #expect(LinkLog.words("POST", Play.path) == "Play on TV" && LinkLog.words("GET", Play.path) == nil)
    }
}

/// The real server over real sockets on this computer.
@Suite struct FileServerTests {
    static let bytes = Data((0..<1_000_000).map { UInt8($0 % 251) })

    private func file(_ d: Data = bytes) throws -> URL {
        let u = FileManager.default.temporaryDirectory.appending(path: "play-\(UUID().uuidString)")
        try d.write(to: u)
        return u
    }

    private func server(only: String = "127.0.0.1", idle: Double = 60, onIdle: @escaping @Sendable () -> Void = {}) throws -> FileServer {
        try #require(FileServer(file: file(), name: "film.mp4", type: "video/mp4", only: only, idle: idle, onIdle: onIdle))
    }

    private func connect(_ port: Int) -> Int32? { Wire.dial(TVAddress(loopback: port), within: 2, stop: Wire.Stop()) }

    /// Sends and reads one answer on an open connection.
    private func ask(_ fd: Int32, _ request: String, head: Bool = false) -> (status: Int, headers: [String: String], body: Data)? {
        Wire.wait(fd, 3)
        guard Wire.write(fd, Data(request.utf8)) else { return nil }
        var got = Data(), buffer = [UInt8](repeating: 0, count: 65536)
        while true {
            if let gap = got.range(of: Data("\r\n\r\n".utf8)) {
                let lines = String(decoding: got[..<gap.lowerBound], as: UTF8.self).components(separatedBy: "\r\n")
                var h: [String: String] = [:]
                for l in lines.dropFirst() {
                    let p = l.split(separator: ":", maxSplits: 1)
                    if p.count == 2 { h[p[0].lowercased()] = p[1].trimmingCharacters(in: .whitespaces) }
                }
                let want = head ? 0 : Int(h["content-length"] ?? "0") ?? 0
                let body = got[gap.upperBound...]
                if body.count >= want { return (Int(lines[0].split(separator: " ")[1]) ?? 0, h, Data(body)) }
            }
            let n = recv(fd, &buffer, buffer.count, 0)
            guard n > 0 else { return nil }
            got.append(contentsOf: buffer[0..<n])
        }
    }

    private func get(_ s: FileServer, _ path: String? = nil, range: String? = nil, method: String = "GET") -> (status: Int, headers: [String: String], body: Data)? {
        guard let fd = connect(s.port) else { return nil }
        defer { _ = close(fd) }
        var r = "\(method) \(path ?? s.path) HTTP/1.1\r\nHost: x\r\nConnection: close\r\n"
        if let range { r += "Range: \(range)\r\n" }
        return ask(fd, r + "\r\n", head: method == "HEAD")
    }

    @Test func ranges() {
        func r(_ h: String?, _ size: Int64 = 100) -> String { FileServer.range(h, size: size).map { "\($0.from)-\($0.to) \($0.part)" } ?? "416" }
        #expect(r(nil) == "0-99 false" && r("bytes=0-") == "0-99 true" && r("bytes=10-19") == "10-19 true")
        #expect(r("bytes=90-500") == "90-99 true" && r("bytes=-5") == "95-99 true" && r("bytes=-500") == "0-99 true")
        #expect(r("bytes=100-") == "416" && r("bytes=-0") == "416")
        for ignored in ["bytes=5-4", "bytes=0-1,5-6", "bytes=99999999999999999999-", "items=1-2", "bytes=", "bytes=a-"] { #expect(r(ignored) == "0-99 false") }
        #expect(r("bytes=4294967296-4294967297", 5_000_000_000) == "4294967296-4294967297 true")
    }

    @Test func serves() throws {
        let s = try server()
        defer { s.stop() }
        let secret = s.path.split(separator: "/")[0]
        #expect(secret.utf8.count == 32 && String(secret).isHex && s.path.hasSuffix("/film.mp4"))
        #expect(s.url(local: "192.168.1.9") == "http://192.168.1.9:\(s.port)\(s.path)")
        let all = try #require(get(s))
        #expect(all.status == 200 && all.body == Self.bytes && all.headers["content-type"] == "video/mp4" && all.headers["accept-ranges"] == "bytes")
        #expect(s.delivered == s.size && s.requests == 1)
        let head = try #require(get(s, method: "HEAD"))
        #expect(head.status == 200 && head.body.isEmpty && head.headers["content-length"] == "1000000")
        let part = try #require(get(s, range: "bytes=500-999"))
        #expect(part.status == 206 && part.body == Self.bytes[500..<1000] && part.headers["content-range"] == "bytes 500-999/1000000")
        let tail = try #require(get(s, range: "bytes=-10"))
        #expect(tail.status == 206 && tail.body == Self.bytes.suffix(10) && tail.headers["content-range"] == "bytes 999990-999999/1000000")
        let past = try #require(get(s, range: "bytes=1000000-"))
        #expect(past.status == 416 && past.headers["content-range"] == "bytes */1000000")
    }

    @Test func refuses() throws {
        let s = try server()
        defer { s.stop() }
        #expect(get(s, "/")?.status == 404 && get(s, "/film.mp4")?.status == 404 && get(s, s.path + "?x=1")?.status == 404)
        #expect(get(s, method: "POST")?.status == 405 && get(s, method: "DELETE")?.status == 405)
        #expect(s.requests == 0 && s.delivered == 0)
    }

    @Test func onlyTheTV() throws {
        let s = try server(only: "192.168.1.50")
        defer { s.stop() }
        #expect(get(s) == nil && s.requests == 0)
    }

    @Test func severalConnectionsAndKeepAlive() throws {
        let s = try server()
        defer { s.stop() }
        let open = (0..<8).compactMap { _ in connect(s.port) }
        defer { open.forEach { _ = close($0) } }
        #expect(open.count == 8)
        for (i, fd) in open.enumerated() {
            let r = ask(fd, "GET \(s.path) HTTP/1.1\r\nRange: bytes=\(i)-\(i + 9)\r\n\r\n")
            #expect(r?.body == Self.bytes[i..<(i + 10)])
            // the same connection again
            #expect(ask(fd, "GET \(s.path) HTTP/1.1\r\nRange: bytes=0-0\r\n\r\n")?.status == 206)
        }
        // a ninth: the oldest one goes
        #expect(get(s, range: "bytes=0-0")?.status == 206)
        #expect(ask(open[0], "GET \(s.path) HTTP/1.1\r\n\r\n") == nil)
    }

    @Test func aPlayerThatHangsUpInTheMiddle() throws {
        let s = try server()
        defer { s.stop() }
        for _ in 0..<5 {
            let fd = try #require(connect(s.port))
            #expect(Wire.write(fd, Data("GET \(s.path) HTTP/1.1\r\n\r\n".utf8)))
            _ = close(fd)
        }
        // no SIGPIPE killed us, and it still answers
        #expect(get(s, range: "bytes=1-2")?.status == 206)
    }

    @Test func stopAndComeBackOnTheSamePort() throws {
        let s = try server()
        let port = s.port
        let held = try #require(connect(port))
        defer { _ = close(held) }
        #expect(ask(held, "GET \(s.path) HTTP/1.1\r\nRange: bytes=0-0\r\n\r\n")?.status == 206)
        s.reopen()
        Thread.sleep(forTimeInterval: 0.5)
        #expect(s.port == port && get(s, range: "bytes=0-0")?.status == 206)
        // the old connection went on
        #expect(ask(held, "GET \(s.path) HTTP/1.1\r\nRange: bytes=1-1\r\n\r\n")?.status == 206)
        s.stop()
        #expect(s.isStopped && connect(port) == nil)
        #expect(ask(held, "GET \(s.path) HTTP/1.1\r\n\r\n") == nil)
    }

    @Test func goesAwayWhenIdle() throws {
        final class Flag: @unchecked Sendable { let done = DispatchSemaphore(value: 0) }
        let flag = Flag()
        let s = try server(idle: 0.3) { flag.done.signal() }
        #expect(flag.done.wait(timeout: .now() + 3) == .success)
        Thread.sleep(forTimeInterval: 0.3)
        #expect(s.isStopped && connect(s.port) == nil)
    }

    @Test func noFileNoServer() throws {
        #expect(FileServer(file: URL(filePath: "/no/such"), name: "a.mp4", type: "video/mp4", only: "127.0.0.1") == nil)
        #expect(FileServer(file: try file(Data()), name: "a.mp4", type: "video/mp4", only: "127.0.0.1") == nil)
    }

    /// The share gets both ends of the very connection that tells the TV where to look.
    @Test func theAddressComesFromTheSocket() throws {
        let tv = try server()   // anything that listens will do for a TV
        defer { tv.stop() }
        final class Ends: @unchecked Sendable { var seen: [String] = [] }
        let ends = Ends()
        let share = PlayShare(file: try file(), name: "a.mp4", type: "video/mp4")
        defer { share.stop() }
        _ = Wire.send(TVAddress(loopback: tv.port), "POST", "/play", body: .made { local, peer in
            ends.seen = [local, peer]
            return share.url(local: local, tv: peer).map { Data($0.utf8) }
        }, timeout: 2)
        #expect(ends.seen == ["127.0.0.1", "127.0.0.1"])
        let s = try #require(share.serving)
        #expect(share.url(local: "127.0.0.1", tv: "127.0.0.1") == s.url(local: "127.0.0.1") && share.serving === s)
        // the TV moved: a new server, the old one ends
        _ = share.url(local: "127.0.0.1", tv: "192.168.1.60")
        #expect(s.isStopped && share.serving?.only == "192.168.1.60")
        share.stop()
        #expect(share.serving == nil && share.url(local: "127.0.0.1", tv: "127.0.0.1") == nil)
    }
}
