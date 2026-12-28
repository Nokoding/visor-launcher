import Foundation
#if canImport(CryptoKit)
import CryptoKit
import Security
#endif

/// Signs the TV in to Spotify. This device asks Spotify (PKCE, there is no client secret anywhere), locks the answer to a
/// key the TV made, hands it over and forgets it.
public enum Spotify {
    public static let scheme = "visorlink-spotify"
    public static let redirect = "visorlink-spotify://callback"
    public static let dashboard = URL(string: "https://developer.spotify.com/dashboard")!
    public static let tokenURL = URL(string: "https://accounts.spotify.com/api/token")!
    static let scopes = "user-read-playback-state user-modify-playback-state"

    /// 32 hex characters, or nil.
    public static func clientID(_ typed: String) -> String? {
        let s = typed.trimmingCharacters(in: .whitespacesAndNewlines)
        return s.utf8.count == 32 && s.isHex ? s : nil
    }

    public static func random(bytes n: Int) -> String {
        var r = SystemRandomNumberGenerator()
        return base64URL(Data((0..<n).map { _ in UInt8.random(in: 0...255, using: &r) }))
    }

    static func base64URL(_ d: Data) -> String {
        d.base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    /// Everything but letters, digits and -._~ is escaped, as a form wants it.
    static func escape(_ s: String) -> String {
        s.addingPercentEncoding(withAllowedCharacters: CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")) ?? ""
    }

    static func query(_ pairs: [(String, String)]) -> String { pairs.map { "\($0.0)=\(escape($0.1))" }.joined(separator: "&") }

    static func authorizeURL(clientID: String, challenge: String, state: String) -> URL? {
        URL(string: "https://accounts.spotify.com/authorize?" + query([
            ("client_id", clientID), ("response_type", "code"), ("redirect_uri", redirect), ("scope", scopes),
            ("code_challenge_method", "S256"), ("code_challenge", challenge), ("state", state),
        ]))
    }

    public enum Answer: Equatable, Sendable {
        case code(String)
        case refused(String)
    }

    /// The link the browser came back with. The state must be the one that was sent.
    public static func answer(_ url: URL, state: String) -> Answer {
        guard let c = URLComponents(url: url, resolvingAgainstBaseURL: false), c.scheme?.lowercased() == scheme, c.host?.lowercased() == "callback" else {
            return .refused("The browser came back with a link this app does not know.")
        }
        func value(_ n: String) -> String { c.queryItems?.first { $0.name == n }?.value ?? "" }
        guard !state.isEmpty, value("state") == state else { return .refused("That answer belongs to an older try. Sign in again.") }
        if value("error") == "access_denied" { return .refused("You cancelled it at Spotify.") }
        if !value("error").isEmpty { return .refused("Spotify said no. Your account may be missing in the user list of your Spotify app.") }
        return value("code").isEmpty ? .refused("Spotify sent no code. Try again.") : .code(value("code"))
    }

    public static func exchangeBody(clientID: String, code: String, verifier: String) -> Data {
        Data(query([("grant_type", "authorization_code"), ("code", code), ("redirect_uri", redirect), ("client_id", clientID), ("code_verifier", verifier)]).utf8)
    }

    /// Nil when Spotify gave no usable sign in.
    public static func refreshToken(_ data: Data) -> String? {
        struct Body: Decodable { let refresh_token: String? }
        guard data.count <= 16384, let t = (try? JSONDecoder().decode(Body.self, from: data))?.refresh_token,
              (16...1500).contains(t.utf8.count), t.isPlain(and: "_.~+/=-") else { return nil }
        return t
    }

    /// What the TV made for one hand over.
    public struct Offer: Equatable, Sendable {
        public let id: String
        public let key: Data

        public init?(_ data: Data) {
            struct Body: Decodable { let id: String; let key: String }
            guard data.count <= 8192, let b = try? JSONDecoder().decode(Body.self, from: data), b.id.utf8.count == 32, b.id.isLowerHex,
                  let key = Data(base64Encoded: b.key), !key.isEmpty else { return nil }
            id = b.id
            self.key = key
        }
    }

    public static func offerState(_ data: Data) -> String {
        struct Body: Decodable { let state: String? }
        return (try? JSONDecoder().decode(Body.self, from: data))?.state ?? ""
    }

    /// Android wraps an RSA key in a header (X.509). Apple wants what is inside.
    static func inner(_ x509: Data) -> Data? {
        let b = [UInt8](x509)
        /// Tag at i: where its content starts and ends.
        func open(_ i: Int, _ tag: UInt8) -> Range<Int>? {
            guard i + 2 <= b.count, b[i] == tag else { return nil }
            var n = Int(b[i + 1]), at = i + 2
            if n >= 0x80 {
                let more = n & 0x7F
                guard (1...3).contains(more), at + more <= b.count else { return nil }
                n = b[at..<(at + more)].reduce(0) { $0 << 8 | Int($1) }
                at += more
            }
            return at + n <= b.count ? at..<(at + n) : nil
        }
        guard let all = open(0, 0x30), let kind = open(all.lowerBound, 0x30), let bits = open(kind.upperBound, 0x03), bits.count > 1, b[bits.lowerBound] == 0 else { return nil }
        return Data(b[(bits.lowerBound + 1)..<bits.upperBound])
    }

    static func groups(_ digest: [UInt8]) -> String {
        var out = ""
        for (i, byte) in digest.prefix(6).enumerated() {
            if i > 0, i % 2 == 0 { out += " " }
            out += String(format: "%02X", byte)
        }
        return out
    }

    #if canImport(CryptoKit)
    public static func signInURL(clientID: String, verifier: String, state: String) -> URL? {
        authorizeURL(clientID: clientID, challenge: base64URL(Data(SHA256.hash(data: Data(verifier.utf8)))), state: state)
    }

    /// The code both screens show, made from the TV's key.
    public static func checkCode(_ offer: Offer) -> String { groups(Array(SHA256.hash(data: offer.key))) }

    /// The body of POST /spotify/token: the sign in under a one time AES key, and that key under the TV's RSA key.
    public static func seal(_ offer: Offer, clientID: String, refresh: String) -> Data? {
        struct Inside: Encodable { let c: String; let r: String }
        struct Body: Encodable { let id: String; let k: Data; let iv: Data; let data: Data }
        let once = SymmetricKey(size: .bits256)
        let attributes: [CFString: Any] = [kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecAttrKeyClass: kSecAttrKeyClassPublic]
        guard let raw = inner(offer.key), let key = SecKeyCreateWithData(raw as CFData, attributes as CFDictionary, nil),
              let plain = try? JSONEncoder().encode(Inside(c: clientID, r: refresh)),
              let box = try? AES.GCM.seal(plain, using: once, authenticating: Data(offer.id.utf8)),
              let wrapped = SecKeyCreateEncryptedData(key, .rsaEncryptionOAEPSHA256, once.withUnsafeBytes { Data($0) } as CFData, nil) else { return nil }
        return try? JSONEncoder().encode(Body(id: offer.id, k: wrapped as Data, iv: Data(box.nonce), data: box.ciphertext + box.tag))
    }
    #endif
}
