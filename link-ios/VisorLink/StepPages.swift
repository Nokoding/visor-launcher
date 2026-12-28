import SwiftUI
import VisorCore

// The pages that run Visor's one tap jobs. Which job is on which page is VisorCore's StepPlace.

/// Keeps the TV's list fresh and shows the guided setup, when a button or a failed run asks for it.
struct StepHost<Content: View>: View {
    /// Gets what opens the guide, with the step to run when it is done.
    @ViewBuilder let content: (_ setUp: @escaping (String) -> Void) -> Content
    @Environment(AppModel.self) private var app
    private var steps: StepsModel { app.steps }
    @State private var guiding: Guiding?
    @State private var visible = false

    private struct Guiding: Identifiable {
        let id: String
    }

    var body: some View {
        content { guiding = Guiding(id: $0) }
            .task(id: app.tv) {
                await steps.load(app)
                #if DEBUG
                if app.demo && app.demoOpen == "stepsfix" { guiding = Guiding(id: "setup.all") }
                #endif
            }
            .onAppear { visible = true }
            .onDisappear { visible = false }
            // a run that fails for want of Visor's ADB opens the guide
            .onChange(of: steps.results) { old, new in
                guard visible, guiding == nil, !app.demo else { return }
                if let hit = new.first(where: { $0.value.failed && TVGuide.opens(failed: $0.value.code) && old[$0.key] != $0.value }) {
                    guiding = Guiding(id: hit.key)
                }
            }
            .fullScreenCover(item: $guiding, onDismiss: { Task { await steps.load(app) } }) { StepsSetupView(pending: $0.id) }
            .refreshable { await steps.load(app) }
    }
}

/// What stands in the way of running anything: no TV, an old Visor, no answer, or still asking.
struct StepState: View {
    @Environment(AppModel.self) private var app
    private var steps: StepsModel { app.steps }

    var body: some View {
        if app.tv == nil {
            Section {
                Text("Pair this device with Visor first.")
                Button("Pair a TV", systemImage: "link") { app.sheet = .pair(nil) }
            }
        } else if steps.old {
            Section { TroubleLine(trouble: TVSteps.tooOld) }
        } else {
            if let t = steps.trouble {
                Section {
                    TroubleLine(trouble: t)
                    Button("Try Again", systemImage: "arrow.clockwise") { Task { await steps.load(app) } }
                }
            }
            if steps.list == nil && steps.loading {
                Section { HStack { ProgressView(); Text("Asking the TV").foregroundStyle(.secondary).padding(.leading, 6) } }
            }
        }
    }
}

/// What is wrong, what to tap, and a short code to read out.
struct TroubleLine: View {
    let trouble: StepTrouble

    var body: some View {
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(trouble.words)
                Text("Code: \(trouble.code)").font(.footnote.monospaced()).foregroundStyle(.secondary)
            }
        } icon: {
            Image(systemName: "exclamationmark.triangle").foregroundStyle(.orange)
        }
    }
}

private struct OutcomeView: View {
    let outcome: StepsModel.Outcome

    var body: some View {
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(outcome.text).textSelection(.enabled)
                if outcome.failed && !outcome.code.isEmpty { Text("Code: \(outcome.code)").font(.footnote.monospaced()).foregroundStyle(.secondary) }
            }
        } icon: {
            Image(systemName: outcome.failed ? "xmark.circle.fill" : "checkmark.circle.fill").foregroundStyle(outcome.failed ? .orange : .green)
                .accessibilityLabel(outcome.failed ? "Failed" : "Done")
        }
        .font(.subheadline)
        if !outcome.lines.isEmpty {
            DisclosureGroup("Details") {
                Text(outcome.lines.joined(separator: "\n")).font(.footnote.monospaced()).textSelection(.enabled).frame(maxWidth: .infinity, alignment: .leading)
            }
            .font(.subheadline)
        }
    }
}

