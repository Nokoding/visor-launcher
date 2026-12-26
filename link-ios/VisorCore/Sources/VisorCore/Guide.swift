import Foundation

/// Visor's own guided setup (`GET /steps/setup`): the TV says which step is open, in one sentence, with what the big
/// button sends and which spot on the TV to draw. This device shows only the current one.
public struct TVGuide: Equatable, Sendable {
    public struct Step: Equatable, Identifiable, Sendable {
        public let id, title, say, button: String
        /// What the button sends: "allow" is the allow flow, anything else goes to /steps/setup/<act>.
        public let act: String
        /// "done", "todo", "working" or "failed".
        public let state: String
        public let code, why, page, row: String

        init?(_ o: [String: Any]) {
            guard let id = o["id"] as? String, TVSteps.goodId(id) else { return nil }
            func text(_ k: String, _ most: Int = 80) -> String { TVName.line(o[k] as? String ?? "", most: most) }
            self.id = id
            title = TVSteps.titleCase(text("title"))
            say = text("say", 300)
            button = TVSteps.titleCase(text("button"))
            act = text("do", 40)
            state = text("state", 10)
            code = text("code", 20)
            why = text("why", 300)
            page = text("page")
            row = text("row")
        }
    }

    /// Visor's ADB is connected and this device is allowed.
    public let ready: Bool
    public let current: String
    public let steps: [Step]

    /// The one to show, nil when ready.
    public var now: Step? { ready ? nil : steps.first { $0.id == current } ?? steps.first { $0.state != "done" } }
    /// How far along, 0 to 1.
    public var progress: Double {
        guard !ready, let now, let i = steps.firstIndex(of: now) else { return ready ? 1 : 0 }
        return Double(i) / Double(steps.count)
    }

    public static func read(_ data: Data) -> TVGuide? {
        guard let o = TVSteps.json(data), let ready = o["ready"] as? Bool, let raw = o["steps"] as? [Any] else { return nil }
        return TVGuide(ready: ready, current: o["current"] as? String ?? "", steps: raw.compactMap { ($0 as? [String: Any]).flatMap(Step.init) })
    }

    /// A row that cannot run for one of these opens the guide, and so does a run that fails with one of the others.
    public static func opens(why: String) -> Bool { ["notallowed", "adbunpaired", "wifioff"].contains(why) }
    public static func opens(failed code: String) -> Bool { ["adbunpaired", "wifioff", "noadb"].contains(code) }
}

extension TVSteps {
    public enum GuideLoad: Equatable, Sendable { case guide(TVGuide), trouble(StepTrouble) }

    public func guide() async -> GuideLoad {
        guard let r = await phone.call("GET", "/steps/setup", timeout: Self.quick, most: Self.mostAnswer) else { return .trouble(.noAnswer) }
        if r.status == 404 { return .trouble(Self.tooOld) }
        guard r.status == 200 else { return .trouble(.from(r)) }
        return TVGuide.read(r.data).map { .guide($0) } ?? .trouble(.badAnswer)
    }

    /// The TV opens the page or does the work. Nil when it took it, the next `guide()` tells how it went.
    public func guideDo(_ act: String) async -> StepTrouble? {
        guard Self.goodId(act) else { return .badAnswer }
        guard let r = await phone.call("POST", "/steps/setup/\(act)", timeout: Self.quick, most: Self.mostAnswer) else { return .noAnswer }
        return r.status == 202 ? nil : .from(r)
    }
}

/// Getting this device's notifications onto the TV.
public enum AlertsGuide {
    public enum Step: Int, CaseIterable, Sendable { case show = 1, pair, test, done }

    /// Where to go on: the step left at, or further when the TV's alerts test says it already reads this kind of alert.
    public static func resume(saved: Int, tvLine: String) -> Step {
        let left = Step(rawValue: saved) ?? .show
        if tvLine.hasPrefix("WORKS OVER BLUETOOTH LE") && left.rawValue < Step.test.rawValue { return .test }
        return left
    }
}
