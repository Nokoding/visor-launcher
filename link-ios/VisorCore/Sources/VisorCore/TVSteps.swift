import Foundation

/// One tap jobs that Visor runs (deck/src/com/nokoding/deck/TvStep*.java). Menus.swift says where each one shows. This device only picks an id from Visor's
/// list, it never sends a command.

/// One row of the TV's list. Missing fields get harmless values, unknown ones are ignored.
public struct TVStep: Equatable, Identifiable, Sendable {
    public let id, group, title, about: String
    public let shell, allow, ok: Bool
    /// "", "notallowed", "adbunpaired", "wifioff", "android", "busy" or something newer.
    public let why, whyText: String
    /// "text", "image" or "zip".
    public let gives: String
    /// For tests: the last result line the TV kept.
    public let tv: String

    init?(_ o: [String: Any]) {
        guard let id = o["id"] as? String, TVSteps.goodId(id) else { return nil }
        func text(_ k: String, _ most: Int = 200) -> String { TVName.line(o[k] as? String ?? "", most: most) }
        self.id = id
        group = text("group", 20)
        let t = text("title", 60)
        title = t.isEmpty ? id : TVSteps.titleCase(t)
        about = text("about", 400)
        shell = o["shell"] as? Bool ?? false
        allow = o["allow"] as? Bool ?? false
        ok = o["ok"] as? Bool ?? false
        why = text("why", 20)
        whyText = text("whyText")
        gives = text("gives", 10)
        tv = text("tv")
    }
}

public struct TVStepList: Equatable, Sendable {
    public let deck: String
    public let allowed: Bool
    /// "ready", "sleeping", "wifioff" or "unpaired".
    public let adb: String
    /// The id of this device's step that is running now.
    public let run: String
    public let steps: [TVStep]

    public static func read(_ data: Data) -> TVStepList? {
        guard let o = TVSteps.json(data), let raw = o["steps"] as? [Any] else { return nil }
        var seen = Set<String>()
        let steps = raw.compactMap { ($0 as? [String: Any]).flatMap(TVStep.init) }.filter { seen.insert($0.id).inserted }
        return TVStepList(deck: TVName.line(o["deck"] as? String ?? "", most: 20), allowed: o["allowed"] as? Bool ?? false,
                          adb: o["adb"] as? String ?? "", run: o["run"] as? String ?? "", steps: steps)
    }

    public struct Group: Equatable, Identifiable, Sendable {
        public let id, title: String
        public let steps: [TVStep]
    }

    /// Tests, Setup, Fix and Report, each in the order Visor sends. A group this app does not know goes last.
    public var groups: [Group] {
        let known = [("tests", "Tests"), ("setup", "Setup"), ("fix", "Fix and Report")]
        var out = known.map { g in Group(id: g.0, title: g.1, steps: steps.filter { $0.group == g.0 }) }
        out.append(Group(id: "more", title: "More", steps: steps.filter { s in !known.contains { $0.0 == s.group } }))
        return out.filter { !$0.steps.isEmpty }
    }
}

/// What went wrong: one plain sentence or two, what to tap next, and a short code to read out.
public struct StepTrouble: Equatable, Sendable {
    public let words, code: String
    public init(_ words: String, _ code: String) { self.words = words; self.code = code }

    static let noAnswer = StepTrouble("The TV did not answer. Check that it is on and on this Wi-Fi, then tap Run again.", "noanswer")
    static let badAnswer = StepTrouble("The TV sent an answer this app cannot read. Update Visor Link and Visor, then tap Run again.", "badanswer")
    static let unpaired = StepTrouble("The TV no longer knows this device. Tap Pair a TV.", "unpaired")

    /// What to tap for a code of the TV's.
    static func next(_ code: String) -> String? {
        switch code {
        case "notallowed": "Tap Allow This Device."
        case "adbunpaired": "Tap Start Pairing."
        case "wifioff": "Tap Open Developer Options and turn on Wireless debugging on the TV."
        case "noadb", "adb": "Tap Connect Visor's ADB, then Run again."
        case "busy": "Wait a moment, then tap Run again."
        case "check", "error", "timeout", "picture", "report", "screen": "Tap Run again."
        case "nostep": "Tap Refresh."
        default: nil
        }
    }

