import Foundation

/// The one time commands that Android does not let an app give itself. Every command here must stay the same as
/// deck/tools/setup-all.sh, docs/adb-commands.md and the Android app's SetupLists.java. A test keeps them.
public enum Setup {
    static let pkg = "com.nokoding.deck"
    static let listener = "\(pkg)/\(pkg).DeckNoteService"
    static let dream = "\(pkg)/\(pkg).DeckDream"

    public struct Step: Sendable, Equatable {
        public let title: String
        /// Nil for the overlay step, which reads, merges and writes a list.
        public let command: String?
        /// False for a step that is harmless to fail.
        public let required: Bool
    }

    public struct List: Sendable, Equatable, Identifiable {
        public let id, title, help: String
        public let steps: [Step]
        init(_ id: String, _ title: String, _ help: String, _ steps: [Step]) {
            self.id = id
            self.title = title
            self.help = help
            self.steps = steps
        }
    }

    private static func cmd(_ title: String, _ command: String) -> Step { Step(title: title, command: command, required: true) }

    public static let access = List("access", "Usage Access", "For the task manager and the system recents source.", [
        cmd("grant usage access", "appops set \(pkg) GET_USAGE_STATS allow"),
        cmd("check it", "appops get \(pkg) GET_USAGE_STATS"),
    ])

    public static let overlay = List("overlay", "Overlay Service",
                                     "The PS menu over other apps, remap and combos in other apps, volume gestures in other apps. Keeps your other accessibility services.", [
        Step(title: "allow restricted settings (harmless where not needed)", command: "appops set \(pkg) ACCESS_RESTRICTED_SETTINGS allow", required: false),
        Step(title: "add Visor to the accessibility service list", command: nil, required: true),
    ])

    public static let display = List("display", "Display Access", "Lets Visor change the display itself (experimental).", [
        cmd("grant WRITE_SECURE_SETTINGS", "pm grant \(pkg) android.permission.WRITE_SECURE_SETTINGS"),
    ])

    public static let saver = List("saver", "Screensaver", "Makes Visor the TV's screensaver. The idle time is left alone.", [
        cmd("set the screensaver", "settings put secure screensaver_components \(dream)"),
        cmd("switch screensavers on", "settings put secure screensaver_enabled 1"),
        cmd("start it when idle", "settings put secure screensaver_activate_on_sleep 1"),
    ])

    public static let home = List("home", "Home Role", "Gives Visor the home role. Google TV's own launcher is NOT turned off here.", [
        cmd("give Visor the home role", "cmd role add-role-holder --user 0 android.app.role.HOME \(pkg)"),
        cmd("set the home activity", "cmd package set-home-activity \(pkg)/.HomeActivity"),
        cmd("show who holds home", "cmd role get-role-holders android.app.role.HOME"),
    ])

    public static let notify = List("notify", "Notifications", "Lets Visor read notifications and wake the screen for one.", [
        cmd("grant notification access", "cmd notification allow_listener \(listener)"),
        cmd("allow turning the screen on", "appops set \(pkg) TURN_SCREEN_ON allow"),
    ])

    public static let check = List("check", "Check Status", "Only reads. Changes nothing.", [
        cmd("is Visor installed", "pm path \(pkg)"),
        cmd("usage access", "appops get \(pkg) GET_USAGE_STATS"),
        cmd("accessibility services", "settings get secure \(Overlay.key)"),
        cmd("accessibility on", "settings get secure accessibility_enabled"),
        cmd("notification listeners", "settings get secure enabled_notification_listeners"),
        cmd("screen on appop", "appops get \(pkg) TURN_SCREEN_ON"),
        cmd("screensaver", "settings get secure screensaver_components"),
        cmd("home holder", "cmd role get-role-holders android.app.role.HOME"),
    ])

    /// What Run All does, in the order setup-all.sh runs its groups.
    public static let all = [access, overlay, display, saver, home, notify]

    /// Android keeps every enabled accessibility service in one colon separated setting. Writing only Visor's name would
    /// switch off every other service, so the list is read, Visor's entry added and the whole list written back.
    public enum Overlay {
        static let service = "\(pkg)/\(pkg).PsService"
        static let short = "\(pkg)/.PsService"
        static let key = "enabled_accessibility_services"

        /// Drops blanks, "null", spaces and repeats, keeps the order.
        static func clean(_ list: String) -> String {
            var seen: Set<String> = [], out: [String] = []
            for e in list.split(separator: ":", omittingEmptySubsequences: true) {
                let x = String(e.filter { !$0.isWhitespace })
                if !x.isEmpty, x != "null", seen.insert(x).inserted { out.append(x) }
            }
            return out.joined(separator: ":")
        }

        static func hasDeck(_ list: String) -> Bool { clean(list).split(separator: ":").contains { $0 == service || $0 == short } }

