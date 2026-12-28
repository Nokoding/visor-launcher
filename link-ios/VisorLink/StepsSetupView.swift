import SwiftUI
import VisorCore

/// Visor's guided setup, one step per screen. The TV says which step is open and watches it, so a finished one moves on
/// by itself. When all is done the step that was tapped runs: the real try. StepPages opens it.
struct StepsSetupView: View {
    /// The step whose button opened this, run when the setting up is done.
    let pending: String?
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityReduceMotion) private var calm
    @State private var tried = false
    private var steps: StepsModel { app.steps }
    private var id: String { pending ?? "adb.connect" }
    private var ready: Bool { steps.guide?.ready == true }

    var body: some View {
        GuideFrame(progress: steps.guide?.progress ?? 0, close: { dismiss() }) {
            content.id(steps.guide?.now?.id ?? (ready ? "ready" : "asking")).transition(.guide(forward: true, calm: calm))
        }
        .animation(calm ? .easeOut(duration: 0.15) : .snappy(duration: 0.4), value: steps.guide?.now?.id)
        .task {
            steps.forgetGuide()
            await steps.load(app, quiet: true)
            // the TV is asked for as long as the guide is on screen, so a step done there is noticed
            repeat {
                await steps.loadGuide(app)
                if ready && !tried && steps.running == nil && !app.demo {
                    tried = true
                    await steps.load(app, quiet: true)
                    steps.run(id, app)
                }
                try? await Task.sleep(for: .milliseconds(1500))
            } while !Task.isCancelled && !app.demo
        }
        .onDisappear { steps.stopAsking() }
    }

    @ViewBuilder private var content: some View {
        if ready {
            real
        } else if let step = steps.guide?.now {
            one(step)
        } else {
            GuideStep(title: "Looking for Your TV", text: "Keep the TV on and on this Wi-Fi.",
                      now: steps.guideTrouble.map { .trouble("\($0.words) Code: \($0.code)") } ?? .waiting("Asking the TV")) {
                DrawnWindow(says: "The TV") { DrawnRow(icon: "tv", title: app.tv?.name ?? "Your TV", end: .none) }
            }
        }
    }

    /// The TV's words for its own step.
    private func one(_ step: TVGuide.Step) -> some View {
        let allow = step.act == "allow"
        let trouble: StepTrouble? = allow ? steps.allowTrouble ?? steps.guideTrouble : steps.guideTrouble
        let now: GuideNow = if let trouble { .trouble("\(trouble.words) Code: \(trouble.code)") }
            else if allow && steps.allowing { .waiting("Waiting for the TV") }
            else if step.state == "failed" { .trouble("\(step.why) Code: \(step.code)") }
            else if step.state == "working" { .waiting("Watching the TV") }
            else { .open }
        let main: GuideAction? = step.button.isEmpty ? nil
            : .init(step.button, off: allow && steps.allowing) { if allow { steps.allow(app) } else { steps.guideDo(step.act, app) } }
        let text = allow && steps.card != nil ? "Check that the code matches, then press OK on the TV's remote." : step.say
        return GuideStep(title: step.title, text: text, now: now, main: main,
                         small: allow && steps.allowing ? .init("Cancel") { steps.stopAsking() } : nil) {
            DrawnWindow(step.page, says: "On the TV, \(step.page), \(step.row)") {
                DrawnRow(title: step.row, end: .none, tap: true)
            }
        } extra: {
            if allow, let code = steps.card { Text(code).font(.system(.largeTitle, design: .monospaced).bold()) }
        }
    }

    private var real: some View {
        let result = steps.results[id]
        let title = StepPage.of(id, title: steps.step(id)?.title ?? "").title
        let works = result.map { !$0.failed } ?? false
        let now: GuideNow = if let result { result.failed ? .trouble("\(result.text) Code: \(result.code)") : .open }
            else { .waiting("Trying it on the TV") }
        let main: GuideAction? = result == nil ? nil
            : works ? .init("Done") { dismiss() } : .init("Try Again", off: steps.running != nil) { steps.run(id, app) }
        return GuideStep(title: works ? "All Set" : "Try It", text: works ? "\(title) worked." : "Running \(title) on the TV.", now: now, main: main) {
            if works {
                GuideCheck()
            } else {
                DrawnWindow("On the TV", says: title) { DrawnRow(icon: "play", title: title, end: .none, tap: true) }
            }
        }
    }
}