/// One job as a row of a longer page.
struct StepRow: View {
    let step: TVStep
    let setUp: (String) -> Void
    @Environment(AppModel.self) private var app
    private var steps: StepsModel { app.steps }
    private var running: Bool { steps.running == step.id }
    private var page: StepPage { StepPage.of(step.id, title: step.title, about: step.about) }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(page.title).font(.headline)
                    if !page.about.isEmpty { Text(page.about).font(.footnote).foregroundStyle(.secondary) }
                }
                Spacer(minLength: 12)
                if running {
                    ProgressView().accessibilityLabel("Running")
                } else {
                    Button(page.button) { if TVGuide.opens(why: step.why) { setUp(step.id) } else { steps.run(step.id, app) } }
                        .buttonStyle(.bordered)
                        .disabled((!step.ok && !TVGuide.opens(why: step.why)) || steps.running != nil)
                        .accessibilityLabel("\(page.button) \(page.title)")
                }
            }
            if running { Text("Running on the TV").font(.footnote).foregroundStyle(.secondary) }
            // for the others the button opens the guide, so no extra words are needed
            if !step.ok && !running && !step.whyText.isEmpty && !TVGuide.opens(why: step.why) { Text(step.whyText).font(.footnote).foregroundStyle(.orange) }
            if let r = steps.results[step.id] {
                OutcomeView(outcome: r)
                if r.failed { Text(page.failed).font(.footnote).foregroundStyle(.secondary) }
            }
        }
        .padding(.vertical, 2)
    }
}

/// The page of one check, the TV Picture or the TV Report: one sentence, one button, the result.
struct StepDetail: View {
    let id: String
    @Environment(AppModel.self) private var app
    private var steps: StepsModel { app.steps }
    private var step: TVStep? { steps.step(id) }
    private var page: StepPage { StepPage.of(id, title: step?.title ?? "", about: step?.about ?? "") }
    private var running: Bool { steps.running == id }

    var body: some View {
        StepHost { setUp in
            Form {
                Section { Text(page.about) }
                StepState()
                if let step {
                    run(step, setUp)
                    result(step)
                    if let got = steps.files[id] { file(got) }
                } else if steps.list != nil {
                    Section { Text("Visor on the TV cannot do this. Update it to 2.67 or newer.").foregroundStyle(.secondary) }
                }
            }
        }
        .navigationTitle(page.title)
        .navigationBarTitleDisplayMode(.inline)
    }

    private func run(_ step: TVStep, _ setUp: @escaping (String) -> Void) -> some View {
        Section {
            Button {
                if TVGuide.opens(why: step.why) { setUp(id) } else { steps.run(id, app) }
            } label: {
                HStack(spacing: 10) {
                    if running { ProgressView() }
                    Text(running ? "Running on the TV" : page.button)
                }
                .frame(maxWidth: .infinity)
            }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
            .disabled((!step.ok && !TVGuide.opens(why: step.why)) || steps.running != nil)
            .listRowInsets(EdgeInsets())
            .listRowBackground(Color.clear)
        } footer: {
            if !step.ok && !running && !step.whyText.isEmpty && !TVGuide.opens(why: step.why) { Text(step.whyText).foregroundStyle(.orange) }
        }
    }

    private func result(_ step: TVStep) -> some View {
        Section("Result") {
            if let r = steps.results[id] {
                OutcomeView(outcome: r)
                if r.failed {
                    Text(page.failed).font(.subheadline)
                    fix
                }
            } else if !step.tv.isEmpty {
                Text("Last on the TV: \(step.tv)").foregroundStyle(.secondary)
            } else {
                Text("Not run yet").foregroundStyle(.secondary)
            }
        }
    }

    /// The page that helps.
    @ViewBuilder private var fix: some View {
        switch id {
        case "test.mouse": NavigationLink("Visor Setup", value: SettingsRoute.deckSetup)
        case "test.iphone": NavigationLink("iPhone and iPad Alerts", value: SettingsRoute.alerts)
        case "tv.report": NavigationLink("Visor's ADB", value: SettingsRoute.deckADB)
        default: EmptyView()
        }
    }

    private func file(_ got: StepsModel.Got) -> some View {
        Section {
            if let picture = got.picture {
                Image(uiImage: picture).resizable().scaledToFit().frame(maxHeight: 360).clipShape(.rect(cornerRadius: 12))
                    .frame(maxWidth: .infinity).accessibilityLabel("The TV screen")
                ShareLink(item: got.url) { Label("Share Picture", systemImage: "square.and.arrow.up") }
            } else {
                ForEach(got.inside, id: \.self) { name in
                    LabeledContent(name) { Text(TVSteps.reportLine(name)).font(.footnote) }
                }
                ShareLink(item: got.url) { Label("Share Report", systemImage: "square.and.arrow.up") }
            }
        } header: {
            Text(got.picture == nil ? "In the Report" : "Picture")
        } footer: {
            if got.picture == nil {
                Text("Addresses, device names, tokens, codes, passwords and note text are taken out. A picture in it shows whatever was on the screen. It is deleted from this device when you leave this page.")
            } else {
                Text("It is deleted from this device when you leave this page.")
            }
        }
    }
}
