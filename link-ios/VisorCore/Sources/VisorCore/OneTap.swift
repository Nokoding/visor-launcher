import Foundation

/// ADB Terminal's one button. Asks Visor over the paired link, waits for the OK on the TV, then pairs and
/// connects. A device the TV already allowed only asks for the connect port. A port of the Android app's OneTap.java: the
/// adb and iOS parts come in through OneTapPhone. It never prints the password, the key or the token.
public struct OneTap: Sendable {
    public enum Result: Equatable, Sendable { case connected, askFirst, notPaired, noTV, oldDeck, refused, needsLab, failed, cancelled }

    public struct Outcome: Equatable, Sendable {
        public let result: Result
        /// What is wrong and what to tap next.
        public let words: String
        /// Short, to read out. "" when nothing is wrong.
        public let code: String
        public init(_ result: Result, _ words: String, _ code: String = "") { self.result = result; self.words = words; self.code = code }
    }

    static let old = "Visor on the TV is too old for this. Update it to 2.67 or newer, then tap Connect."
    static let pairFirst = "This device is not paired with Visor. Type the TV's code below and tap Pair With Code, or tap Pair a TV."
    static let gone = "The TV did not answer. Check it is on, on this Wi-Fi, with Phone Link on, and Local Network on for Visor Link in Settings, then tap Connect."

    static let quick = 8.0, portWait = 25.0
    static let polls = 160, misses = 5

    /// What the button needs from the phone.
    public protocol Phone: Sendable {
        /// The paired TV. Nil answer: it did not answer. The caller adds the token.
        func call(_ method: String, _ path: String, body: Data?, timeout: Double) async -> Wire.Reply?
        func publicKey() async throws -> String
        func checkCode() async throws -> String
        func name() async -> String
        func decrypt(_ data: Data) async throws -> Data
        func pair(port: Int, password: String) async -> Bool
        func connect(port: Int) async -> Bool
        /// The port the TV announces under this pairing name, 0 when none is found.
        func findPairPort(_ service: String) async -> Int
        /// The TV's connect port from its own announcement, 0 when none is found.
        func findConnectPort() async -> Int
        func say(_ line: String) async
        func cancelled() async -> Bool
        func sleep(seconds: Double) async
    }

    private let phone: Phone
    public init(phone: Phone) { self.phone = phone }

    /// `mayAsk` false only tries the remembered way, so opening the screen never puts a card on the TV.
    public func run(mayAsk: Bool) async -> Outcome {
        do {
            if let o = await remembered() { return o }
            if !mayAsk { return Outcome(.askFirst, "Tap Connect. The TV will ask once.", "A-TAP") }
            return try await ask()
        } catch {
            return Outcome(.failed, "Something went wrong on this device (\(type(of: error))). Tap Connect again.", "A-APP")
        }
    }

    /// The answer for an allowed device, or nil when the TV has to be asked.
    private func remembered() async -> Outcome? {
        guard let r = await phone.call("GET", "/adb/port", body: nil, timeout: Self.portWait) else { return Outcome(.noTV, Self.gone, "A-TV") }
        if r.status == 401 { return Outcome(.notPaired, Self.pairFirst, "A-PAIR") }
        let o = Self.json(r.data)
        let code = o["code"] as? String ?? ""
        if r.status == 404 { return code == "unknown" ? nil : Outcome(.oldDeck, Self.old, "A-OLD") }
        if r.status == 200 {
            let p = Self.port(o["port"])
            // no connection here usually means the TV forgot this device: ask again
            if p > 0, await phone.connect(port: p) { return Outcome(.connected, "Connected") }
            return nil
        }
        if r.status == 503 {
            if code == "noadb" {
                let p = await phone.findConnectPort()
                if p > 0, await phone.connect(port: p) { return Outcome(.connected, "Connected") }
            }
            return Self.lab(o["error"] as? String ?? "")
        }
        return Self.odd(r.status)
    }

