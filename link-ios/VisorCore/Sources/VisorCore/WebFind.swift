import Foundation

/// The videos of the page on show: what an address is, which ones are worth offering and which is the best. It only ever
/// sees addresses and what the small script reports, and treats all of it as untrusted. Nothing is logged.
public struct WebVideo: Equatable, Identifiable, Sendable {
    public var id: String { url }
    public let url: String
    public var kind: WebFind.Kind
    public var referer: String, origin: String, userAgent: String
    public var playing = false
    public var width = 0, height = 0
    /// -1 unknown.
    public var seconds = -1.0
    public var bytes: Int64 = -1
    public var master = false, live = false
    /// The playlists a main one names: they are not offered on their own.
    public var children: [String] = []
    /// Set by WebProbe.
    public var probed = false, locked = false, dead = false, expired = false
    /// Nil until looked at: the TV can fetch it by itself, or this device has to pass it on.
    public var plain: Bool?
    public var order = 0
    /// The frame it came from, and when it was first seen.
    var frame = ""
    var found = 0.0

    public init(url: String, kind: WebFind.Kind, referer: String = "", origin: String = "", userAgent: String = "") {
        self.url = url; self.kind = kind; self.referer = referer; self.origin = origin; self.userAgent = userAgent
    }

    /// The line that tells two videos apart.
    public var label: String {
        var out = [kind == .hls ? "Stream" : kind == .webm ? "WebM File" : "Video File"]
        if live { out.append("Live") }
        else if seconds >= 60 { out.append("\(Int((seconds / 60).rounded())) min") }
        else if seconds >= 0 { out.append("\(Int(seconds.rounded())) sec") }
        if height > 0 { out.append("\(height)p") }
        if bytes >= WebFind.tinyBytes { out.append("\(Int((Double(bytes) / 1_048_576).rounded())) MB") }
        if playing { out.append("Playing Now") }
        return out.joined(separator: ", ")
    }

    /// Takes what a look found out.
    public mutating func take(_ looked: WebVideo) {
        probed = true
        master = looked.master; live = looked.live
        locked = looked.locked; dead = looked.dead; expired = looked.expired
        bytes = looked.bytes
        height = max(height, looked.height)
        if looked.seconds >= 0 { seconds = looked.seconds }
        children = looked.children
    }
}

public struct WebFind: Sendable {
    public enum Kind: Equatable, Sendable { case none, hls, mp4, webm, dash, segment }

    public static let most = 40, mostReport = 64 * 1024, mostReportURL = 4000
    /// Shorter than this is an ad or a preview.
    public static let tinySeconds = 35.0
    public static let tinyBytes: Int64 = 1_000_000

    public private(set) var all: [WebVideo] = []
    private var dash = false, sawLock = false, askedKey = false
    private var order = 0

    public init() {}

    /// A new page. since: what was found at or after this time stays (a site that changes pages without loading may ask
    /// for the new video just before its address changes).
    public mutating func clear(since: Double = .infinity) {
        all.removeAll { $0.found < since }
        dash = false; sawLock = false; askedKey = false
    }

    /// The page decrypts: it locks its video.
    public mutating func lock() { sawLock = true }
    /// The page asked for a protected video key. Some pages only ask to see what is possible, so a video found in the clear
    /// still counts.
    public mutating func askedForKey() { askedKey = true }

    public var locked: Bool { sawLock || (askedKey && best.isEmpty) || all.contains { $0.locked } }
    /// Only a DASH manifest, which cannot be sent yet.
    public var onlyDash: Bool { dash && all.isEmpty }

    private static let pieces = ["ts", "m4s", "m4f", "m4a", "aac", "ac3", "ec3", "vtt", "key", "cmfv", "cmfa", "srt"]
    private static let piece = #"(^|[-_.])(seg|segment|chunk|frag|fragment|init)([-_]?[0-9]+)?([-_.]|$)"#