        static func withDeck(_ list: String) -> String {
            let c = clean(list)
            if hasDeck(c) { return c }
            return c.isEmpty ? service : c + ":" + service
        }

        /// The value goes inside single quotes on the TV's shell, so anything unusual is refused rather than quoted.
        static func safe(_ v: String) -> Bool {
            v.utf8.allSatisfy { c in (c >= 48 && c <= 57) || (c >= 65 && c <= 90) || (c >= 97 && c <= 122) || "._/:$-".utf8.contains(c) }
        }

        static func put(_ value: String) -> String { "settings put secure \(key) '\(value)'" }
    }

    // MARK: - Running

    /// One shell line on the TV, and everything it printed.
    public typealias Shell = (String) async throws -> String
    public typealias Log = (String) -> Void

    public enum State: Sendable, Equatable { case running, done, ignored, failed }

    public struct Progress: Sendable, Equatable {
        public let list: String
        public let step: Int
        public let state: State
    }

    private static let sentinel = "__VLEXIT__"

    /// The command, then its exit code on a marked line.
    static func wrap(_ command: String) -> String { "\(command); echo \(sentinel)$?" }

    /// The output without the marker line, and the exit code (-1 when the marker is missing).
    static func split(_ raw: String) -> (text: String, code: Int) {
        let s = String(String.UnicodeScalarView(raw.unicodeScalars.filter { $0 != "\r" }))
        let trimmed = s.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let r = trimmed.range(of: sentinel, options: .backwards), let code = Int(trimmed[r.upperBound...]), code >= 0 else { return (trimmed, -1) }
        return (trimmed[..<r.lowerBound].trimmingCharacters(in: .whitespacesAndNewlines), code)
    }

    private static func exec(_ sh: Shell, _ log: Log, _ command: String, _ isolation: isolated (any Actor)?) async throws -> (text: String, code: Int) {
        log("+ " + command)
        let o = split(try await sh(wrap(command)))
        if !o.text.isEmpty { log(o.text) }
        return o
    }

    /// Runs the lists one after the other. Every command is shown before it runs, a step that fails is reported and the
    /// others still run. Returns the titles of the failed steps. Throws when the connection breaks.
    public static func run(_ lists: [List], shell: Shell, log: Log, progress: (Progress) -> Void = { _ in },
                           isolation: isolated (any Actor)? = #isolation) async throws -> [String] {
        var failed: [String] = []
        for list in lists {
            log("== " + list.title)
            for (i, step) in list.steps.enumerated() {
                progress(Progress(list: list.id, step: i, state: .running))
                var state = State.done
                do {
                    if let command = step.command {
                        let o = try await exec(shell, log, command, isolation)
                        if o.code != 0 {
                            if step.required {
                                state = .failed
                                log("! \(step.title) did not finish (exit \(o.code < 0 ? "unknown" : String(o.code)))")
                            } else {
                                state = .ignored
                                log("  (ignored, this one is harmless to fail)")
                            }
                        }
                    } else if !(try await runOverlay(shell: shell, log: log, isolation: isolation)) {
                        state = .failed
                    }
                } catch {
                    progress(Progress(list: list.id, step: i, state: .failed))
                    throw error
                }
                if state == .failed { failed.append(step.title) }
                progress(Progress(list: list.id, step: i, state: state))
            }
        }
        log(failed.isEmpty ? "done." : "done, but these did not finish: " + failed.joined(separator: ", "))
        return failed
    }

    /// Read the list, add only Visor's entry, write it back, switch accessibility on, read it again.
    static func runOverlay(shell: Shell, log: Log, isolation: isolated (any Actor)? = #isolation) async throws -> Bool {
        let current = try await exec(shell, log, "settings get secure " + Overlay.key, isolation)
        if current.code != 0 { return false }
        let now = Overlay.clean(current.text)
        var wanted = now
        if Overlay.hasDeck(now) {
            log("Visor is already listed, keeping the list as it is")
        } else {
            wanted = Overlay.withDeck(now)
            if !Overlay.safe(wanted) {
                log("! the current list has unexpected characters, not touching it: " + now)
                return false
            }
            log("writing: " + wanted)
            if try await exec(shell, log, Overlay.put(wanted), isolation).code != 0 { return false }
        }
        if try await exec(shell, log, "settings put secure accessibility_enabled 1", isolation).code != 0 { return false }
        let after = Overlay.clean(try await exec(shell, log, "settings get secure " + Overlay.key, isolation).text)
        if after != wanted {
            log("! the TV did not keep the new list (it reads: \(after.isEmpty ? "empty" : after))."
                + " If the TV log says 'disallowed by device admin policy', see docs/adb-commands.md, The overlay service")
            return false
        }
        log("done. In Visor Setup → Pad, PS Overlay should say ON.")
        return true
    }
}
