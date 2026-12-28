import SwiftUI
import VisorCore

/// One thing at a time, one big button.
struct ShareView: View {
    let model: ShareModel

    var body: some View {
        NavigationStack {
            VStack(spacing: 18) {
                Spacer(minLength: 0)
                picture
                VStack(spacing: 6) {
                    Text(head).font(.title2.bold())
                    if !help.isEmpty { Text(help).foregroundStyle(.secondary) }
                    if !model.title.isEmpty { Text(model.title).font(.footnote).foregroundStyle(.secondary).lineLimit(2) }
                }
                .multilineTextAlignment(.center)
                Spacer(minLength: 0)
                buttons
            }
            .padding(24)
            .frame(maxWidth: 460)
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .navigationTitle("Play on TV")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button(ended ? "Close" : "Cancel", systemImage: "xmark", role: .cancel) { if ended { model.close() } else { model.cancel() } }
                }
            }
            .animation(.smooth, value: model.phase)
            .sensoryFeedback(.success, trigger: isPlaying) { _, now in now }
        }
        .tint(Color(red: 1, green: 0.18, blue: 0.59))
        .preferredColorScheme(.dark)
    }

    private var isPlaying: Bool { if case .playing = model.phase { true } else { false } }

    /// Nothing is under way that Cancel could end.
    private var ended: Bool {
        switch model.phase {
        case .working, .waiting: false
        case .playing, .stopping, .openApp, .failed: true
        }
    }

    @ViewBuilder private var picture: some View {
        switch model.phase {
        case .working, .stopping: ProgressView().controlSize(.extraLarge).frame(height: 72)
        case .waiting: symbol("tv.badge.wifi", .accentColor)
        case .playing: symbol("checkmark.circle.fill", .green)
        case .openApp: symbol("arrow.up.forward.app", .accentColor)
        case .failed: symbol("exclamationmark.triangle.fill", .orange)
        }
    }

    private func symbol(_ name: String, _ color: Color) -> some View {
        Image(systemName: name).font(.system(size: 60)).foregroundStyle(color).frame(height: 72).accessibilityHidden(true)
    }

    private var head: String {
        switch model.phase {
        case .working(let what): what
        case .waiting(let a), .playing(let a): a.title
        case .stopping: "Stopping on the TV"
        case .openApp: "Open Visor Link"
        case .failed(let head, _, _): head
        }
    }

    private var help: String {
        switch model.phase {
        case .working, .stopping: ""
        case .waiting(let a): a.help
        case .playing: "This device is not needed while it plays."
        case .openApp: "It is waiting there and starts by itself."
        case .failed(_, let help, _): help
        }
    }

    @ViewBuilder private var buttons: some View {
        switch model.phase {
        case .playing:
            big("Done") { model.close() }
            Button("Stop on the TV", role: .destructive) { model.stop() }
        case .openApp: big("Close") { model.close() }
        case .failed(_, _, let again):
            if again { big("Try Again") { model.again() } } else { big("Close") { model.close() } }
            if again, model.forApp != nil { Button("Open in Visor Link") { model.toApp() } }
        case .working, .waiting, .stopping: EmptyView()
        }
    }

    private func big(_ title: String, _ run: @escaping @MainActor () -> Void) -> some View {
        Button(action: run) { Text(title).frame(maxWidth: .infinity) }
            .buttonStyle(.glassProminent)
            .controlSize(.large)
    }
}
