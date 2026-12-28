import Foundation

/// The six digits the TV shows.
public enum PairCode {
    public static let length = 6

    public static func valid(_ s: String) -> Bool { s.utf8.count == length && s.isDigits }

    /// Keeps the digits of what was typed or pasted, at most six.
    public static func clean(_ s: String) -> String { String(s.filter { $0.isASCII && $0.isNumber }.prefix(length)) }
}

/// The token the TV hands out: 64 lowercase hex characters. The app never makes or changes one.
public enum PairToken {
    public static let header = "X-Visor-Token"

    public static func valid(_ s: String) -> Bool {
        s.utf8.count == 64 && s.isLowerHex
    }
}

/// The link in the TV's QR code: visorlink://pair?h=192.168.1.50&p=8765&c=123456&n=Living%20room
public struct PairLink: Equatable, Sendable {
    public let address: TVAddress
    /// Empty when the link has no good code. Then the person types it.
    public let code: String
    public let name: String

    public init?(_ text: String) {
        guard text.utf8.count <= 2000, let parts = URLComponents(string: text.trimmingCharacters(in: .whitespacesAndNewlines)),
              parts.scheme?.lowercased() == "visorlink", parts.host?.lowercased() == "pair" else { return nil }
        // the first value of a repeated name wins. The TV writes a space as %20 or +
        func value(_ name: String) -> String {
            let raw = parts.percentEncodedQueryItems?.first { $0.name == name }?.value ?? ""
            return raw.replacingOccurrences(of: "+", with: " ").removingPercentEncoding ?? ""
        }
        let port = value("p").trimmingCharacters(in: .whitespaces)
        guard let p = port.isEmpty ? TVAddress.defaultPort : TVAddress.port(port), let address = TVAddress(host: value("h"), port: p) else { return nil }
        self.address = address
        let code = value("c").trimmingCharacters(in: .whitespaces)
        self.code = PairCode.valid(code) ? code : ""
        self.name = TVName.clean(value("n"))
    }
}

public enum TVName {
    /// One line, at most 40 characters.
    public static func clean(_ raw: String) -> String { line(raw, most: 40) }

    static func line(_ raw: String, most: Int) -> String {
        let flat = String(raw.unicodeScalars.map { $0.value < 0x20 || $0.value == 0x7F ? " " : Character($0) })
        return String(flat.trimmingCharacters(in: .whitespaces).prefix(most)).trimmingCharacters(in: .whitespaces)
    }
}

/// How a request to the TV ended, in words for a person.
public enum TVResult: Equatable, Sendable {
    case ok
    case wrongCode
    case tooManyTries
    case removed
    case notFound
    case badAnswer
    case error(Int)

    public static func forPairing(status: Int) -> TVResult {
        switch status {
        case 200: .ok
        case 403: .wrongCode
        case 429: .tooManyTries
        default: .error(status)
        }
    }

    public static func forToken(status: Int) -> TVResult {
        switch status {
        case 200...299: .ok
        case 401: .removed
        default: .error(status)
        }
    }

    public var message: String {
        switch self {
        case .ok: "Connected."
        case .wrongCode: "That code is wrong or has expired. Open Pair New Device on the TV for a new one."
        case .tooManyTries: "Too many wrong codes. Open Pair New Device on the TV again."
        case .removed: "The TV no longer knows this device. Pair again."
        case .notFound: "No answer from the TV. Check that it is on, that both are on the same Wi-Fi, and that Phone Link is on in Visor."
        case .badAnswer: "The TV sent an answer this app cannot read."
        case .error(let n): "The TV reported a problem (\(n))."
        }
    }
}
