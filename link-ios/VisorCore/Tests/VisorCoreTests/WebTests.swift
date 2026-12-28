import Foundation
import Testing
@testable import VisorCore

/// The browser's logic. The samples are the Android app's (link/tests/WebTests.java).
struct WebFindTests {
    @Test func classify() {
        let c: (String, String) -> WebFind.Kind = { WebFind.classify($0, contentType: $1) }
        #expect(c("https://a.com/x/master.m3u8?token=1", "") == .hls)
        #expect(c("https://a.com/get?file=a.m3u8&s=2", "") == .hls)
        #expect(c("https://a.com/playlist", "application/vnd.apple.mpegurl; charset=utf-8") == .hls)
        #expect(c("https://a.com/movie.MP4?x=.ts", "") == .mp4)
        #expect(c("https://a.com/movie.webm", "") == .webm)
        #expect(c("https://a.com/manifest.mpd", "") == .dash)
        #expect(c("https://a.com/x/seg-12.ts", "") == .segment)
        #expect(c("https://a.com/x/12.m4s", "") == .segment)
        #expect(c("https://a.com/x/init.mp4", "") == .segment)
        #expect(c("https://a.com/x/film-segment_3.mp4", "") == .segment)
        #expect(c("https://a.com/v.mp4?bytestart=0&byteend=9", "") == .segment)
        #expect(c("https://a.com/initially.mp4", "") == .mp4)
        for junk in ["https://a.com/app.js", "https://a.com/m3u8-player.js", "https://a.com/poster.jpg?from=x.m3u8", "blob:https://a.com/1234",
                     "file:///data/x.mp4", "content://x/y.mp4", "javascript:alert(1)", ""] {
            #expect(c(junk, "") == .none, "\(junk)")
        }
    }

    private func video(_ f: inout WebFind, _ url: String, _ change: (inout WebVideo) -> Void = { _ in }) {
        f.add(url, referer: "https://site.com/", userAgent: "UA")
        f.update(url) { $0.probed = true; change(&$0) }
    }

    @Test func finds() {
        var f = WebFind()
        video(&f, "https://cdn.com/film.mp4") { $0.bytes = 900_000_000 }
        video(&f, "https://cdn.com/trailer.mp4") { $0.bytes = 40_000_000 }
        video(&f, "https://cdn.com/blank.mp4") { $0.bytes = 20_000 }
        video(&f, "https://cdn.com/preroll.m3u8") { $0.seconds = 15 }
        video(&f, "https://cdn.com/1080.m3u8") { $0.seconds = 3600 }
        video(&f, "https://cdn.com/master.m3u8") { $0.master = true; $0.seconds = 3600; $0.children = ["https://cdn.com/1080.m3u8"] }
        #expect(f.best.map(\.url) == ["https://cdn.com/master.m3u8", "https://cdn.com/film.mp4", "https://cdn.com/trailer.mp4"])
        f.update("https://cdn.com/trailer.mp4") { $0.playing = true }
        #expect(f.best[1].url == "https://cdn.com/trailer.mp4")
        f.update("https://cdn.com/master.m3u8") { $0.dead = true }
        #expect(f.best[0].url == "https://cdn.com/1080.m3u8")
        let twice = f.add("https://cdn.com/film.mp4"), piece = f.add("https://cdn.com/a.ts")
        #expect(!twice && !piece)
        for i in 0..<200 { f.add("https://cdn.com/n\(i).mp4") }
        #expect(f.all.count == WebFind.most)
        #expect(!f.locked)
        f.update("https://cdn.com/master.m3u8") { $0.locked = true }
        #expect(f.locked)
        f.clear()
        #expect(!f.locked && f.best.isEmpty && !f.onlyDash)
        f.askedForKey()
        #expect(f.locked)
        video(&f, "https://cdn.com/clear.mp4")
        #expect(!f.locked)
        f.clear()
        f.add("https://cdn.com/x.mpd")
        #expect(f.onlyDash)
        f.add("https://cdn.com/x.mp4")
        #expect(!f.onlyDash)
        var l = WebVideo(url: "u", kind: .hls)
        l.live = true
        #expect(l.label == "Stream, Live")
        l.live = false
        l.seconds = 2520
        l.height = 1080
        #expect(l.label == "Stream, 42 min, 1080p")
    }

