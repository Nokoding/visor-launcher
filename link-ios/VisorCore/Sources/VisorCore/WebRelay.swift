import Foundation

/// Passes one web video on to the TV, behind WebServer (which checks the TV's address and the random path). The TV can only
/// ask for the names this handed out: the video itself, and what its playlists name. Nothing else can be fetched through it.
/// Nothing is stored: a video file is asked for in short ranges and every piece goes on as it comes, so a slow TV slows the
/// download. Playlists are fetched again every time, so live streams work. Logs nothing.
public final class WebRelay: @unchecked Sendable {
    public static let mostNames = 30_000
    static let piece: Int64 = 4 << 20

    private struct Item { let url: String; let kind: Hls.Item; var used: Int }

    private let up: WebUpstream
    private let who: WebUpstream.As
    public let hls: Bool
    /// The name the TV asks for first.
    public private(set) var entry = ""
    private let lock = NSLock()
    private var next = 0, clock = 0, refusals = 0
    private var byName: [String: Item] = [:]
    private var byItem: [String: String] = [:]
    private var listener: (@Sendable () -> Void)?

    /// The link stopped working: the site took it back.
    public var onExpired: (@Sendable () -> Void)? {
        get { lock.withLock { listener } }
        set { lock.withLock { listener = newValue } }
    }

    /// url is the video: a playlist when hls, else one file.
    public init(up: WebUpstream, as who: WebUpstream.As, url: String, hls: Bool) {
        self.up = up
        self.who = who
        self.hls = hls
        entry = name(url, hls ? .playlist : .file)
    }

    func name(_ url: String, _ kind: Hls.Item) -> String {
        lock.withLock {
            clock += 1
            let key = "\(kind.rawValue) \(url)"
            if let have = byItem[key] {
                byName[have]?.used = clock // still in use: not the first to go
                return have
            }
            if byName.count >= Self.mostNames {
                // the oldest tenth goes at once, so that this is not done for every new name
                for (n, i) in byName.sorted(by: { $0.value.used < $1.value.used }).prefix(Self.mostNames / 10) where n != entry {
                    byName[n] = nil
                    byItem["\(i.kind.rawValue) \(i.url)"] = nil
                }
            }
            let n = String(next, radix: 36) + "." + Self.ending(url, kind)
            next += 1
            byName[n] = Item(url: url, kind: kind, used: clock)
            byItem[key] = n
            return n
        }
    }

    /// The ending a player expects for this kind, whatever the site calls its files.
    static func ending(_ url: String, _ kind: Hls.Item) -> String {
        let p = url.prefix { $0 != "?" }
        let e = p.lastIndex(of: ".").map { p[p.index(after: $0)...].lowercased() } ?? ""
        switch kind {
        case .playlist: return "m3u8"
        case .key: return "key"
        case .subtitles: return "vtt"
        case .map: return "mp4"
        case .segment: return ["ts", "m4s", "mp4", "m4a", "m4v", "aac", "ac3", "ec3", "mp3"].contains(e) ? e : "ts"
        case .file: return ["mp4", "m4v", "webm", "mkv", "mov"].contains(e) ? e : "mp4"
        }
    }