    /// An answer that is not a success: `{"error":"plain words","code":"word"}`.
    static func from(_ r: Wire.Reply) -> StepTrouble {
        if r.status == 401 { return unpaired }
        let o = TVSteps.json(r.data) ?? [:]
        let code = TVName.line(o["code"] as? String ?? "", most: 20)
        return words(o["error"] as? String ?? "", code.isEmpty ? String(r.status) : code, else: "The TV reported a problem.")
    }

    static func words(_ said: String, _ code: String, else fallback: String) -> StepTrouble {
        var s = TVName.line(said, most: 200)
        if s.isEmpty { s = fallback }
        if !s.hasSuffix(".") && !s.hasSuffix("!") && !s.hasSuffix("?") { s += "." }
        if let next = next(code) { s += " " + next }
        return StepTrouble(s, code)
    }
}

/// A run as the TV tells it.
public struct TVStepRun: Equatable, Sendable {
    public struct File: Equatable, Sendable {
        public let name, type: String
        public let size: Int
    }

    /// "running", "done" or "failed".
    public let state, code, text: String
    public let lines: [String]
    public let file: File?

    public init(state: String, code: String = "", text: String = "", lines: [String] = [], file: File? = nil) {
        self.state = state; self.code = code; self.text = text; self.lines = lines; self.file = file
    }

    static func read(_ data: Data) -> TVStepRun? {
        guard let o = TVSteps.json(data), let state = o["state"] as? String, ["running", "done", "failed"].contains(state) else { return nil }
        let lines = (o["lines"] as? [Any] ?? []).prefix(40).compactMap { ($0 as? String).map { String($0.prefix(200)) } }
        let file = (o["file"] as? [String: Any]).map {
            File(name: $0["name"] as? String ?? "", type: $0["type"] as? String ?? "", size: $0["size"] as? Int ?? 0)
        }
        return TVStepRun(state: state, code: TVName.line(o["code"] as? String ?? "", most: 20), text: TVName.line(o["text"] as? String ?? "", most: 300),
                         lines: lines, file: file)
    }
}

/// The talking: start a step and follow it, ask to be allowed, fetch a picture or a report.
public struct TVSteps: Sendable {
    public protocol Phone: Sendable {
        /// A request to the paired TV with an empty body and the token. Nil: no answer. `most` is the biggest answer taken.
        func call(_ method: String, _ path: String, timeout: Double, most: Int) async -> Wire.Reply?
        func sleep(seconds: Double) async
    }

    public enum Load: Equatable, Sendable {
        case list(TVStepList)
        /// The TV has no such route.
        case old
        case trouble(StepTrouble)
    }

    public enum Allowed: Equatable, Sendable { case allowed, cancelled, no(StepTrouble) }

    public static let tooOld = StepTrouble("Update Visor on the TV to 2.67 or newer to do this from here.", "oldtv")
    public static let mostFile = 16 << 20
    static let mostAnswer = 256 << 10, quick = 8.0, polls = 180, misses = 5

    let phone: any Phone
    public init(phone: any Phone) { self.phone = phone }

    public func load() async -> Load {
        guard let r = await get("/steps") else { return .trouble(.noAnswer) }
        if r.status == 404 { return .old }
        guard r.status == 200 else { return .trouble(.from(r)) }
        return TVStepList.read(r.data).map { .list($0) } ?? .trouble(.badAnswer)
    }

