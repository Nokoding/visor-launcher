import Foundation

/// A look at a found video before it is offered (is it a main playlist, how long, locked, still there) and the choice between
/// giving the TV the plain link and passing it through this device. Plain only when a request with no cookies, no Referer, no
/// special user agent and no proxy gets everything the player needs. Blocking.
public enum WebProbe {
    /// What the bare test calls itself: a name no site treats specially.
    public static let bareAgent = "Visor Link"

    private static func who(_ v: WebVideo) -> WebUpstream.As { .init(userAgent: v.userAgent, referer: v.referer, origin: v.origin) }

    /// Fills in what can be learnt, with the page's cookies and headers.
    public static func look(_ v: inout WebVideo, _ up: WebUpstream) {
        v.probed = true
        do {
            if v.kind == .hls {
                guard let got = try playlist(up, v.url, who(v), &v) else { return }
                let i = try Hls.read(got.text, base: got.url)
                v.master = i.master
                v.children = i.children
                v.live = i.live
                if i.master {
                    v.height = max(v.height, i.height)
                    // the best picture's playlist says how long it is
                    if let first = i.children.first, let child = try playlist(up, first, who(v), &v) {
                        let c = try Hls.read(child.text, base: child.url)
                        v.live = c.live
                        if !c.live && c.seconds > 0 { v.seconds = c.seconds }
                    }
                } else {
                    if i.subtitlesOnly { v.dead = true }
                    if !i.live && i.seconds > 0 { v.seconds = i.seconds }
                }
            } else {
                let r = try up.get(v.url, range: "bytes=0-1", as: who(v))
                defer { r.close() }
                guard r.status == 200 || r.status == 206 else { return refused(&v, r.status) }
                if r.header("Content-Type").lowercased().hasPrefix("text/") {
                    v.dead = true
                    return
                }
                let range = r.header("Content-Range")
                v.bytes = r.status == 200 ? r.length : range.lastIndex(of: "/").flatMap { Int64(range[range.index(after: $0)...]) } ?? -1
            }
        } catch Hls.Problem.locked {
            v.locked = true
        } catch {
            v.dead = true
        }
    }

    private static func refused(_ v: inout WebVideo, _ status: Int) {
        v.dead = true
        v.expired = [401, 403, 404, 410].contains(status)
    }

    /// The text and where it came from, or nil after marking why not.
    private static func playlist(_ up: WebUpstream, _ url: String, _ who: WebUpstream.As, _ v: inout WebVideo) throws -> (text: String, url: String)? {
        let r = try up.get(url, as: who)
        defer { r.close() }
        guard r.status == 200 else {
            refused(&v, r.status)
            return nil
        }
        return (try r.text(most: Hls.mostText), r.url)
    }

    /// True when the TV can fetch the video by itself. Asks without cookies, Referer or anything of the page's.
    public static func plain(_ v: WebVideo, _ withCookies: WebUpstream) -> Bool {
        let up = withCookies.withoutCookies()
        let bare = WebUpstream.As(userAgent: bareAgent)
        if up.proxied || v.url.utf16.count > PlayLink.mostURL || WebURL.clean(v.url) != v.url { return false }
        do {
            if v.kind != .hls { return try answers(up, v.url, bare) }
            var scratch = WebVideo(url: v.url, kind: v.kind)
            guard let got = try playlist(up, v.url, bare, &scratch) else { return false }
            let i = try Hls.read(got.text, base: got.url)
            if !i.master { return try media(up, i, bare) }
            // every other rendition and sound track may be guarded differently: the best and the worst are asked
            for (n, url) in i.children.enumerated() where n == 0 || n == i.children.count - 1 {
                guard let child = try playlist(up, url, bare, &scratch), try media(up, Hls.read(child.text, base: child.url), bare) else { return false }
            }
            return !i.children.isEmpty
        } catch {
            return false
        }
    }

    private static func media(_ up: WebUpstream, _ i: Hls.Info, _ bare: WebUpstream.As) throws -> Bool {
        guard !i.segment.isEmpty, try answers(up, i.segment, bare) else { return false }
        return try i.key.isEmpty || answers(up, i.key, bare)
    }

    private static func answers(_ up: WebUpstream, _ url: String, _ who: WebUpstream.As) throws -> Bool {
        let r = try up.get(url, range: "bytes=0-1", as: who)
        defer { r.close() }
        return (r.status == 200 || r.status == 206) && !r.header("Content-Type").lowercased().hasPrefix("text/html")
    }
}
