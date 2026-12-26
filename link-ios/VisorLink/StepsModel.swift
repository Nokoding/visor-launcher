import SwiftUI
import UIKit
import VisorCore

/// The state of Visor's one tap jobs: the TV's list, the last result of each while the app runs, and the one picture and report,
/// which live in the temporary folder only as long as the screen does. Nothing here is logged or saved.
/// Not run against a real TV.
@MainActor @Observable
final class StepsModel {
    struct Outcome: Equatable {
        let failed: Bool
        let text, code: String
        let lines: [String]
    }

    struct Got {
        let url: URL
        /// The picture itself, nil for a report.
        let picture: UIImage?
        /// The names inside a report.
        let inside: [String]
    }

    private(set) var list: TVStepList?
    private(set) var old = false
    private(set) var trouble: StepTrouble?
    private(set) var loading = false
    private(set) var running: String?
    /// Set Up Everything has worked from this device for this TV.
    private(set) var ranAll: Bool = UserDefaults.standard.bool(forKey: "deckSetupDone")
    private(set) var results: [String: Outcome] = [:]
    private(set) var files: [String: Got] = [:]
    private(set) var allowing = false
    /// The code on the TV's card while it is up.
    private(set) var card: String?
    private(set) var allowTrouble: StepTrouble?

    /// Visor's guided setup while its screen is open.
    private(set) var guide: TVGuide?
    private(set) var guideTrouble: StepTrouble?

    private var tv: PairedTV?
    private var job: Task<Void, Never>?
    private var asking: Task<Void, Never>?
    /// False once the screen was left, so nothing that arrives late is kept.
    private var open = false

    private static let folder = URL.temporaryDirectory.appending(path: "tv-steps", directoryHint: .isDirectory)

    init() { try? FileManager.default.removeItem(at: Self.folder) }

    private nonisolated struct Phone: TVSteps.Phone {
        let app: AppModel
        var quiet = false
        func call(_ method: String, _ path: String, timeout: Double, most: Int) async -> Wire.Reply? {
            await app.ask(method, path, timeout: timeout, most: most, quiet: quiet)
        }
        func sleep(seconds: Double) async { try? await Task.sleep(for: .seconds(seconds)) }
    }

    /// Another pairing: nothing is known about its setup.
    func forgetSetup() {
        ranAll = false
        UserDefaults.standard.removeObject(forKey: "deckSetupDone")
    }

    func step(_ id: String) -> TVStep? { list?.steps.first { $0.id == id } }

    /// `quiet` keeps the looking for a finished setup step out of the link log.
    func load(_ app: AppModel, quiet: Bool = false) async {
        open = true
        if app.demo { demo(app); return }
        if tv?.name != app.tv?.name { forget() }
        tv = app.tv
        guard app.tv != nil, !loading else { return }
        loading = true
        defer { loading = false }
        switch await TVSteps(phone: Phone(app: app, quiet: quiet)).load() {
        case .list(let l): (list, old, trouble) = (l, false, nil)
        case .old: (list, old, trouble) = (nil, true, nil)
        case .trouble(let t): trouble = t
        }
    }

    /// Another TV, or none: nothing of the old one stays.
    private func forget() {
        job?.cancel()
        asking?.cancel()
        (job, asking, running, list, old, trouble) = (nil, nil, nil, nil, false, nil)
        results = [:]
        (allowing, card, allowTrouble) = (false, nil, nil)
        wipe()
    }

    /// The screen was left: the picture and the report go. A step that runs on the TV is still followed.
    func leave() {
        open = false
        asking?.cancel()
        (asking, allowing, card, allowTrouble) = (nil, false, nil, nil)
        wipe()
    }

    private func wipe() {
        files = [:]
        try? FileManager.default.removeItem(at: Self.folder)
    }

    func run(_ id: String, _ app: AppModel) {
        guard running == nil, !app.demo, let step = step(id) else { return }
        running = id
        results[id] = nil
        if let old = files.removeValue(forKey: id) { try? FileManager.default.removeItem(at: old.url.deletingLastPathComponent()) }
        job = Task {
            let steps = TVSteps(phone: Phone(app: app))
            guard let got = await steps.run(id), !Task.isCancelled else { return }
            let (run, end) = got
            var out = Outcome(failed: end.state == "failed", text: end.text.isEmpty ? (end.state == "failed" ? "The step failed. Tap Run again." : "Done") : end.text,
                              code: end.code, lines: end.lines)
            if !out.failed, step.gives != "text", let run {
                let data = await steps.file(of: run, gives: step.gives)
                if Task.isCancelled { return }
                if let data, open, keep(data, id: id, name: end.file?.name ?? "", gives: step.gives) {
                    // kept and shown under the row
                } else {
                    out = Outcome(failed: true, text: open ? "The file did not arrive. Tap Run again." : "You left before the file arrived. Tap Run again.", code: "file", lines: end.lines)
                }
            }
            results[id] = out
            running = nil
            if id == "setup.all" && !out.failed {
                ranAll = true
                UserDefaults.standard.set(true, forKey: "deckSetupDone")
            }
            await load(app, keepOpen: open)
        }
    }

    private func load(_ app: AppModel, keepOpen: Bool) async {
        await load(app)
        open = keepOpen
    }

    private func keep(_ data: Data, id: String, name: String, gives: String) -> Bool {
        let picture = gives == "image" ? UIImage(data: data) : nil
        if gives == "image" && picture == nil { return false }
        let dir = Self.folder.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        let url = dir.appending(path: TVSteps.fileName(name, gives: gives))
        do {
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            try data.write(to: url, options: .atomic)
        } catch {
            return false
        }
        files[id] = Got(url: url, picture: picture, inside: gives == "zip" ? ZipPeek.names(in: data) : [])
        return true
    }