    @Test func keepsWhatCameJustBeforeANewPage() {
        var f = WebFind()
        f.add("https://cdn.com/old.mp4", now: 1)
        f.add("https://cdn.com/new.mp4", now: 9)
        f.lock()
        f.clear(since: 8)
        #expect(f.all.map(\.url) == ["https://cdn.com/new.mp4"])
        #expect(!f.locked)
    }

    @Test func report() {
        var f = WebFind()
        let page = "https://site.com/watch/5?x=1#t"
        let fresh = f.report("""
        {"e":[{"u":"blob:https://site.com/9","d":100,"p":true},{"u":"https://cdn.com/a.mp4","t":"video/mp4","d":61.5,"w":1920,"h":1080,"p":true},
        {"u":"javascript:alert(1)"}],"n":[{"u":"https://cdn.com/list","t":"application/x-mpegurl"}],"x":false}
        """, page: page, userAgent: "UA")
        #expect(fresh == 2)
        let v = f.video("https://cdn.com/a.mp4")
        #expect(v?.playing == true && v?.seconds == 61.5 && v?.height == 1080)
        #expect(v?.referer == "https://site.com/")
        #expect(v?.origin == "")
        let list = f.video("https://cdn.com/list")
        #expect(list?.kind == .hls)
        // fetched by the page from another site: the request said where it came from
        #expect(list?.origin == "https://site.com")
        #expect(WebFind.referer(page: page, url: "https://site.com/v.mp4") == "https://site.com/watch/5?x=1")
        #expect(WebFind.referer(page: "https://site.com/a", url: "http://cdn.com/v.mp4") == "")
        let none = f.report("{\"x\":true}", page: page, userAgent: "UA")
        #expect(none == 0)
        #expect(f.locked)
    }

    @Test func nastyReports() {
        var f = WebFind()
        let page = "https://site.com/"
        for junk in ["", "null", "[1]", "{\"e\":5}", "{\"e\":[5]}", "\"x\"", "{\"e\":[{\"u\":5,\"d\":\"no\"}]}",
                     "{\"e\":[{\"u\":\"https://cdn.com/a.mp4\",\"w\":1e999,\"h\":-5,\"d\":1e999}]}", "{\"x\":\"yes\"}"] {
            f.report(junk, page: page, userAgent: "UA")
        }
        #expect(!f.locked)
        #expect((f.video("https://cdn.com/a.mp4")?.width ?? 0) <= 10_000)
        let huge = "{\"e\":[{\"u\":\"https://cdn.com/big.mp4" + String(repeating: "a", count: WebFind.mostReport) + "\"}]}"
        var got = f.report(huge, page: page, userAgent: "UA")
        #expect(got == 0)
        let long = "{\"e\":[{\"u\":\"https://cdn.com/" + String(repeating: "a", count: 5000) + ".mp4\"}]}"
        got = f.report(long, page: page, userAgent: "UA")
        #expect(got == 0)
        // a frame that is not a web page says nothing
        got = f.report("{\"e\":[{\"u\":\"https://cdn.com/c.mp4\"}]}", page: "file:///x", userAgent: "UA")
        #expect(got == 0)
    }

    @Test func rate() {
        var r = WebRate(perSecond: 10, burst: 3, most: 5)
        let first = (0..<4).map { _ in r.allow(0) }
        #expect(first == [true, true, true, false])
        let later = (r.allow(1), r.allow(1), r.allow(100))
        #expect(later.0 && later.1 && !later.2, "no more than the most of a page")
    }

    @Test func bar() {
        var f = WebFind()
        #expect(WebBar.of(page: "", find: f) == .hidden)
        #expect(WebBar.of(page: "https://www.youtube.com/watch?v=a", find: f) == .app)
        #expect(WebBar.of(page: "https://www.netflix.com/title/1", find: f) == .locked)
        f.add("https://cdn.com/x.mpd")
        #expect(WebBar.of(page: "https://a.com/", find: f) == .dash)
        video(&f, "https://cdn.com/film.mp4")
        #expect(WebBar.of(page: "https://a.com/", find: f) == .hidden, "not before the choice is made")
        f.update("https://cdn.com/film.mp4") { $0.plain = false }
        guard case .play(let list) = WebBar.of(page: "https://a.com/", find: f) else { Issue.record("no bar"); return }
        #expect(list.count == 1)
        f.update("https://cdn.com/film.mp4") { $0.dead = true; $0.expired = true }
        #expect(WebBar.of(page: "https://a.com/", find: f) == .expired)
        f.lock()
        #expect(WebBar.of(page: "https://a.com/", find: f) == .locked)
    }
}