    /// Writes one answer. send is false when the TV is gone, sent hears how many bytes of video went out.
    /// Returns false to end the connection.
    func serve(_ name: String, head: Bool, range: String?, send: (Data) -> Bool, sent: (Int) -> Void) -> Bool {
        func reply(_ status: String, _ headers: String, keep: Bool) -> Bool {
            send(Data("HTTP/1.1 \(status)\r\n\(headers)Cache-Control: no-store\r\nConnection: \(keep ? "keep-alive" : "close")\r\n\r\n".utf8))
        }
        func fail(_ status: String) -> Bool {
            _ = reply(status, "Content-Length: 0\r\n", keep: false)
            return false
        }
        guard let item = lock.withLock({ byName[name] }) else { return fail("404 Not Found") }
        let asked = item.kind == .playlist ? nil : Self.wanted(range)
        // a whole video file is asked for piece by piece
        let pieces = item.kind == .file && (asked == nil || asked?.from != nil)
        var want = asked.map { Self.text($0.from, $0.to) }
        var first: (from: Int64, to: Int64)?
        if pieces {
            let from = asked?.from ?? 0
            let to = head ? from + 1 : min(asked?.to ?? .max, from + Self.piece - 1)
            want = "bytes=\(from)-\(to)"
            first = (from, to)
        }
        let r: WebUpstream.Reply
        do { r = try up.get(item.url, range: want, as: who) }
        catch WebUpstream.Problem.blocked { return fail("403 Forbidden") }
        catch { return fail("502 Bad Gateway") }
        defer { r.close() }
        if r.status == 416, want != nil {
            return reply("416 Range Not Satisfiable", "Content-Range: \(Self.safe(r.header("Content-Range")))\r\nContent-Length: 0\r\n", keep: true)
        }
        guard r.status == 200 || r.status == 206 else {
            if r.status == 401 || r.status == 403 || r.status == 410 || (r.status == 404 && name == entry) { gone(name) }
            return fail("\((400..<600).contains(r.status) ? r.status : 502) Upstream")
        }
        lock.withLock { refusals = 0 }
        if item.kind == .playlist { return playlist(r, head: head, reply: reply, fail: fail, send: send, sent: sent) }

        var type = PlayFile.mime(r.header("Content-Type"))
        switch item.kind {
        case .file: if !type.hasPrefix("video/") { type = PlayFile.type(ending: Self.ending(item.url, .file)) }
        case .key: type = "application/octet-stream"
        case .subtitles: type = "text/vtt"
        default:
            if !type.hasPrefix("video/") && !type.hasPrefix("audio/") { type = item.url.contains(".m4s") || item.kind == .map ? "video/mp4" : "video/mp2t" }
        }
        var headers = "Content-Type: \(Self.safe(type))\r\n"

        // the server took the piece: answer for the whole of what the TV asked, then fetch the rest
        if r.status == 206, let first, let got = Self.contentRange(r.header("Content-Range")), got.from == first.from, let total = got.total {
            let end = min(asked?.to ?? total - 1, total - 1)
            headers += "Accept-Ranges: bytes\r\n"
            if asked != nil { headers += "Content-Range: bytes \(got.from)-\(end)/\(total)\r\n" }
            headers += "Content-Length: \(end - got.from + 1)\r\n"
            guard reply(asked != nil ? "206 Partial Content" : "200 OK", headers, keep: true) else { return false }
            if head { return true }
            var at = got.from, now = r
            defer { now.close() }
            while true {
                let before = at
                do {
                    while at <= end, let d = try now.next() {
                        let part = d.prefix(Int(clamping: end - at + 1))
                        guard send(Data(part)) else { return false }
                        sent(part.count)
                        at += Int64(part.count)
                    }
                } catch {
                    return false
                }
                if at > end { return true }
                if at == before { return false }
                now.close()
                guard let more = try? up.get(item.url, range: "bytes=\(at)-\(min(end, at + Self.piece - 1))", as: who),
                      more.status == 206, Self.contentRange(more.header("Content-Range"))?.from == at else {
                    // the link ran out in the middle of the file
                    gone(name)
                    return false
                }
                now = more
            }
        }
        // a piece this cannot go on from would cut the video short
        if pieces && r.status == 206 { return fail("502 Bad Gateway") }

        let part = r.status == 206
        if part || r.header("Accept-Ranges").lowercased() == "bytes" { headers += "Accept-Ranges: bytes\r\n" }
        if part { headers += "Content-Range: \(Self.safe(r.header("Content-Range")))\r\n" }
        let keep = r.length >= 0
        if keep { headers += "Content-Length: \(r.length)\r\n" }
        // no length: the end of the connection is the end of the file
        guard reply(part ? "206 Partial Content" : "200 OK", headers, keep: keep) else { return false }
        if head { return keep }
        do {
            while let d = try r.next() {
                guard send(d) else { return false }
                sent(d.count)
            }
        } catch {
            return false
        }
        return keep
    }

    private func playlist(_ r: WebUpstream.Reply, head: Bool, reply: (String, String, Bool) -> Bool, fail: (String) -> Bool,
                          send: (Data) -> Bool, sent: (Int) -> Void) -> Bool {
        guard let text = try? r.text(most: Hls.mostText) else { return fail("502 Bad Gateway") }
        guard let made = try? Hls.rewrite(text, base: r.url, names: { name($0, $1) }) else {
            // a page instead of a playlist is what an expired link often gives. A live list that is empty for a moment is not
            if !Hls.looksLike(text) { gone(entry) }
            return fail("502 Bad Gateway")
        }
        let body = Data(made.utf8)
        guard reply("200 OK", "Content-Type: \(PlayFile.hls)\r\nContent-Length: \(body.count)\r\n", true) else { return false }
        if !head {
            guard send(body) else { return false }
            sent(body.count)
        }
        return true
    }

    /// The video itself refused, or several pieces in a row: the link has run out.
    private func gone(_ name: String) {
        let tell = lock.withLock { () -> (@Sendable () -> Void)? in
            refusals += 1
            return refusals >= 3 || name == entry ? listener : nil
        }
        tell?()
    }

    private static func safe(_ s: String) -> String { String(s.unicodeScalars.filter { $0 != "\r" && $0 != "\n" }) }

    /// "bytes=a-b", "bytes=a-" or "bytes=-n". Anything else is as if there were none.
    static func wanted(_ header: String?) -> (from: Int64?, to: Int64?)? {
        guard let header, header.hasPrefix("bytes=") else { return nil }
        let p = header.dropFirst(6).split(separator: "-", omittingEmptySubsequences: false)
        guard p.count == 2, p.allSatisfy({ $0.utf8.count <= 18 && $0.isDigits || $0.isEmpty }) else { return nil }
        let from = Int64(p[0]), to = Int64(p[1])
        if from == nil && to == nil { return nil }
        if let from, let to, to < from { return nil }
        return (from, to)
    }

    private static func text(_ from: Int64?, _ to: Int64?) -> String { "bytes=\(from.map(String.init) ?? "")-\(to.map(String.init) ?? "")" }

    /// "bytes 0-99/200". total is nil for "*".
    static func contentRange(_ header: String) -> (from: Int64, to: Int64, total: Int64?)? {
        guard header.hasPrefix("bytes ") else { return nil }
        let p = header.dropFirst(6).split { $0 == "-" || $0 == "/" }
        guard p.count == 3, let from = Int64(p[0]), let to = Int64(p[1]), from <= to, from >= 0 else { return nil }
        let total = Int64(p[2])
        if let total, to >= total { return nil }
        return (from, to, total)
    }
}
