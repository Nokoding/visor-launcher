import SwiftUI
import VisorCore

/// The bar that slides up: a video was found, or what became of the one that was sent.
struct BrowserPanel: View {
    let close: () -> Void
    @Environment(AppModel.self) private var app
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var mouse = false

    private var browser: BrowserModel { .shared }
    private var play: BrowserPlay { .shared }

    private var bar: WebBar { browser.atStart ? .hidden : WebBar.of(page: browser.url, find: browser.find) }

    var body: some View {
        VStack {
            if play.phase != .idle {
                card { sent }
            } else if bar != .hidden {
                card { found }
            }
        }
        .animation(.smooth, value: play.phase)
        .animation(.smooth, value: bar)
        .fullScreenCover(isPresented: $mouse) { MouseView() }
        .sensoryFeedback(.success, trigger: bar) { old, now in if case .play = now, old == .hidden { true } else { false } }
    }

    private func card<Inside: View>(@ViewBuilder _ inside: () -> Inside) -> some View {
        VStack(alignment: .leading, spacing: 10) { inside() }
            .padding(18)
            .frame(maxWidth: 520, alignment: .leading)
            .glassEffect(.regular, in: .rect(cornerRadius: 28))
            .padding(.horizontal, 12)
            .padding(.bottom, 8)
            .transition(still ? .opacity : .move(edge: .bottom).combined(with: .opacity))
    }

    // MARK: - Found

    @ViewBuilder private var found: some View {
        switch bar {
        case .hidden:
            EmptyView()
        case .app:
            heading(browser.title, "It opens in its app on the TV.")
            big { browser.sendPage(app) }
        case .locked:
            Label("This site locks its video. Use its TV app.", systemImage: "lock")
        case .dash:
            Label("This video is DASH only, which is not supported yet.", systemImage: "exclamationmark.triangle")
        case .expired:
            Label("The video link ran out. Reload the page and press play.", systemImage: "clock.arrow.circlepath")
        case .play(let videos):
            if let first = videos.first {
                heading(browser.title, first.label)
                big { browser.send(first, app) }
                if first.plain == false { hint }
                if videos.count > 1 { others(Array(videos.dropFirst())) }
            }
        }
    }

    private func heading(_ head: String, _ line: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(head.isEmpty ? "Video" : head).font(.headline).lineLimit(2)
            Text(line).font(.footnote).foregroundStyle(.secondary).lineLimit(2)
        }
    }

    private func big(_ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label("Play on TV", systemImage: "play.tv").frame(maxWidth: .infinity)
        }
        .buttonStyle(.borderedProminent)
        .controlSize(.large)
    }

    private var hint: some View {
        Text("Keep Visor Link open. The TV gets the video through this \(UIDevice.current.model).")
            .font(.footnote)
            .foregroundStyle(.secondary)
    }

    private func others(_ videos: [WebVideo]) -> some View {
        Menu("Other Videos", systemImage: "list.bullet") {
            ForEach(videos) { video in
                Button(video.label) { browser.send(video, app) }
            }
        }
    }

    // MARK: - Sent

    @ViewBuilder private var sent: some View {
        switch play.phase {
        case .idle:
            EmptyView()
        case .sending:
            HStack(spacing: 12) {
                ProgressView()
                Text("Sending to the TV")
            }
            Button("Cancel", systemImage: "xmark", role: .destructive) { play.cancel() }
        case .waiting(let answer):
            heading(answer.title, answer.help)
            Button("Cancel", systemImage: "xmark", role: .destructive) { play.cancel() }
        case .playing(let answer):
            heading(answer.title, play.title)
            if play.stopping {
                HStack(spacing: 12) {
                    ProgressView()
                    Text("Stopping on the TV")
                }
            } else if play.through {
                hint
            } else {
                Text("This device is not needed while it plays.").font(.footnote).foregroundStyle(.secondary)
                if let video = play.direct {
                    Button("Not Playing? Send Through This \(UIDevice.current.model)") { browser.send(video, through: true, app) }
                }
            }
            HStack {
                Button("Mouse and Keyboard", systemImage: "computermouse") { mouse = true }
                Spacer()
                Button(play.stopping ? "Do Not Wait" : "Stop", systemImage: "stop.fill", role: .destructive) { play.stop() }
                // the TV plays a plain link by itself, so the bar can go
                if !play.through, !play.stopping {
                    Button("Hide", systemImage: "xmark") { play.clear() }.labelStyle(.iconOnly)
                }
            }
            .buttonStyle(.bordered)
        case .stopped(let head, let help):
            heading(head, help)
            again
        case .failed(let head, let help):
            heading(head, help)
            if app.tv == nil { pair } else { again }
        }
    }

    private var again: some View {
        HStack {
            if play.canRepeat { Button("Play Again", systemImage: "arrow.clockwise") { play.send(app) } }
            Spacer()
            Button("Clear", systemImage: "xmark") { play.clear() }
        }
        .buttonStyle(.bordered)
    }

    /// The pairing sheet belongs to the screen under the browser.
    private var pair: some View {
        HStack {
            Button("Pair", systemImage: "tv") {
                play.clear()
                close()
                let model = app
                Task {
                    try? await Task.sleep(for: .milliseconds(700))
                    model.sheet = .pair(nil)
                }
            }
            Spacer()
            Button("Clear", systemImage: "xmark") { play.clear() }
        }
        .buttonStyle(.bordered)
    }
}