private let names: @Sendable (String, Hls.Item) -> String = { "R\($1.rawValue)[\($0)]" }

struct HlsTests {
    let base = "https://cdn.com/a/b/master.m3u8?sig=1"

    @Test func mainPlaylist() throws {
        let master = "\u{FEFF}#EXTM3U\r\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Deutsch, 5.1\",URI=\"audio/de.m3u8\"\r\n"
            + "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS=\"avc1.4d401e,mp4a.40.2\",AUDIO=\"a\"\r\n360/index.m3u8\r\n"
            + "#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080\r\n/abs/1080.m3u8?t=9&u=,x\r\n"
            + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720\r\n//other.net/720.m3u8\r\n"
            + "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI=\"iframes.m3u8\"\r\n"
        let out = try Hls.rewrite(master, base: base, names: names)
        #expect(out.contains("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Deutsch, 5.1\",URI=\"R0[https://cdn.com/a/b/audio/de.m3u8]\"\n"))
        #expect(out.contains("\nR0[https://cdn.com/a/b/360/index.m3u8]\n"))
        #expect(out.contains("\nR0[https://cdn.com/abs/1080.m3u8?t=9&u=,x]\n"))
        #expect(out.contains("\nR0[https://other.net/720.m3u8]\n"))
        #expect(out.contains("URI=\"R0[https://cdn.com/a/b/iframes.m3u8]\""))
        #expect(out.contains("CODECS=\"avc1.4d401e,mp4a.40.2\""))
        let i = try Hls.read(master, base: base)
        #expect(i.master && !i.live && i.height == 1080)
        #expect(i.children.first == "https://cdn.com/abs/1080.m3u8?t=9&u=,x")
    }

    @Test func pieces() throws {
        let media = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-KEY:METHOD=AES-128,URI=\"../key?k=1\",IV=0x1\n"
            + "#EXT-X-MAP:URI=\"init.mp4\",BYTERANGE=\"720@0\"\n#EXTINF:6.0,title, with comma\n#EXT-X-BYTERANGE:1000@720\nbig.mp4\n"
            + "#EXTINF:5.5,\n#EXT-X-BYTERANGE:1000\nbig.mp4\n#EXT-X-PART:DURATION=1,URI=\"p.mp4\"\n#EXT-X-PRELOAD-HINT:TYPE=PART,URI=\"n.mp4\"\n"
            + "#EXT-X-DATERANGE:ID=\"ad\",X-ASSET-URI=\"https://ads.com/a.m3u8\"\n#EXT-X-SOMETHING:HREF=\"http://192.168.1.1/\"\n# http://192.168.1.1/\n"
        let out = try Hls.rewrite(media, base: base, names: names)
        #expect(out.contains("#EXT-X-KEY:METHOD=AES-128,URI=\"R2[https://cdn.com/a/key?k=1]\",IV=0x1\n"))
        #expect(out.contains("#EXT-X-MAP:URI=\"R3[https://cdn.com/a/b/init.mp4]\",BYTERANGE=\"720@0\"\n"))
        #expect(out.contains("#EXT-X-BYTERANGE:1000@720\nR1[https://cdn.com/a/b/big.mp4]\n"))
        #expect(!out.contains("192.168") && !out.contains("ads.com") && !out.contains("p.mp4") && !out.contains("n.mp4"), "\(out)")
        let i = try Hls.read(media, base: base)
        #expect(i.live && !i.master && i.seconds == 11.5)
        #expect(i.segment == "https://cdn.com/a/b/big.mp4")
        #expect(i.key == "https://cdn.com/a/key?k=1")
        #expect(try !Hls.read(media + "#EXT-X-ENDLIST\n", base: base).live)
        #expect(try Hls.read("#EXTM3U\n#EXTINF:4,\na.vtt\n#EXT-X-ENDLIST\n", base: base).subtitlesOnly)
        let filled = try Hls.rewrite("#EXTM3U\n#EXT-X-DEFINE:NAME=\"h\",VALUE=\"https://x.net/p\"\n#EXTINF:4,\n{$h}/1.ts\n", base: base, names: names)
        #expect(filled.contains("R1[https://x.net/p/1.ts]") && !filled.contains("DEFINE"))
        let inline = try Hls.rewrite("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"data:text/plain;base64,AAAA\"\n#EXTINF:4,\na b.ts\n", base: base, names: names)
        #expect(inline.contains("data:text/plain;base64,AAAA") && inline.contains("R1[https://cdn.com/a/b/a b.ts]"))
        #expect(try Hls.rewrite("#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:4,\na.ts\n", base: base, names: names).contains("METHOD=NONE"))
    }

