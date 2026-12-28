import Foundation

/// Mouse and keyboard: asking the TV for a session. The TV's side is deck/src/com/nokoding/deck/VmkServe.java.
public enum Control {
    public static let path = "/control/open"
    /// `focus` asks the TV to say when a text field gets focus there. An older Visor ignores it.
    public static func request(focus: Bool) -> Data { Data((focus ? #"{"v":1,"focus":true}"# : #"{"v":1}"#).utf8) }

    public struct Session: Equatable, Sendable {
        public let port: Int
        public let session: Data, salt: Data
        /// False says that part does not work on this TV. `text` is what has no key on a US keyboard.
        public let mouse: Bool, keyboard: Bool, text: Bool
        /// The TV will say when a text field gets focus.
        public let focus: Bool
        public init(port: Int, session: Data, salt: Data, mouse: Bool, keyboard: Bool, text: Bool, focus: Bool = false) {
            self.port = port; self.session = session; self.salt = salt
            self.mouse = mouse; self.keyboard = keyboard; self.text = text; self.focus = focus
        }

        /// HMAC-SHA256 keyed with the 64 characters of the pairing token.
        public func key(token: String) -> Data { Control.key(token: token, salt: salt, session: session) }
    }

    public static func key(token: String, salt: Data, session: Data) -> Data {
        AdbHash.hmac256(key: Data(token.utf8), Data("deck-control-v1".utf8) + salt + session)
    }

    public enum Answer: Equatable, Sendable {
        case session(Session)
        case asking, refused, busy, noADB, notAllowed, oldDeck, unpaired, noAnswer, unreadable, neverAnswered

        /// Plain words for a screen. Nil when there is nothing wrong to tell.
        public var words: String? {
            switch self {
            case .session, .asking: nil
            case .refused: "The TV said no. Wait half a minute, then try again."
            case .busy: "Another phone or tablet is controlling the TV."
            case .noADB: "Set up ADB on the TV first: Visor Setup → System → ADB Lab."
            case .notAllowed: "This TV does not allow a virtual mouse and keyboard."
            case .oldDeck: "Visor on the TV is too old for this. Update it to 2.67 or newer."
            case .unpaired: TVResult.removed.message
            case .noAnswer: TVResult.notFound.message
            case .unreadable: "The TV sent an answer this app cannot read."
            case .neverAnswered: "Nobody answered on the TV. Try again."
            }
        }
    }

    private struct Yes: Decodable { let port: Int; let session: String; let salt: String; let mouse: Bool?; let keyboard: Bool?; let text: Bool?; let focus: Bool? }
    private struct No: Decodable { let code: String? }

    /// Nil status means the TV did not answer.
    public static func answer(status: Int?, data: Data) -> Answer {
        switch status {
        case nil: return .noAnswer
        case 200:
            guard data.count <= 4096, let y = try? JSONDecoder().decode(Yes.self, from: data), (1...65535).contains(y.port),
                  let session = bytes(y.session, 8), let salt = bytes(y.salt, 16) else { return .unreadable }
            return .session(Session(port: y.port, session: session, salt: salt, mouse: y.mouse ?? true, keyboard: y.keyboard ?? true, text: y.text ?? false,
                                    focus: y.focus ?? false))
        case 202: return .asking
        case 401: return .unpaired
        case 403: return .refused
        case 404: return .oldDeck
        case 409: return .busy
        case 503: return (try? JSONDecoder().decode(No.self, from: data))?.code == "noadb" ? .noADB : .notAllowed
        default: return .unreadable
        }
    }

    /// 202 means ask again in a second, at most 60 times.
    public struct Asking: Sendable {
        public static let most = 60
        public private(set) var times = 0
        public init() {}

        /// Nil to ask again, else how it ended.
        public mutating func take(_ a: Answer) -> Answer? {
            guard a == .asking else { return a }
            times += 1
            return times < Self.most ? nil : .neverAnswered
        }

        /// Every session starts with one 202 while the TV gets ready. A second one most likely means a card is on the TV.
        public var cardIsUp: Bool { times >= 2 }
    }

    static func bytes(_ hex: String, _ count: Int) -> Data? {
        let c = Array(hex.utf8)
        guard c.count == count * 2, hex.isHex else { return nil }
        func v(_ x: UInt8) -> UInt8 { x <= 57 ? x - 48 : (x | 32) - 87 }
        return Data((0..<count).map { v(c[$0 * 2]) << 4 | v(c[$0 * 2 + 1]) })
    }
}