    /// Starts a step and waits for its end. The run id is nil when it never started. Nil altogether when cancelled.
    public func run(_ id: String) async -> (run: String?, end: TVStepRun)? {
        func failed(_ t: StepTrouble) -> (run: String?, end: TVStepRun) { (nil, TVStepRun(state: "failed", code: t.code, text: t.words)) }
        guard Self.goodId(id) else { return failed(.badAnswer) }
        guard let r = await phone.call("POST", "/steps/\(id)", timeout: Self.quick, most: Self.mostAnswer) else { return failed(.noAnswer) }
        guard r.status == 202 else { return failed(.from(r)) }
        guard let run = Self.json(r.data)?["run"] as? String, Self.goodRun(run) else { return failed(.badAnswer) }
        func end(_ e: TVStepRun) -> (run: String?, end: TVStepRun) { (run, e) }
        let restarts = id == "deck.restart"
        let gaveUp = ContinuousClock.now + .seconds(Self.polls)
        var missed = 0, asked = 0
        repeat {
            await phone.sleep(seconds: 1)
            if Task.isCancelled { return nil }
            asked += 1
            let p = await get("/steps/run/\(run)")
            if Task.isCancelled { return nil }
            if let p, p.status == 200, let now = TVStepRun.read(p.data) {
                missed = 0
                if now.state == "running" { continue }
                if now.state == "failed" {
                    let t = StepTrouble.words(now.text, now.code.isEmpty ? "error" : now.code, else: "The step failed.")
                    return end(TVStepRun(state: "failed", code: t.code, text: t.words, lines: now.lines))
                }
                return end(now)
            }
            missed += 1
            // Visor restarting takes its list of runs with it
            if restarts && (p?.status == 404 || missed > Self.misses) { return end(TVStepRun(state: "done", text: "Visor is restarting.")) }
            if p?.status == 404 { return end(TVStepRun(state: "failed", code: "gone", text: "The TV forgot this run. Tap Run again.")) }
            if p?.status == 401 { return end(TVStepRun(state: "failed", code: "unpaired", text: StepTrouble.unpaired.words)) }
            if missed > Self.misses {
                let t = p == nil ? StepTrouble.noAnswer : .badAnswer
                return end(TVStepRun(state: "failed", code: t.code, text: t.words))
            }
        } while asked < Self.polls && ContinuousClock.now < gaveUp
        return end(TVStepRun(state: "failed", code: "timeout", text: "The TV took more than 3 minutes. Look at the TV, then tap Run again."))
    }

    /// The bytes of a finished run's picture or report, checked against what the step gives.
    public func file(of run: String, gives: String) async -> Data? {
        guard Self.goodRun(run), let r = await phone.call("GET", "/steps/run/\(run)/file", timeout: 30, most: Self.mostFile + (32 << 10)),
              r.status == 200, r.data.count <= Self.mostFile else { return nil }
        let start: [UInt8] = gives == "image" ? [0x89, 0x50, 0x4E, 0x47] : [0x50, 0x4B]
        return r.data.starts(with: start) ? r.data : nil
    }

