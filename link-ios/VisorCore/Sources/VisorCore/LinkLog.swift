import Foundation

/// What went to the TV and how it ended. Never what a message said, a name, a code or a token.
public struct LinkLog: Codable, Equatable, Sendable {
    public struct Line: Codable, Equatable, Identifiable, Sendable {
        public let id: UUID
        public let when: Date
        public let what: String
        /// 0 when there was no answer.
        public let status: Int
        public let ms: Int
        public var fine: Bool { (200...299).contains(status) }
    }

    public static let most = 200
    public private(set) var lines: [Line] = []
    public init() {}

    public mutating func add(_ method: String, _ path: String, status: Int, ms: Int, when: Date = .now) {
        // the TV is asked for the state of a sign in every second
        guard let what = Self.words(method, path) else { return }
        lines.insert(Line(id: UUID(), when: when, what: what, status: status, ms: ms), at: 0)
        if lines.count > Self.most { lines.removeLast(lines.count - Self.most) }
    }

    public mutating func clear() { lines = [] }

    /// The latest answers in milliseconds, oldest first.
    public func times(_ count: Int = 20) -> [Int] { lines.lazy.filter { $0.status > 0 && $0.what == "Ping" }.prefix(count).map(\.ms).reversed() }

    static func words(_ method: String, _ path: String) -> String? {
        let p = path.split(separator: "/")
        switch (method, p.first ?? "", p.count) {
        case (_, "ping", _): return "Ping"
        case (_, "pair", _): return "Pair"
        case (_, "note", _): return "Test note"
        // not the state questions asked every second, and not the run ids
        case ("GET", "steps", 1): return "Read the TV steps"
        case ("POST", "steps", 2): return p[1] == "allow" ? "Ask to be allowed for TV steps" : "Run a TV step"
        case (_, "steps", _): return nil
        // never the title or the address, and not the question asked every second
        case ("POST", "play", 2): return "Stop on the TV"
        case ("DELETE", "play", _): return "Take back Play on TV"
        case (_, "play", _): return method == "GET" ? nil : "Play on TV"
        case ("PUT", "zip", _): return "Send a zip"
        case (_, "spotify", _): return method == "GET" ? nil : "Spotify sign-in"
        case ("GET", "packs", _): return "Read the packs"
        case ("DELETE", "packs", 2): return "Delete a pack"
        case ("DELETE", "packs", 3) where p[1] == "zips": return "Delete a pack"
        case ("DELETE", "packs", _): return "Clear part of a pack"
        case ("PUT", "packs", 2): return "Make a pack"
        case ("PUT", "packs", 3): return "Send " + (Slot(String(p[2])).map { $0.kind == .icon ? "an icon" : $0.kind == .sound ? "a sound" : $0.title.lowercased() } ?? "a file")
        case ("POST", "packs", _):
            switch p.last {
            case "activate": return "Use a pack"
            case "deactivate": return "Stop using a pack"
            default: return "Favorite"
            }
        default: return "Other request"
        }
    }
}