    func allow(_ app: AppModel) {
        guard !allowing, !app.demo else { return }
        (allowing, card, allowTrouble) = (true, nil, nil)
        asking = Task {
            let answer = await TVSteps(phone: Phone(app: app)).allow { code in
                await MainActor.run { self.card = code }
            }
            if Task.isCancelled { return }
            (allowing, card) = (false, nil)
            if case .no(let why) = answer { allowTrouble = why }
            await load(app)
        }
    }

    func stopAsking() {
        asking?.cancel()
        (asking, allowing, card) = (nil, false, nil)
    }

    // MARK: - Guided setup

    func forgetGuide() { (guide, guideTrouble) = (nil, nil) }

    func loadGuide(_ app: AppModel) async {
        if app.demo { demoGuide(); return }
        switch await TVSteps(phone: Phone(app: app, quiet: true)).guide() {
        case .guide(let g):
            // a step that moved on clears what the last tap said
            if g.now?.id != guide?.now?.id { (guideTrouble, allowTrouble) = (nil, nil) }
            guide = g
        case .trouble(let t): guideTrouble = t
        }
    }

    func guideDo(_ act: String, _ app: AppModel) {
        guideTrouble = nil
        Task {
            guideTrouble = await TVSteps(phone: Phone(app: app)).guideDo(act)
            await loadGuide(app)
        }
    }

    // MARK: - For the pictures

    private func demoGuide() {
#if DEBUG
        let done: [String: Any] = ["id": "allow", "state": "done"]
        let step: [String: Any] = ["id": "wireless", "title": "WIRELESS DEBUGGING", "say": "Turn Wireless debugging on at the TV.",
                                   "button": "OPEN IT ON THE TV", "do": "wireless", "state": "todo", "page": "Developer options", "row": "Wireless debugging"]
        let more: [[String: Any]] = [["id": "developer", "state": "done"], ["id": "overlay", "state": "done"]]
        let steps = [done] + more + [step, ["id": "pair", "state": "todo"], ["id": "connect", "state": "todo"]]
        guide = (try? JSONSerialization.data(withJSONObject: ["ready": false, "current": "wireless", "steps": steps])).flatMap(TVGuide.read)
#endif
    }

    private func demo(_ app: AppModel) {
#if DEBUG
        guard list == nil else { return }
        func row(_ id: String, _ group: String, _ title: String, _ about: String, ok: Bool = true, why: String = "", whyText: String = "", gives: String = "text", tv: String = "") -> [String: Any] {
            ["id": id, "group": group, "title": title, "about": about, "ok": ok, "why": why, "whyText": whyText, "gives": gives, "tv": tv]
        }
        let rows = [
            row("test.mouse", "tests", "MOUSE AND KEYBOARD CHECK", "Moves the pointer and types on a test page, then says what worked."),
            row("test.play", "tests", "PLAY TEST", "Plays a short clip from the TV in a player you pick.", tv: "WORKED IN VLC"),
            row("test.iphone", "tests", "IPHONE ALERTS TEST", "Opens the alerts test on the TV."),
            row("test.iphone.broadcast", "tests", "SET UP IPHONE ALERTS", "Opens the iPhone test with the TV already showing itself."),
            row("setup.all", "setup", "RUN ALL SETUP", "Does every setup line, one after the other."),
            row("setup.mic", "setup", "MICROPHONE", "Lets Visor hear the remote's microphone."),
            row("adb.pair", "fix", "START PAIRING", "Pairs Visor with its own TV. Watch the TV and follow it."),
            row("adb.connect", "fix", "CONNECT VISOR'S ADB", "Connects Visor to its own TV again.", ok: false, why: "adbunpaired", whyText: "Visor never paired its own ADB"),
            row("deck.restart", "fix", "RESTART VISOR", "Closes Visor and opens it again."),
            row("tv.picture", "fix", "TAKE A TV PICTURE", "Takes one picture of what the TV shows now.", gives: "image"),
            row("tv.report", "fix", "MAKE A TV REPORT", "Puts what is needed to find a fault into one file.", gives: "zip"),
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: ["deck": "2.67", "allowed": true, "adb": app.demoOpen == "stepsfix" ? "unpaired" : "ready", "steps": rows]),
              let l = TVStepList.read(data) else { return }
        list = l
        results["test.mouse"] = Outcome(failed: false, text: "ALL WORKED", code: "", lines: ["MOUSE: WORKED", "KEYBOARD: WORKED"])
        results["setup.mic"] = Outcome(failed: false, text: "DONE", code: "", lines: [])
        let drawn = UIGraphicsImageRenderer(size: CGSize(width: 640, height: 360)).image { c in
            UIColor(red: 0.07, green: 0.03, blue: 0.12, alpha: 1).setFill()
            c.fill(CGRect(x: 0, y: 0, width: 640, height: 360))
            UIColor(red: 1, green: 0.18, blue: 0.59, alpha: 1).setFill()
            c.cgContext.fillEllipse(in: CGRect(x: 380, y: 90, width: 140, height: 140))
        }
        if let png = drawn.pngData(), keep(png, id: "tv.picture", name: "picture.png", gives: "image") {
            results["tv.picture"] = Outcome(failed: false, text: "PICTURE TAKEN", code: "", lines: [])
        }
        let url = Self.folder.appending(path: "visor-report.zip")
        if (try? Data([0x50, 0x4B]).write(to: url)) != nil {
            files["tv.report"] = Got(url: url, picture: nil, inside: ["report.txt", "linklog.txt", "logcat.txt", "bluetooth.txt"])
            results["tv.report"] = Outcome(failed: false, text: "REPORT READY", code: "", lines: [])
        }
#endif
    }
}
