import Foundation

/// The JSON the TV and this app exchange, protocol version 1.
public enum Messages {
    private struct PairRequest: Encodable { let v = 1; let code: String; let name: String }
    private struct PairAnswer: Decodable { let token: String }
    private struct Note: Encodable {
        let v = 1
        let app = "Visor Link", pkg = "com.nokoding.visorlink"
        let title: String, text: String, conv: String
        let dm = false, mention = false, persistent = false
        let when: Int64
        let id: String
    }

    public static func pair(code: String, device: String) throws -> Data {
        try JSONEncoder().encode(PairRequest(code: code, name: String(device.prefix(60))))
    }

    /// Nil when there is no token of the right shape in the answer.
    public static func token(from data: Data) -> String? {
        guard data.count <= 4096, let a = try? JSONDecoder().decode(PairAnswer.self, from: data), PairToken.valid(a.token) else { return nil }
        return a.token
    }

    public static func testNote(now: Date) throws -> Data {
        let ms = Int64(now.timeIntervalSince1970 * 1000)
        return try JSONEncoder().encode(Note(title: "Test note", text: "The link to your TV works.", conv: "Test note", when: ms, id: "visorlink-test-\(ms)"))
    }
}