    @Test(arguments: ["METHOD=SAMPLE-AES,URI=\"skd://x\",KEYFORMAT=\"com.apple.streamingkeydelivery\"",
                      "METHOD=SAMPLE-AES-CTR,URI=\"data:x\",KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"",
                      "METHOD=AES-128,URI=\"skd://abc\"", "METHOD=AES-128,URI=\"k\",KEYFORMAT=\"com.microsoft.playready\""])
    func locked(_ key: String) {
        #expect(throws: Hls.Problem.locked) { try Hls.rewrite("#EXTM3U\n#EXT-X-KEY:\(key)\n#EXTINF:4,\na.ts\n", base: base, names: names) }
    }

    @Test(arguments: ["<html>Link expired</html>", "", "#EXTM3U\n", "#EXTM3U\n#EXTINF:4,\nfile:///etc/passwd\n",
                      "#EXTM3U\n#EXTINF:4,\nhttp://user:pass@cdn.com/a.ts\n", "#EXTM3U\n#EXT-X-MAP:URI=\"content://x\"\n#EXTINF:4,\na.ts\n",
                      "#EXTM3U\n#EXTINF:4,\n{$nope}.ts\n#EXT-X-DEFINE:IMPORT=\"nope\"\n"])
    func bad(_ text: String) {
        #expect(throws: Hls.Problem.bad) { try Hls.rewrite(text, base: base, names: names) }
    }
}

struct WebURLTests {
    @Test func resolve() {
        let b = "https://cdn.com/a/b/c.m3u8?x=1/2"
        #expect(WebURL.resolve(b, "d.ts") == "https://cdn.com/a/b/d.ts")
        #expect(WebURL.resolve(b, "./../d.ts#f") == "https://cdn.com/a/d.ts")
        #expect(WebURL.resolve(b, "../../../../etc") == "https://cdn.com/etc")
        #expect(WebURL.resolve(b, "/r?u=/../x") == "https://cdn.com/r?u=/../x")
        #expect(WebURL.resolve(b, "?y=2") == "https://cdn.com/a/b/c.m3u8?y=2")
        #expect(WebURL.resolve(b, " //h.net:8/p ") == "https://h.net:8/p")
        #expect(WebURL.resolve("http://cdn.com", "p") == "http://cdn.com/p")
        for bad in ["file:///etc/passwd", "javascript:alert(1)", "data:text/plain,x", "//u@h.net/p", "http://h.net:99999/", "http:///p"] {
            #expect(WebURL.resolve(b, bad) == nil, "\(bad)")
        }
    }

    @Test func clean() {
        #expect(WebURL.clean("https://a.com/a b?q=\"<{}>") == "https://a.com/a%20b?q=%22%3C%7B%7D%3E")
        #expect(WebURL.clean("https://a.com/p?s=ab%2F%3D&t=100%&u=[1]#a#b") == "https://a.com/p?s=ab%2F%3D&t=100%25&u=%5B1%5D#a%23b")
        #expect(WebURL.clean("http://[2606:4700::1111]/[x]") == "http://[2606:4700::1111]/%5Bx%5D")
        #expect(WebURL.clean("https://a.com/ü") == "https://a.com/%C3%BC")
    }

    @Test func parts() {
        #expect(WebURL.parts("https://A.com:8443/x?y#z")?.port == 8443)
        #expect(WebURL.parts("https://[::1]:9/")?.host == "::1")
        #expect(WebURL.parts("http://a.com\\@10.0.0.1/") == nil)
        #expect(WebURL.parts("ftp://a.com/") == nil)
    }
}