    /// contentType "" when not known.
    public static func classify(_ url: String, contentType: String = "") -> Kind {
        guard url.utf8.count <= WebURL.most, WebURL.isWeb(url) else { return .none }
        let path = WebURL.path(url)
        let name = path.split(separator: "/", omittingEmptySubsequences: false).last.map(String.init) ?? ""
        let dot = name.lastIndex(of: ".")
        let end = dot.map { String(name[name.index(after: $0)...]) } ?? ""
        let stem = dot.map { String(name[..<$0]) } ?? name
        if pieces.contains(end) { return .segment }
        let t = PlayFile.mime(contentType)
        if ["application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/mpegurl", "audio/x-mpegurl"].contains(t) || end == "m3u8" { return .hls }
        if t == "application/dash+xml" || end == "mpd" { return .dash }
        if t == "video/mp2t" || t == "video/iso.segment" { return .segment }
        let kind: Kind = t == "video/webm" || end == "webm" ? .webm
            : t.hasPrefix("video/") || t == "application/x-matroska" || ["mp4", "m4v", "mov", "mkv"].contains(end) ? .mp4 : .none
        let low = url.lowercased()
        if kind != .none {
            if stem.range(of: piece, options: .regularExpression) != nil || low.contains("bytestart=") || low.contains("&range=") || low.contains("?range=") { return .segment }
            return kind
        }
        // playlists without an ending: the word is somewhere in the address
        if !["js", "css", "png", "jpg", "jpeg", "gif", "svg", "webp", "woff", "woff2", "html", "ico"].contains(end), low.contains("m3u8") { return .hls }
        return .none
    }

    /// Returns true when it is one worth keeping and it is new.
    @discardableResult
    public mutating func add(_ url: String, contentType: String = "", referer: String = "", origin: String = "", userAgent: String = "",
                             frame: String = "", now: Double = 0) -> Bool {
        let kind = Self.classify(url, contentType: contentType)
        if kind == .dash { dash = true }
        guard kind == .hls || kind == .mp4 || kind == .webm else { return false }
        if let i = all.firstIndex(where: { $0.url == url }) {
            if all[i].referer.isEmpty { all[i].referer = referer }
            if all[i].origin.isEmpty { all[i].origin = origin }
            return false
        }
        guard all.count < Self.most else { return false }
        var v = WebVideo(url: url, kind: kind, referer: referer, origin: origin, userAgent: userAgent)
        v.order = order
        v.frame = frame
        v.found = now
        order += 1
        all.append(v)
        return true
    }

    public func video(_ url: String) -> WebVideo? { all.first { $0.url == url } }

    public mutating func update(_ url: String, _ change: (inout WebVideo) -> Void) {
        guard let i = all.firstIndex(where: { $0.url == url }) else { return }
        change(&all[i])
    }

    /// The ones to offer, the best first: the main playlist, then playlists, then the file that plays or is biggest.
    public var best: [WebVideo] {
        let children = Set(all.filter { $0.master && !$0.dead }.flatMap { $0.children })
        let out = all.filter { v in
            if v.dead || v.locked || children.contains(v.url) { return false }
            if !v.live && !v.playing && v.seconds >= 0 && v.seconds < Self.tinySeconds { return false }
            return v.kind == .hls || v.bytes < 0 || v.bytes >= Self.tinyBytes
        }
        func rank(_ v: WebVideo) -> Int { v.kind == .hls ? v.master ? 0 : 1 : 2 }
        return out.sorted { a, b in
            if rank(a) != rank(b) { return rank(a) < rank(b) }
            if a.playing != b.playing { return a.playing }
            if a.seconds != b.seconds { return a.seconds > b.seconds }
            if a.bytes != b.bytes { return a.bytes > b.bytes }
            return a.order < b.order
        }
    }

    /// What a browser would put in Referer for a video on page.
    public static func referer(page: String, url: String) -> String {
        guard WebURL.isWeb(page) else { return "" }
        if page.lowercased().hasPrefix("https://") && url.lowercased().hasPrefix("http://") { return "" }
        let mine = WebURL.origin(page)
        return mine == WebURL.origin(url) ? String(page.prefix { $0 != "#" }) : mine + "/"
    }

