import Foundation

public extension Play {
    static let stopPath = "/play/stop"
    static let stopBody = Data(#"{"v":1}"#.utf8)
    /// The TV may first ask the player, then leave it, then end it.
    static let stopTime = 15.0

    /// How a Stop or a Cancel ended, for the screen.
    struct End: Equatable, Sendable {
        public enum What: Sendable {
            case stopped, nothing
            /// It may still play.
            case still
            /// The question on the TV was closed.
            case cancelled
            /// There was no question on the TV.
            case notAsking
            /// It may still ask.
            case mayAsk
        }
        public let what: What
        public let title, help: String
        public init(_ what: What, _ title: String, _ help: String = "") { self.what = what; self.title = title; self.help = help }
        /// False when the TV may go on.
        public var sure: Bool { what != .still && what != .mayAsk }
    }

    private struct Told: Decodable { let state: String?; let how: String?; let player: String? }

    /// What the TV said to POST /play/stop. Nil status is no answer.
    static func stopped(status: Int?, data: Data) -> End {
        let o = data.count <= 4096 ? try? JSONDecoder().decode(Told.self, from: data) : nil
        let player = PlayFile.plain(o?.player ?? "")
        switch (status, o?.state) {
        case (200, "stopped"): return End(.stopped, "Stopped on the TV", o?.how == "closed" && !player.isEmpty ? "Visor closed \(player)." : "")
        case (200, "withdrawn"): return End(.cancelled, "Cancelled", "Nothing was playing yet.")
        case (200, "nothing"): return End(.nothing, "Nothing Was Playing", "The player on the TV was closed already.")
        case (200, _): return End(.still, "Still Playing", "Visor could not stop \(player.isEmpty ? "the player" : player). Stop it with the TV's remote.")
        case (404, _), (405, _): return End(.still, "Stop It on the TV", "Visor 2.67 or newer can do that from here. Until then use the TV's remote.")
        case (nil, _): return End(.still, "The TV Did Not Answer", "If it still plays, stop it with the TV's remote.")
        case (401, _): return End(.still, unpaired.title, unpaired.help)
        default: return End(.still, "The TV Did Not Stop It", "Stop it with the TV's remote.")
        }
    }

    /// What the TV said to DELETE /play. Nil status is no answer.
    static func takenBack(status: Int?, data: Data) -> End {
        guard status == 200, data.count <= 4096, let o = try? JSONDecoder().decode(Told.self, from: data) else {
            return End(.mayAsk, "Cancelled", "If the TV still asks, choose Not Now there.")
        }
        return o.state == "cancelled" ? End(.cancelled, "Cancelled", "The question on the TV is gone.") : notStarted
    }

    static let notStarted = End(.notAsking, "Cancelled", "Nothing was started.")
}

/// One request to play, from the first word to its end, for the app and for its share extension. Cancelling the task takes
/// it back on the TV too, whatever it is at.
public struct PlayErrand: Sendable {
    /// The caller adds the token.
    public typealias Call = @Sendable (_ method: String, _ path: String, _ body: Data?, _ timeout: Double) async -> Wire.Reply?
    private let call: Call
    private let pause: @Sendable (Double) async -> Void

    public init(pause: @escaping @Sendable (Double) async -> Void = { try? await Task.sleep(for: .seconds($0)) }, call: @escaping Call) {
        self.pause = pause
        self.call = call
    }

    /// `post` sends POST /play and reads the answer, `show` gets what the TV asks meanwhile. A cancelled one ends with
    /// `.cancelled` and the words for it.
    public func run(post: @escaping @Sendable () async -> Play.Answer, show: @escaping @Sendable (Play.Answer) async -> Void) async -> Play.Answer {
        // on its own: when this is cancelled the request is under way, and only its answer says what there is to take back
        let sent = Task.detached { await post() }
        guard let first = try? await Limited.run(120, late: .closed, { await sent.value }) else { return await undo(sent) }
        if Task.isCancelled { return await undo(sent) }
        guard first.waiting else { return first }
        await show(first)
        var wait = Play.Wait(first)
        while true {
            await pause(1)
            if Task.isCancelled { return await undo(sent) }
            // this one may be cut off by a cancel, it changes nothing on the TV
            let r = await call("GET", Play.path, nil, 8)
            if Task.isCancelled { return await undo(sent) }
            if let end = wait.take(status: r?.status, data: r?.data ?? Data()) { return end }
            await show(wait.current)
        }
    }

    /// Off the cancelled task, whose requests would be cut off too.
    private func undo(_ sent: Task<Play.Answer, Never>) async -> Play.Answer {
        let end = await Task.detached {
            // at once, and again when the request has its answer
            var end = await takeBack()
            switch await sent.value.what {
            case .opened: return await stop()
            case .choosing, .asking:
                if end.what == .notAsking { end = await takeBack() }
                // still no question there: somebody picked a player in that very moment
                if end.what == .notAsking {
                    let s = await stop()
                    if s.what != .nothing { end = s }
                }
                return end
            default: return end.what == .cancelled ? end : Play.notStarted
            }
        }.value
        return Play.Answer(.cancelled, end.title, end.help)
    }

    /// DELETE /play.
    private func takeBack() async -> Play.End {
        let r = await again { await call("DELETE", Play.path, nil, 5) }
        return Play.takenBack(status: r?.status, data: r?.data ?? Data())
    }

    /// POST /play/stop.
    public func stop() async -> Play.End {
        let r = await again { await call("POST", Play.stopPath, Play.stopBody, Play.stopTime) }
        return Play.stopped(status: r?.status, data: r?.data ?? Data())
    }

    /// The TV takes ten requests a second.
    private func again(_ ask: () async -> Wire.Reply?) async -> Wire.Reply? {
        var r = await ask()
        for _ in 0..<2 where r?.status == 429 {
            await pause(1)
            r = await ask()
        }
        return r
    }
}