struct NetGuardTests {
    @Test(arguments: ["127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.1.1", "100.64.0.1", "0.0.0.0",
                      "224.0.0.251", "255.255.255.255", "192.0.0.8", "::1", "::", "fe80::1", "fc00::1", "fd12::1", "fec0::1", "ff02::1",
                      "::ffff:192.168.1.1", "64:ff9b::192.168.1.1", "2002:c0a8:101::1"])
    func home(_ a: String) throws { #expect(!NetGuard.publicAddress(try #require(NetGuard.address(a)))) }

    @Test(arguments: ["1.1.1.1", "8.8.8.8", "172.32.0.1", "100.128.0.1", "2606:4700:4700::1111", "64:ff9b::8.8.8.8"])
    func internet(_ a: String) throws { #expect(NetGuard.publicAddress(try #require(NetGuard.address(a)))) }

    @Test func names() {
        for n in ["localhost", "router", "nas.local", "printer.lan", "fritz.box", "x.home.arpa", "127.1", "2130706433", "0x7f.0.0.1",
                  "0177.0.0.1", "192.168.1.1", "[::1]", "a%2e.com", "", "LOCALHOST."] {
            #expect(!NetGuard.publicName(n), "\(n)")
        }
        for n in ["example.com", "cdn.video.co.uk", "8.8.8.8", "[2606:4700::1111]"] { #expect(NetGuard.publicName(n), "\(n)") }
    }

    @Test func ownNetworks() {
        #expect(!NetGuard.sameNet([9, 9, 9, 9], []))
        #expect(NetGuard.sameNet([9, 9, 9, 9], [.init(address: [9, 9, 9, 1], bits: 24)]))
        #expect(!NetGuard.sameNet([9, 9, 8, 9], [.init(address: [9, 9, 9, 1], bits: 24)]))
        for n in NetGuard.own() where n.address.count == 4 && n.bits >= 8 { #expect(NetGuard.sameNet(n.address, [n])) }
    }
}

struct WebSmallTests {
    @Test func ads() throws {
        #expect(AdBlock.listed("doubleclick.net") && AdBlock.listed("a.b.DoubleClick.net.") && AdBlock.listed("pagead2.googlesyndication.com"))
        #expect(!AdBlock.listed("notdoubleclick.net") && !AdBlock.listed("net") && !AdBlock.listed("example.com") && !AdBlock.listed(nil))
        #expect(AdBlock.site("www.Video.com") == "video.com")
        let rules = try #require(try JSONSerialization.jsonObject(with: Data(AdBlock.rules(off: []).utf8)) as? [[String: Any]])
        #expect(rules.count == AdBlock.domains.count)
        for (r, d) in zip(rules, AdBlock.domains) {
            let t = try #require(r["trigger"] as? [String: Any])
            // never the page itself or a site's own things
            #expect(t["load-type"] as? [String] == ["third-party"])
            let filter = try #require(t["url-filter"] as? String)
            #expect("https://x.\(d)/a".range(of: filter, options: .regularExpression) != nil, "\(d)")
            #expect("https://not\(d)/a".range(of: filter, options: .regularExpression) == nil, "\(d)")
            #expect("https://a.com/?u=\(d)/".range(of: filter, options: .regularExpression) == nil, "\(d)")
        }
        let off = try #require(try JSONSerialization.jsonObject(with: Data(AdBlock.rules(off: ["video.com", "bad\"site", ""]).utf8)) as? [[String: Any]])
        #expect(off.count == AdBlock.domains.count + 1)
        #expect((off.last?["trigger"] as? [String: Any])?["if-domain"] as? [String] == ["*video.com"])
        #expect((off.last?["action"] as? [String: String])?["type"] == "ignore-previous-rules")
    }

    @Test func address() {
        #expect(WebAddress.go("  example.com/a?b=1 ") == "https://example.com/a?b=1")
        #expect(WebAddress.go("http://example.com") == "http://example.com")
        #expect(WebAddress.go("cat videos") == WebAddress.search + "cat+videos")
        #expect(WebAddress.go("hello") == WebAddress.search + "hello")
        #expect(WebAddress.go("javascript:alert(1)") == WebAddress.search + "javascript%3Aalert%281%29")
        #expect(WebAddress.go("file:///sdcard/x")?.hasPrefix(WebAddress.search) == true)
        #expect(WebAddress.go("  ") == nil)
        for u in ["https://www.youtube.com/watch?v=abc", "https://youtu.be/abc", "https://m.youtube.com/shorts/x", "https://www.twitch.tv/somebody"] {
            #expect(WebAddress.tvApp(u), "\(u)")
        }
        for u in ["https://www.youtube.com/", "https://m.youtube.com/results?search_query=x", "https://www.twitch.tv/",
                  "https://www.twitch.tv/directory", "https://vimeo.com/1"] {
            #expect(!WebAddress.tvApp(u), "\(u)")
        }
    }

    @Test func shelf() {
        var s = WebShelf()
        s.visited("https://www.a.com/private/page?q=secret")
        #expect(s.recent == ["https://www.a.com/"])
        s.visited("https://b.com/x")
        s.visited("https://a.com/y")
        #expect(s.recent == ["https://a.com/", "https://b.com/"])
        for i in 0..<30 { s.visited("https://s\(i).com/") }
        #expect(s.recent.count == WebAddress.mostRecent)
        var now = s.favorite("https://a.com/show")
        #expect(now && s.favorites.count == 1)
        now = s.favorite("https://a.com/show")
        #expect(!now && s.favorites.isEmpty)
        now = s.favorite("javascript:1")
        #expect(!now)
        s.favorite("https://a.com/")
        #expect(WebShelf.read(s.data) == s)
        #expect(WebShelf.read(Data("nonsense".utf8)) == WebShelf())
        #expect(WebShelf.read(Data(#"{"favorites":["https://a.com/","javascript:1"],"recent":[],"adBlock":true,"adBlockOff":[]}"#.utf8)).favorites == ["https://a.com/"])
        #expect(WebShelf().adBlock)
    }

    @Test func cookies() {
        let jar = WebCookies([
            .init(name: "host", value: "1", domain: "a.com"),
            .init(name: "sub", value: "2", domain: ".a.com"),
            .init(name: "safe", value: "3", domain: "a.com", secure: true),
            .init(name: "deep", value: "4", domain: "a.com", path: "/v/"),
            .init(name: "old", value: "5", domain: "a.com", expires: Date(timeIntervalSince1970: 1)),
            .init(name: "other", value: "6", domain: "b.com"),
            .init(name: "wide", value: "7", domain: ".com"),
            .init(name: "bad", value: "8\r\nX: y", domain: "a.com"),
        ])
        #expect(jar.header(for: "https://a.com/v/x.ts") == "deep=4; host=1; sub=2; safe=3")
        #expect(jar.header(for: "http://a.com/") == "host=1; sub=2")
        #expect(jar.header(for: "https://cdn.a.com/") == "sub=2")
        #expect(jar.header(for: "https://nota.com/") == "")
        #expect(jar.header(for: "https://a.com.evil.net/") == "")
        #expect(jar.header(for: "https://a.com/vx") == "host=1; sub=2; safe=3")
        jar.keep(setCookie: "stolen=1; Domain=b.com; Path=/", url: URL(string: "https://a.com/")!)
        jar.keep(setCookie: "mine=1; Path=/", url: URL(string: "https://a.com/")!)
        #expect(!jar.header(for: "https://b.com/").contains("stolen"))
        #expect(jar.header(for: "https://a.com/").contains("mine=1"))
    }

    @Test func proxy() {
        let p = WebProxy.parse(" socks5://me:p%40ss@w0rd@proxy.example.com:1080/ ")
        #expect(p?.proxy == WebProxy(kind: .socks5, host: "proxy.example.com", port: 1080, user: "me"))
        #expect(p?.password == "p@ss@w0rd")
        #expect(WebProxy.parse("1.2.3.4:8080")?.proxy == WebProxy(kind: .http, host: "1.2.3.4", port: 8080))
        #expect(WebProxy.parse("http://[2606:4700::1]:80")?.proxy.host == "2606:4700::1")
        for bad in ["", "host", "host:0", "host:99999", "ftp://h:1", "h h:1", "2606:4700::1", "@:1"] { #expect(WebProxy.parse(bad) == nil, "\(bad)") }
        #expect(WebProxy.seenAddress("203.0.113.7\n") == "203.0.113.7")
        #expect(WebProxy.seenAddress("<html>") == nil)
    }

    @Test func addons() {
        #expect(WebAddons.permission("storage") == "Keep its settings")
        #expect(WebAddons.permission("new\nThing") == "Use \"new Thing\"")
        #expect(WebAddons.sites(["<all_urls>"]) == "Read and change every site you visit")
        #expect(WebAddons.sites(["*://*/*"]) == "Read and change every site you visit")
        #expect(WebAddons.sites(["*://*.b.com/*", "https://a.com/x", "*://c.com/*", "*://d.com/*"]) == "Read and change a.com, b.com, c.com and 1 more")
        #expect(WebAddons.sites([]) == nil)
    }
}
