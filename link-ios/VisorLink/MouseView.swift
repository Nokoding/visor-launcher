import SwiftUI
import VisorCore

/// The trackpad, the remote's buttons, the keyboard and the gyro, on one screen.
struct MouseView: View {
    private enum Surface: String, CaseIterable { case trackpad = "Trackpad", arrows = "Arrows" }

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.scenePhase) private var phase
    @State private var remote = Remote()
    @State private var surface = Surface.trackpad
    @State private var options = false
    /// The session was given up because the app went to the background.
    @State private var paused = false
    /// Falls back to false by itself when the finger goes, also when the system takes the touch away.
    @GestureState private var holdingGyro = false
    @GestureState private var holdingOK = false

    private var typing: Bool {
        get { remote.typing }
        nonmutating set { remote.typing = newValue }
    }

    var body: some View {
        NavigationStack {
            GeometryReader { space in
                // the keyboard takes height, which would make an upright screen look wide: then ask how it is held
                let wide = typing ? Self.heldSideways : space.size.width > space.size.height
                // little room left, as with the keyboard up on a phone held sideways: the pad alone
                let tight = space.size.height < 260
                let low = space.size.height < 420
                let layout = wide ? AnyLayout(HStackLayout(spacing: 16)) : AnyLayout(VStackLayout(spacing: 14))
                layout {
                    VStack(spacing: 10) {
                        if !low {
                            Picker("Surface", selection: $surface) {
                                ForEach(Surface.allCases, id: \.self) { Text($0.rawValue) }
                            }
                            .pickerStyle(.segmented)
                            .frame(maxWidth: 360)
                        }
                        pad(low: low).frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                    if !tight || wide {
                        controls(tight: tight)
                            .frame(maxWidth: wide ? 330 : 520)
                            .disabled(!remote.ready)
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .background(Color.night)
            .background { TypingInput(open: typing, kind: remote.fieldKind, remote: remote).frame(width: 0, height: 0) }
            .navigationTitle("Mouse and Keyboard")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("Close", systemImage: "xmark") { dismiss() }
                }
                if typing {
                    // Apple's own button, so iOS does not ask about the clipboard
                    ToolbarItem(placement: .primaryAction) {
                        PasteButton(payloadType: String.self) { parts in
                            let text = parts.joined(separator: "\n")
                            Task { @MainActor in remote.paste(text) }
                        }
                        .labelStyle(.iconOnly)
                    }
                }
                ToolbarItem(placement: .primaryAction) {
                    Button("Options", systemImage: "slider.horizontal.3") { options = true }
                        .popover(isPresented: $options) { MouseOptions(tellsFields: remote.tellsFields).presentationCompactAdaptation(.popover) }
                }
            }
        }
        .sensoryFeedback(.impact(weight: .light), trigger: remote.clicks)
        .onAppear {
            UIApplication.shared.isIdleTimerDisabled = true
            remote.start(model)
        }
        .onDisappear {
            // a video this device serves keeps the screen awake by itself
            UIApplication.shared.isIdleTimerDisabled = model.play.keepsAwake
            remote.stop()
        }
        .onChange(of: phase) { _, new in
            switch new {
            case .background:
                paused = true
                remote.stop()
            case .inactive: remote.left()
            case .active:
                // back from the background: the session is gone, ask for a new one
                if paused {
                    paused = false
                    remote.start(model)
                } else {
                    remote.back()
                }
            @unknown default: break
            }
        }
        // the keyboard can close by itself: Done, a swipe down, the iPad's own key
        .onChange(of: remote.keyboardOpen) { _, open in typing = open }
        .onChange(of: holdingGyro) { _, held in remote.aim(held) }
        .onChange(of: holdingOK) { _, held in remote.hold(Keys.enter, held) }
        #if DEBUG
        .task { await pose() }
        #endif
    }

    #if DEBUG
    /// For the pictures: the other faces of this screen.
    private func pose() async {
        guard model.demo, let open = model.demoOpen else { return }
        try? await Task.sleep(for: .seconds(1.5))
        switch open {
        case "mousearrows": surface = .arrows
        case "mousekeys": typing = true
        case "mouseadb": remote.show(.failed(Control.Answer.noADB.words ?? ""))
        case "mousewide":
            let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
            scene?.requestGeometryUpdate(.iOS(interfaceOrientations: .landscapeRight))
        default: break
        }
    }
    #endif

    private static var heldSideways: Bool {
        UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first?.effectiveGeometry.interfaceOrientation.isLandscape ?? false
    }

    // MARK: - The surface

    private func pad(low: Bool) -> some View {
        ZStack {
            RoundedRectangle(cornerRadius: 30).fill(Color(red: 0.09, green: 0.063, blue: 0.122))
            switch remote.state {
            case .connected:
                if surface == .trackpad {
                    if !low {
                        Text("Tap to click. Two fingers scroll, or tap to right click.\nTap, then hold to drag.")
                            .font(.footnote).foregroundStyle(.tertiary).multilineTextAlignment(.center)
                            .padding(20)
                            .frame(maxHeight: .infinity, alignment: .bottom)
                            .accessibilityHidden(true)
                    }
                    Trackpad { remote.take($0) }
                } else {
                    arrows
                }
            case .connecting: waiting("Connecting")
            case .asking: waiting("The TV is asking. Press OK on its remote.")
            case .failed(let why):
                ScrollView {
                    VStack(spacing: 16) {
                        Image(systemName: "exclamationmark.triangle").font(.title).foregroundStyle(.orange).accessibilityHidden(true)
                        Text(why).multilineTextAlignment(.center)
                        Button("Try Again") { remote.start(model) }
                            .buttonStyle(.glassProminent)
                            .controlSize(.large)
                    }
                    .padding(24)
                    .frame(maxWidth: .infinity)
                }
                .scrollBounceBehavior(.basedOnSize)
                .defaultScrollAnchor(.center, for: .alignment)
            }
        }
        .animation(.smooth, value: remote.state)
    }

    private func waiting(_ words: LocalizedStringKey) -> some View {
        VStack(spacing: 16) {
            ProgressView().controlSize(.large)
            Text(words).multilineTextAlignment(.center)
        }
        .padding(24)
    }

    private var arrows: some View {
        GlassEffectContainer(spacing: 10) {
            Grid(horizontalSpacing: 10, verticalSpacing: 10) {
                GridRow {
                    gap
                    arrow("Up", "chevron.up", Keys.up)
                    gap
                }
                GridRow {
                    arrow("Left", "chevron.left", Keys.left)
                    okKey
                    arrow("Right", "chevron.right", Keys.right)
                }
                GridRow {
                    gap
                    arrow("Down", "chevron.down", Keys.down)
                    gap
                }
            }
        }
        .buttonBorderShape(.roundedRectangle(radius: 24))
        .aspectRatio(1, contentMode: .fit)
        .frame(maxWidth: 360, maxHeight: 360)
        .padding(18)
    }

    /// Down as long as the finger is, because holding OK opens menus on the TV.
    private var okKey: some View {
        Text("OK").font(.title2.bold())
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .foregroundStyle(.white)
            .glassEffect(.regular.tint(.accent).interactive(), in: .rect(cornerRadius: 24))
            .contentShape(.rect(cornerRadius: 24))
            .gesture(DragGesture(minimumDistance: 0).updating($holdingOK) { _, held, _ in held = true })
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { remote.press(Keys.enter) }
    }

    private var gap: some View { Color.clear.gridCellUnsizedAxes([.horizontal, .vertical]) }

    private func arrow(_ name: LocalizedStringKey, _ symbol: String, _ usage: UInt16) -> some View {
        Button { remote.press(usage) } label: {
            Image(systemName: symbol).font(.title2.bold()).frame(maxWidth: .infinity, maxHeight: .infinity)
        }
        .buttonStyle(.glass)
        .buttonRepeatBehavior(.enabled)
        .accessibilityLabel(name)
    }

    // MARK: - The buttons

    private func controls(tight: Bool) -> some View {
        VStack(spacing: 12) {
            if remote.lostText {
                Text("This TV takes plain US keys only.").font(.footnote).foregroundStyle(.secondary)
            }
            GlassEffectContainer(spacing: 10) {
                HStack(spacing: 10) {
                    media("Back", "arrow.uturn.backward", .back)
                    media("Home", "house", .home)
                    media("Play or Pause", "playpause", .playPause)
                    media("Volume Down", "speaker.minus", .volumeDown).buttonRepeatBehavior(.enabled)
                    media("Volume Up", "speaker.plus", .volumeUp).buttonRepeatBehavior(.enabled)
                }
            }
            if !tight {
                GlassEffectContainer(spacing: 12) {
                    HStack(spacing: 12) {
                        Button { typing.toggle() } label: {
                            Label("Keyboard", systemImage: typing ? "keyboard.chevron.compact.down" : "keyboard").frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.glass)
                        .controlSize(.large)
                        .disabled(!remote.canType)
                        if remote.hasGyro { gyroButton }
                    }
                }
            }
        }
        .contentShape(.rect)
        .simultaneousGesture(DragGesture(minimumDistance: 30).onEnded { if $0.translation.height > 50 { typing = false } })
    }

    private func media(_ name: LocalizedStringKey, _ symbol: String, _ key: ControlMessage.Media) -> some View {
        Button { remote.press(key) } label: {
            Image(systemName: symbol).font(.title3).frame(maxWidth: .infinity, minHeight: 34)
        }
        .buttonStyle(.glass)
        .accessibilityLabel(name)
    }

    /// Held, not tapped: let go and the pointer rests, so the hand can come back.
    private var gyroButton: some View {
        Label("Hold for Gyro", systemImage: "gyroscope")
            .font(.body.weight(.medium))
            .frame(maxWidth: .infinity, minHeight: 50)
            .foregroundStyle(remote.aiming ? Color.white : Color.accent)
            .glassEffect(remote.aiming ? .regular.tint(.accent).interactive() : .regular.interactive(), in: .capsule)
            .contentShape(.capsule)
            .gesture(DragGesture(minimumDistance: 0).updating($holdingGyro) { _, held, _ in held = true })
            .opacity(remote.ready ? 1 : 0.4)
            .allowsHitTesting(remote.ready)
            .accessibilityAddTraits(.isButton)
            .accessibilityAction { remote.aim(!remote.aiming) }
    }
}

private struct MouseOptions: View {
    /// What the TV said about it, nil when there is no connection.
    let tellsFields: Bool?
    @AppStorage(Remote.trackpadSpeed) private var trackpad = 1.0
    @AppStorage(Remote.gyroSpeed) private var gyro = 1.0
    @AppStorage(Remote.followFields) private var follows = true

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            slider("Trackpad Speed", $trackpad)
            slider("Gyro Speed", $gyro)
            VStack(alignment: .leading, spacing: 4) {
                Toggle("Keyboard Opens by Itself", isOn: $follows).font(.headline)
                Text(tellsFields == false ? "The TV cannot tell. It needs Visor 2.67 with its overlay service on." : "When a text field is picked on the TV.")
                    .font(.footnote).foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(20)
        .frame(width: 300)
    }

    private func slider(_ name: LocalizedStringKey, _ value: Binding<Double>) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(name).font(.headline)
            Slider(value: value, in: 0.3...2.5) {
                Text(name)
            } minimumValueLabel: {
                Image(systemName: "tortoise").accessibilityLabel("Slower")
            } maximumValueLabel: {
                Image(systemName: "hare").accessibilityLabel("Faster")
            }
        }
    }
}