    /// Takes one message of the script in a frame whose address is page: {"e":[elements], "n":[requests], "x", "k"}.
    /// Anything else in it is ignored. Returns how many videos are new.
    @discardableResult
    public mutating func report(_ json: String, page: String, userAgent: String, now: Double = 0) -> Int {
        guard json.utf8.count <= Self.mostReport, WebURL.isWeb(page),
              let o = (try? JSONSerialization.jsonObject(with: Data(json.utf8))) as? [String: Any] else { return 0 }
        var fresh = 0
        if o["x"] as? Bool == true { lock() }
        if o["k"] as? Bool == true { askedForKey() }
        func text(_ e: [String: Any], _ k: String) -> String { e[k] as? String ?? "" }
        func number(_ e: [String: Any], _ k: String) -> Double { (e[k] as? NSNumber)?.doubleValue ?? -1 }
        if let n = o["n"] as? [Any] {
            for case let e as [String: Any] in n.prefix(20) {
                let u = text(e, "u")
                if u.utf8.count > Self.mostReportURL { continue }
                // a fetch or XHR from another site's address says where it comes from
                let from = WebURL.origin(page), origin = from == WebURL.origin(u) ? "" : from
                if add(u, contentType: String(text(e, "t").prefix(60)), referer: Self.referer(page: page, url: u), origin: origin,
                       userAgent: userAgent, frame: page, now: now) { fresh += 1 }
            }
        }
        if let m = o["e"] as? [Any] {
            for i in all.indices where all[i].frame == page { all[i].playing = false }
            for case let e as [String: Any] in m.prefix(16) {
                let u = text(e, "u")
                // blob: addresses fall out in classify
                if u.utf8.count > Self.mostReportURL { continue }
                if add(u, contentType: String(text(e, "t").prefix(60)), referer: Self.referer(page: page, url: u), userAgent: userAgent,
                       frame: page, now: now) { fresh += 1 }
                guard let i = all.firstIndex(where: { $0.url == u }) else { continue }
                all[i].frame = page
                let d = number(e, "d")
                if d > 0 && d.isFinite { all[i].seconds = d }
                all[i].width = max(all[i].width, Int(max(0, min(10_000, number(e, "w")))))
                all[i].height = max(all[i].height, Int(max(0, min(10_000, number(e, "h")))))
                if e["p"] as? Bool == true { all[i].playing = true }
            }
        }
        return fresh
    }
}

/// So that a page cannot keep the app busy with reports: a steady rate, a short burst and a most per page.
public struct WebRate: Sendable {
    private let perSecond: Double, burst: Double, mostAll: Int
    private var left: Double, last = 0.0, taken = 0

    public init(perSecond: Double = 10, burst: Double = 40, most: Int = 5000) {
        self.perSecond = perSecond; self.burst = burst; mostAll = most; left = burst
    }

    public mutating func allow(_ now: Double) -> Bool {
        left = min(burst, left + max(0, now - last) * perSecond)
        last = now
        guard left >= 1, taken < mostAll else { return false }
        left -= 1
        taken += 1
        return true
    }
}

/// What the bar under the page says. The same decisions as the Android app.
public enum WebBar: Equatable, Sendable {
    case hidden
    /// A page whose TV app takes the link.
    case app
    case locked
    case play([WebVideo])
    case dash, expired

    public static func of(page: String, find: WebFind) -> WebBar {
        if page.isEmpty { return .hidden }
        if WebAddress.tvApp(page) { return .app }
        if find.locked || PlayLink.kind(page) == .protected { return .locked }
        // nothing is offered before it has been looked at
        let list = find.best.filter(\.probed)
        if let first = list.first, first.plain != nil { return .play(list) }
        if find.onlyDash { return .dash }
        if list.isEmpty && find.all.contains(where: \.expired) { return .expired }
        return .hidden
    }
}
