import SwiftUI
import VisorCore

/// While a file of this device plays on the TV. The screen stays awake and goes dark after a while.
struct PlayingView: View {
    @Environment(AppModel.self) private var app
    @Environment(PlayCenter.self) private var play
    @Environment(\.dismiss) private var dismiss
    @State private var dimmed = false
    @State private var touches = 0
    @State private var mouse = false

    static let dimAfter = 12.0

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    Image(systemName: "play.tv").font(.system(size: 72)).foregroundStyle(.tint).accessibilityHidden(true)
                    Text("Playing on the TV").font(.largeTitle.bold()).multilineTextAlignment(.center)
                    VStack(spacing: 4) {
                        if let title = play.item?.title { Text(title).font(.headline).lineLimit(2) }
                        if case .playing(let a) = play.phase, !a.player.isEmpty { Text("In \(a.player)").foregroundStyle(.secondary) }
                    }
                    .multilineTextAlignment(.center)
                    Text("Keep Visor Link open: the video comes from this \(UIDevice.current.model).")
                        .multilineTextAlignment(.center)
                    Group {
                        if let read = play.read {
                            Text("The TV has read \(read, format: .percent.precision(.fractionLength(0))) of it.")
                        } else {
                            Text("Waiting for the TV to ask for the video.")
                        }
                    }
                    .font(.footnote).foregroundStyle(.secondary)
                    if play.stopping {
                        HStack(spacing: 12) {
                            ProgressView()
                            Text("Stopping on the TV")
                        }
                    }
                    GlassEffectContainer(spacing: 12) {
                        VStack(spacing: 12) {
                            Button { mouse = true } label: {
                                Label("Mouse and Keyboard", systemImage: "computermouse").frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.glassProminent)
                            Button(role: .destructive) { play.stop() } label: {
                                Label(play.stopping ? "Do Not Wait" : "Stop", systemImage: "stop.fill").frame(maxWidth: .infinity)
                            }
                            .buttonStyle(.glass)
                            .tint(.red)
                        }
                    }
                    .controlSize(.large)
                    .frame(maxWidth: 360)
                    .padding(.top, 12)
                }
                .padding(24)
                .frame(maxWidth: .infinity)
            }
            .scrollBounceBehavior(.basedOnSize)
            .defaultScrollAnchor(.center, for: .alignment)
            .background(Color.night)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Hide", systemImage: "chevron.down") { dismiss() }
                }
            }
        }
        .simultaneousGesture(TapGesture().onEnded { touches += 1 })
        .overlay {
            if dimmed {
                // nearly black, the screen itself stays on
                Color.black.opacity(0.97)
                    .ignoresSafeArea()
                    .overlay(alignment: .bottom) { Text("Tap to wake").font(.footnote).foregroundStyle(.white.opacity(0.3)).padding(.bottom, 40) }
                    .contentShape(.rect)
                    .onTapGesture {
                        dimmed = false
                        touches += 1
                    }
                    .accessibilityAddTraits(.isButton)
                    .transition(.opacity)
            }
        }
        .statusBarHidden(dimmed)
        .persistentSystemOverlays(dimmed ? .hidden : .automatic)
        .animation(.easeInOut(duration: 0.6), value: dimmed)
        .task(id: [touches, mouse ? 1 : 0]) {
            guard !mouse, !UIAccessibility.isVoiceOverRunning else { return }
            try? await Task.sleep(for: .seconds(Self.dimAfter))
            if !Task.isCancelled { dimmed = true }
        }
        .fullScreenCover(isPresented: $mouse) { MouseView() }
    }
}