    /// Asks once to be on ALLOWED PHONES. `card` gets the code that must match the one on the TV.
    public func allow(card: @Sendable (String) async -> Void) async -> Allowed {
        guard let r = await phone.call("POST", "/steps/allow", timeout: Self.quick, most: Self.mostAnswer) else {
            return .no(StepTrouble("The TV did not answer. Check that it is on, then tap Allow This Device again.", "noanswer"))
        }
        if r.status == 200 { return .allowed }
        let o = Self.json(r.data) ?? [:]
        if r.status == 409 { return .no(StepTrouble("Another card is up on the TV. Close it, then tap Allow This Device again.", "busy")) }
        if r.status == 429 {
            let s = o["wait"] as? Int ?? 30
            return .no(StepTrouble("The TV asks you to wait \(s) seconds. Then tap Allow This Device again.", "wait"))
        }
        if r.status == 401 { return .no(.unpaired) }
        if r.status == 404 { return .no(Self.tooOld) }
        guard r.status == 202, let id = o["id"] as? String, Self.goodRun(id) else { return .no(.from(r)) }
        await card(TVName.line(o["code"] as? String ?? "", most: 20))
        var missed = 0
        for _ in 0..<Self.polls {
            await phone.sleep(seconds: 1)
            if Task.isCancelled { return .cancelled }
            let p = await get("/steps/allow/\(id)")
            if Task.isCancelled { return .cancelled }
            guard let p, p.status == 200, let s = Self.json(p.data) else {
                missed += 1
                if p?.status == 404 { return .no(StepTrouble("The TV dropped the request. Tap Allow This Device again.", "gone")) }
                if missed > Self.misses { return .no(StepTrouble("The TV stopped answering. Tap Allow This Device again.", "noanswer")) }
                continue
            }
            missed = 0
            switch s["state"] as? String ?? "" {
            case "waiting": continue
            case "allowed": return .allowed
            case "refused": return .no(StepTrouble("The TV said no. Tap Allow This Device to ask again, then press OK on the TV's remote.", "refused"))
            case "expired": return .no(StepTrouble("The card on the TV ran out. Tap Allow This Device again.", "expired"))
            case "failed":
                let code = TVName.line(s["code"] as? String ?? "", most: 20)
                return .no(StepTrouble.words(s["why"] as? String ?? "", code.isEmpty ? "failed" : code, else: "The TV could not show the card"))
            default: return .no(.badAnswer)
            }
        }
        return .no(StepTrouble("Nobody pressed OK on the TV. Tap Allow This Device again.", "timeout"))
    }

    private func get(_ path: String) async -> Wire.Reply? {
        await phone.call("GET", path, timeout: Self.quick, most: Self.mostAnswer)
    }

    // MARK: - Words and checks

    static func goodId(_ s: String) -> Bool {
        (1...40).contains(s.utf8.count) && s.utf8.allSatisfy { ($0 >= 97 && $0 <= 122) || ($0 >= 48 && $0 <= 57) || $0 == 46 || $0 == 95 || $0 == 45 }
    }

    /// Run and request ids go into a path.
    static func goodRun(_ s: String) -> Bool { (8...64).contains(s.utf8.count) && s.isLowerHex }

    static func json(_ d: Data) -> [String: Any]? { (try? JSONSerialization.jsonObject(with: d)) as? [String: Any] }

    /// Visor writes its titles in capitals, this app shows them in title case. A title that is not all capitals stays.
    public static func titleCase(_ s: String) -> String {
        guard s == s.uppercased() else { return s }
        let fixed = ["ADB": "ADB", "TV": "TV", "APK": "APK", "IPHONE": "iPhone", "IPAD": "iPad", "PS": "PS"]
        let small: Set = ["a", "an", "and", "of", "on", "the", "to", "for", "in", "or", "with"]
        return s.split(separator: " ").enumerated().map { i, word in
            let w = String(word)
            if let f = fixed[w] { return f }
            let low = w.lowercased()
            if i > 0 && small.contains(low) { return low }
            return low.prefix(1).uppercased() + low.dropFirst()
        }.joined(separator: " ")
    }

    /// A name from the TV made safe for a file in the temporary folder.
    public static func fileName(_ raw: String, gives: String) -> String {
        let ext = gives == "image" ? ".png" : ".zip"
        var name = String((raw.split(separator: "/").last.map(String.init) ?? "").filter { $0.isASCII && ($0.isLetter || $0.isNumber || $0 == "-" || $0 == "_" || $0 == ".") }.prefix(60))
        while name.hasPrefix(".") { name.removeFirst() }
        if name.hasSuffix(ext), name.count > ext.count { return name }
        return (gives == "image" ? "tv-picture" : "visor-report") + ext
    }

    /// One plain line for a file of the report.
    public static func reportLine(_ name: String) -> String {
        switch name {
        case "report.txt": "Visor, Android and model, the last test results, and what is missing and why"
        case "linklog.txt": "What Visor's link did"
        case "logcat.txt": "Visor and Bluetooth lines of the TV's log"
        case "bluetooth.txt": "The TV's Bluetooth state"
        case "picture.png": "What was on the TV screen"
        default: "Something newer than this app"
        }
    }
}