    private func ask() async throws -> Outcome {
        let body = try JSONSerialization.data(withJSONObject: ["v": 1, "key": try await phone.publicKey(), "name": await phone.name()] as [String: Any])
        guard let r = await phone.call("POST", "/adb/pair", body: body, timeout: Self.quick) else { return Outcome(.noTV, Self.gone, "A-TV") }
        let o = Self.json(r.data)
        if r.status == 401 { return Outcome(.notPaired, Self.pairFirst, "A-PAIR") }
        if r.status == 404 { return Outcome(.oldDeck, Self.old, "A-OLD") }
        if r.status == 429 { return Outcome(.failed, Self.wait(o), "A-WAIT") }
        if r.status == 409 { return Outcome(.failed, "The TV is busy with another request. Wait a minute, then tap Connect.", "A-BUSY") }
        let id = o["id"] as? String ?? ""
        guard r.status == 202, (8...64).contains(id.utf8.count), id.utf8.allSatisfy({ ($0 >= 48 && $0 <= 57) || ($0 >= 97 && $0 <= 102) }) else {
            return Self.odd(r.status)
        }
        await phone.say("Look at the TV. Press OK on its remote. The TV must show the code \(try await phone.checkCode())")
        var missed = 0
        for _ in 0..<Self.polls {
            if await phone.cancelled() { return Outcome(.cancelled, "Stopped. Tap Connect to try again.", "A-STOP") }
            await phone.sleep(seconds: 1)
            let p = await phone.call("GET", "/adb/pair/" + id, body: nil, timeout: Self.quick)
            guard let p, p.status == 200 else {
                missed += 1
                if missed > Self.misses || p?.status == 404 || p?.status == 401 { return p == nil ? Outcome(.failed, Self.gone, "A-TV") : Outcome(.failed, "The TV dropped the request. Tap Connect again.", "A-DROP") }
                continue
            }
            missed = 0
            let s = Self.json(p.data)
            switch s["state"] as? String ?? "" {
            case "waiting": continue
            case "refused": return Outcome(.refused, "The TV said no. Tap Connect, then press OK on the TV's remote.", "A-NO")
            case "failed":
                let code = s["code"] as? String ?? ""
                let why = s["why"] as? String ?? "The TV could not do it."
                if code == "noadb" || code == "wifioff" { return Self.lab(why) }
                return Outcome(.failed, Self.sentence(why) + " Tap Connect again.", "A-CARD")
            case "ready": return try await pairAndConnect(id, s)
            default: return Self.unknown
            }
        }
        return Outcome(.failed, "Nobody pressed OK on the TV. Tap Connect again.", "A-SLOW")
    }

    private func pairAndConnect(_ id: String, _ s: [String: Any]) async throws -> Outcome {
        let service = s["service"] as? String ?? ""
        let connect = Self.port(s["connect"])
        var pair = Self.port(s["pair"])
        guard service.hasPrefix("deck-"), connect != 0, let secret = Data(base64Encoded: s["secret"] as? String ?? "") else {
            return Self.unknown
        }
        var password = try await phone.decrypt(secret)
        await phone.say("Allowed. Pairing.")
        if pair == 0 { pair = await phone.findPairPort(service) }
        var ok = false
        if pair > 0 { ok = await phone.pair(port: pair, password: String(decoding: password, as: UTF8.self)) }
        password.resetBytes(in: password.startIndex..<password.endIndex)
        // the TV closes its pairing window on this
        _ = await phone.call("POST", "/adb/pair/\(id)/done", body: Data("{\"ok\":\(ok)}".utf8), timeout: Self.quick)
        if !ok {
            return pair == 0 ? Outcome(.failed, "The TV's pairing port was not found. Check Local Network is on for Visor Link in Settings, then tap Connect.", "A-PORT")
                : Outcome(.failed, "Pairing with the TV failed. Tap Connect again.", "A-CODE")
        }
        for i in 0..<3 {
            if i > 0 { await phone.sleep(seconds: 1) }
            if await phone.connect(port: connect) { return Outcome(.connected, "Connected") }
        }
        return Outcome(.failed, "Paired, but the connection failed. Tap Connect again.", "A-LINK")
    }

    /// Open It on the TV: the TV shows its ADB Lab. True when it said yes.
    public func openLab() async -> Bool {
        await phone.call("POST", "/adb/lab", body: Data("{}".utf8), timeout: Self.quick)?.status == 200
    }

    private static var unknown: Outcome { Outcome(.failed, "The TV answered something this app does not know. Update Visor Link and Visor, then tap Connect.", "A-ODD") }
    private static func odd(_ status: Int) -> Outcome { Outcome(.failed, "The TV reported a problem. Tap Connect again.", "A-\(status)") }

    /// Visor has no ADB of its own, or cannot open it. Typing the TV's code needs neither.
    private static func lab(_ said: String) -> Outcome {
        Outcome(.needsLab, (said.isEmpty ? "Visor on the TV has no ADB connection of its own." : sentence(said)) + " Type the TV's code below and tap Pair With Code.", "A-LAB")
    }

    private static func sentence(_ s: String) -> String {
        let t = TVName.line(s, most: 160)
        return t.hasSuffix(".") || t.hasSuffix("!") || t.hasSuffix("?") ? t : t + "."
    }

    private static func wait(_ o: [String: Any]) -> String {
        let s = o["wait"] as? Int ?? 60
        return "The TV asks you to wait \(s > 90 ? "\((s + 59) / 60) minutes" : "\(s) seconds") before asking again. Then tap Connect."
    }

    private static func port(_ v: Any?) -> Int {
        guard let p = v as? Int, p > 0, p < 65536 else { return 0 }
        return p
    }

    private static func json(_ d: Data) -> [String: Any] {
        (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] ?? [:]
    }
}
