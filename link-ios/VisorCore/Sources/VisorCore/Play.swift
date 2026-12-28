import Foundation

/// Play on TV: POST /play, then GET /play while the TV asks something.
/// Plain words for every answer. Nothing here logs.
public enum Play {
    public static let path = "/play"
    public static let mostBody = 8192

    private struct Request: Encodable { let v = 1; let url: String; let title: String?; let type: String?; let player: String?; let pos: Int? }

    /// Empty values are left out. A very long link with a long title goes without the title.
    public static func body(url: String, title: String, type: String, player: String, pos: Int = 0) -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.withoutEscapingSlashes, .sortedKeys]
        func make(_ title: String) -> Data {
            (try? encoder.encode(Request(url: url, title: title.isEmpty ? nil : title, type: type.isEmpty ? nil : type,
                                         player: player.isEmpty ? nil : player, pos: pos > 0 ? pos : nil))) ?? Data()
        }
        let full = make(title)
        return full.count <= mostBody ? full : make("")
    }

    public enum What: Equatable, Sendable {
        case opened, choosing, asking, noPlayer, noApp, oldDeck, unpaired, notFound, refused, badPlayer, busy, overlay, cancelled, expired, failed, error
    }

    public struct Answer: Equatable, Sendable {
        public let what: What
        public let title: String
        public let help: String
        public var id = 0
        /// The player that opened it, empty when unknown.
        public var player = ""

        public init(_ what: What, _ title: String, _ help: String = "", id: Int = 0, player: String = "") {
            self.what = what; self.title = title; self.help = help; self.id = id; self.player = player
        }

        public var waiting: Bool { what == .choosing || what == .asking }
    }

    private struct Said: Decodable {
        struct Last: Decodable { let id: Int?; let state: String?; let player: String? }
        struct App: Decodable { let name: String?; let package: String? }
        let error: String?, hint: String?, why: String?, player: String?
        let id: Int?
        let last: Last?
        let can: [String]?
        let players: [App]?
        let ask: Bool?
    }

    private static func said(_ data: Data) -> Said? { data.count <= 16 << 10 ? try? JSONDecoder().decode(Said.self, from: data) : nil }

    static func opened(_ id: Int, _ player: String) -> Answer {
        let p = PlayFile.plain(player)
        return Answer(.opened, p.isEmpty ? "Playing on the TV" : "Playing in \(p)", id: id, player: p)
    }
    static func asking(_ why: String) -> Answer {
        let what = why == "call" ? "A call is on the TV" : why == "cast" ? "A cast is on the TV" : "A game is on the TV"
        return Answer(.asking, what, "Choose Play It on the TV with its remote or gamepad.")
    }
    static let choosing = Answer(.choosing, "Pick a Player on the TV", "The TV shows its players. Pick one with its remote.")
    static let playerFailed = Answer(.failed, "The Player Did Not Start", "Try again, or pick another player.")
    static let expired = Answer(.expired, "No Answer on the TV", "Nobody answered on the TV in time.")
    static let cancelled = Answer(.cancelled, "Cancelled on the TV", "Nothing was started.")
    /// This device took it back while the TV was still reading it.
    static let cancelledHere = Answer(.cancelled, "Cancelled", "Nothing was started.")
    public static let notFound = Answer(.notFound, "TV Not Found", "Check that the TV is on and on the same Wi-Fi.")
    public static let unpaired = Answer(.unpaired, "Not Paired", "Pair with your TV, then try again.")

    /// What the TV said to POST /play. Nil status is no answer.
    public static func answer(status: Int?, data: Data) -> Answer {
        guard let status else { return notFound }
        let o = said(data), error = o?.error ?? ""
        switch status {
        case 200: return opened(o?.id ?? 0, o?.player ?? "")
        case 202:
            var a = choosing
            a.id = o?.id ?? 0
            return a
        case 409:
            if error == "cancelled" { return cancelledHere }
            var a = asking(o?.why ?? "")
            a.id = o?.id ?? 0
            return a
        case 401: return unpaired
        case 404:
            if error == "noplayer" { return Answer(.noPlayer, "No Video Player on the TV", "Install VLC, MX Player or Nova on the TV. The TV offers a store.") }
            if error == "noapp" {
                let app = PlayFile.plain(o?.hint ?? "")
                return Answer(.noApp, app.isEmpty ? "No App for It on the TV" : "No \(app) App on the TV", "Install the app on the TV, then try again.")
            }
            return Answer(.oldDeck, "Visor Is Too Old", "The TV needs Visor 2.67 or newer.")
        case 400:
            switch error {
            case "player": return Answer(.badPlayer, "That Player Is Gone", "Pick another player.")
            case "host": return Answer(.refused, "The TV Refused the Link", "It does not open links to other devices at home.")
            case "type": return Answer(.refused, "The TV Refused It", "The TV does not see a video there.")
            case "url": return Answer(.refused, "The TV Refused the Link", "The link has something in it that the TV does not take.")
            default: return Answer(.error, "The TV Did Not Understand", "Update Visor and Visor Link.")
            }
        case 503:
            if error == "busy" { return Answer(.busy, "The TV Is Busy", "Another phone or tablet has a question up on it.") }
            return Answer(.overlay, "The TV Cannot Show It", "Open Visor on the TV, or turn on its overlay service.")
        case 500: return playerFailed
        default: return Answer(.error, "TV Error \(status)", "Try again.")
        }
    }

    /// The questions that follow a 202 or 409, one a second. Feed it every answer of GET /play.
    public struct Wait: Sendable {
        /// A card on the TV lasts 60 seconds.
        public static let most = 75
        public private(set) var current: Answer
        private var silent = 0, times = 0

        public init(_ first: Answer) { current = first }

        /// Nil while the TV still asks, else how it ended. `current` may change from "may it" to "which player".
        public mutating func take(status: Int?, data: Data) -> Answer? {
            times += 1
            if times > Self.most { return Play.expired }
            guard let status else {
                silent += 1
                return silent >= 5 ? Play.notFound : nil
            }
            silent = 0
            if status == 401 { return Play.unpaired }
            guard status == 200, let o = Play.said(data) else { return nil }
            // no record or an older one: Visor restarted on the TV, the card is gone
            guard let last = o.last, let id = last.id, id >= current.id else { return Play.expired }
            if id > current.id { return Play.cancelled }
            switch last.state {
            case "opened": return Play.opened(current.id, last.player ?? "")
            case "cancelled": return Play.cancelled
            case "expired": return Play.expired
            case "failed": return Play.playerFailed
            case "choosing":
                if current.what != .choosing {
                    var a = Play.choosing
                    a.id = current.id
                    current = a
                }
                return nil
            default: return nil
            }
        }
    }

    public struct Player: Equatable, Identifiable, Hashable, Sendable {
        public let name: String
        /// The Android package.
        public let id: String
        public init(name: String, id: String) { self.name = name; self.id = id }
    }

    /// The answer of GET /play.
    public struct Menu: Equatable, Sendable {
        public let players: [Player]
        /// The TV asks every time.
        public let ask: Bool
        /// This device had something opened, and the TV can stop it.
        public var canStop = false
        public init(players: [Player], ask: Bool, canStop: Bool = false) { self.players = players; self.ask = ask; self.canStop = canStop }

        public static func read(status: Int?, data: Data) -> Menu? {
            guard status == 200, let o = Play.said(data), let list = o.players else { return nil }
            var players: [Player] = []
            for p in list where players.count < 20 {
                let name = PlayFile.plain(p.name ?? ""), id = p.package ?? ""
                guard !name.isEmpty, (1...200).contains(id.utf8.count), id.isPlain(and: "._"), !players.contains(where: { $0.id == id }) else { continue }
                players.append(Player(name: name, id: id))
            }
            return Menu(players: players, ask: o.ask ?? false,
                        canStop: o.last?.state == "opened" && o.can?.contains("stop") == true)
        }
    }
}
