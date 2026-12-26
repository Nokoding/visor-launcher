import SwiftUI

// The frame of a guided set up: a bar on top, one step on screen, one big button. Any set up of the app can use it.
//
//     GuideFrame(progress: 0.4, back: goBack, close: close) {
//         GuideStep(title: "Join Wi-Fi", text: "Any network will do.", main: .init("Open Settings", run: openSettings)) {
//             DrawnWindow(says: "The Wi-Fi switch") { DrawnRow(icon: "wifi", title: "Wi-Fi", end: .toggle(true), tap: true) }
//         }
//         .id(step)
//         .transition(.guide(forward: forward, calm: reduceMotion))
//     }

/// The bar, Back, Close, and what else is behind the small button with the dots.
struct GuideFrame<Content: View>: View {
    let progress: Double
    var back: (@MainActor () -> Void)?
    var more: (@MainActor () -> Void)?
    let close: @MainActor () -> Void
    @ViewBuilder let content: Content

    var body: some View {
        NavigationStack {
            ZStack { content }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Color(.systemBackground))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    if let back {
                        ToolbarItem(placement: .topBarLeading) { Button("Back", systemImage: "chevron.left", action: back).tint(.primary) }
                    }
                    ToolbarItem(placement: .principal) {
                        ProgressView(value: progress)
                            .frame(width: 110)
                            .animation(.snappy, value: progress)
                            .accessibilityLabel("Progress")
                    }
                    if let more {
                        ToolbarItem(placement: .topBarTrailing) { Button("Other Ways", systemImage: "ellipsis", action: more).tint(.primary) }
                    }
                    ToolbarItem(placement: .topBarTrailing) { Button("Close", systemImage: "xmark", action: close).tint(.primary) }
                }
        }
    }
}

struct GuideAction {
    let title: String
    var off = false
    let run: @MainActor () -> Void
    init(_ title: String, off: Bool = false, run: @escaping @MainActor () -> Void) {
        self.title = title
        self.off = off
        self.run = run
    }
}

nonisolated enum GuideNow: Equatable {
    case open
    /// The app is watching or working. It moves on by itself.
    case waiting(String)
    case trouble(String)
    case done
}

/// One step: a drawing, a title, a sentence, a big button and a small one.
struct GuideStep<Drawing: View, Extra: View>: View {
    let title: String
    let text: String
    var now: GuideNow = .open
    var main: GuideAction?
    var small: GuideAction?
    @ViewBuilder let drawing: Drawing
    /// Fields, a code, a list of choices.
    @ViewBuilder let extra: Extra

    @Environment(\.accessibilityReduceMotion) private var calm
    @Environment(\.horizontalSizeClass) private var width
    /// An iPad is held further away, and has the room.
    private var big: Bool { width == .regular }

    init(title: String, text: String, now: GuideNow = .open, main: GuideAction? = nil, small: GuideAction? = nil,
         @ViewBuilder drawing: () -> Drawing, @ViewBuilder extra: () -> Extra = { EmptyView() }) {
        self.title = title
        self.text = text
        self.now = now
        self.main = main
        self.small = small
        self.drawing = drawing()
        self.extra = extra()
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                drawing
                    .dynamicTypeSize(...DynamicTypeSize.xxLarge)
                    .opacity(now == .done ? 0.25 : 1)
                    .overlay { if now == .done { GuideCheck() } }
                    .scaleEffect(big ? 1.3 : 1)
                    .padding(.vertical, big ? 30 : 0)
                VStack(spacing: 10) {
                    Text(title).font(big ? .largeTitle.bold() : .title.bold()).accessibilityAddTraits(.isHeader)
                    Text(text).font(big ? .title3 : .body).foregroundStyle(.secondary)
                }
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)
                extra
                status
            }
            .frame(maxWidth: big ? 520 : 440)
            .padding(24)
            .frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollDismissesKeyboard(.interactively)
        .safeAreaBar(edge: .bottom) { buttons }
        .animation(calm ? .easeOut(duration: 0.15) : .snappy(duration: 0.35), value: now)
    }

    @ViewBuilder private var status: some View {
        switch now {
        case .open, .done: EmptyView()
        case .waiting(let what):
            HStack(spacing: 10) {
                ProgressView()
                Text(what).foregroundStyle(.secondary)
            }
            .font(.callout)
            .accessibilityElement(children: .combine)
            .transition(.opacity)
        case .trouble(let what):
            Label(what, systemImage: "exclamationmark.triangle.fill")
                .font(.callout)
                .foregroundStyle(.orange)
                .transition(.opacity)
        }
    }

    private var buttons: some View {
        VStack(spacing: 12) {
            if let main {
                Button(action: main.run) { Text(main.title).font(.headline).frame(maxWidth: .infinity).padding(.vertical, 6) }
                    .buttonStyle(.glassProminent)
                    .disabled(main.off || now == .done)
            }
            if let small {
                Button(small.title, action: small.run).font(.subheadline).buttonStyle(.borderless).disabled(now == .done)
            }
        }
        .controlSize(.large)
        .frame(maxWidth: 400)
        .padding(.horizontal, 24)
        .padding(.top, 14)
        .padding(.bottom, big ? 60 : 14)
        .frame(maxWidth: .infinity)
    }
}

/// The check mark over the drawing once iOS or the app says the step is done.
struct GuideCheck: View {
    @State private var there = false
    @Environment(\.accessibilityReduceMotion) private var calm

    var body: some View {
        Image(systemName: "checkmark.circle.fill")
            .font(.system(size: 84))
            .symbolRenderingMode(.palette)
            .foregroundStyle(.white, .green)
            .scaleEffect(there || calm ? 1 : 0.4)
            .opacity(there ? 1 : 0)
            .onAppear { withAnimation(calm ? .easeOut(duration: 0.15) : .bouncy(duration: 0.4)) { there = true } }
            .accessibilityLabel("Done")
    }
}

extension AnyTransition {
    static func guide(forward: Bool, calm: Bool) -> AnyTransition {
        calm ? .opacity : .asymmetric(insertion: .move(edge: forward ? .trailing : .leading).combined(with: .opacity),
                                      removal: .move(edge: forward ? .leading : .trailing).combined(with: .opacity))
    }
}

// MARK: Small drawings of what to tap somewhere else

/// A piece of another app's screen, drawn plainly.
struct DrawnWindow<Content: View>: View {
    var title: String?
    /// Read out instead of the drawing.
    let says: String
    @ViewBuilder let content: Content

    init(_ title: String? = nil, says: String, @ViewBuilder content: () -> Content) {
        self.title = title
        self.says = says
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let title {
                Text(title).font(.footnote.weight(.semibold)).foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 10)
            }
            VStack(spacing: 2) { content }.padding(8)
        }
        .frame(maxWidth: 330)
        .background(Color(.secondarySystemBackground), in: .rect(cornerRadius: 26))
        .overlay { RoundedRectangle(cornerRadius: 26).strokeBorder(.separator) }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(says)
        .accessibilityAddTraits(.isImage)
    }
}

struct DrawnRow: View {
    enum End { case none, chevron, toggle(Bool), number(Int) }
    var icon: String?
    let title: String
    var end: End = .chevron
    /// The one to tap.
    var tap = false

    var body: some View {
        HStack(spacing: 12) {
            if let icon {
                Image(systemName: icon).font(.footnote.weight(.semibold)).foregroundStyle(.white)
                    .frame(width: 28, height: 28)
                    .background(tap ? AnyShapeStyle(.tint) : AnyShapeStyle(.gray), in: .rect(cornerRadius: 7))
            }
            Text(title).font(.subheadline).fontWeight(tap ? .semibold : .regular).foregroundStyle(tap ? .primary : .secondary)
            Spacer(minLength: 8)
            switch end {
            case .none: EmptyView()
            case .chevron: Image(systemName: "chevron.right").font(.caption.bold()).foregroundStyle(.tertiary)
            case .toggle(let on): DrawnSwitch(on: on)
            case .number(let n): Image(systemName: "\(n).circle.fill").font(.title3).foregroundStyle(.tint)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 10)
        .modifier(DrawnTap(on: tap))
    }
}

struct DrawnSwitch: View {
    let on: Bool

    var body: some View {
        Capsule().fill(on ? AnyShapeStyle(.green) : AnyShapeStyle(.gray.opacity(0.4)))
            .frame(width: 44, height: 26)
            .overlay(alignment: on ? .trailing : .leading) { Circle().fill(.white).padding(2) }
    }
}

/// An app on a share sheet or the Home Screen.
struct DrawnApp: View {
    let icon: String
    let title: String
    var tap = false

    var body: some View {
        VStack(spacing: 6) {
            Image(systemName: icon).font(.title2).foregroundStyle(.white)
                .frame(width: 54, height: 54)
                .background(tap ? AnyShapeStyle(.tint) : AnyShapeStyle(.gray.opacity(0.5)), in: .rect(cornerRadius: 13))
            Text(title).font(.caption).fontWeight(tap ? .semibold : .regular).foregroundStyle(tap ? .primary : .secondary).lineLimit(1)
        }
        .padding(8)
        .modifier(DrawnTap(on: tap))
    }
}

/// A slow glow around the spot to tap. It stands still with Reduce Motion.
private struct DrawnTap: ViewModifier {
    let on: Bool
    @State private var bright = false
    @Environment(\.accessibilityReduceMotion) private var calm

    func body(content: Content) -> some View {
        content
            .background { if on { RoundedRectangle(cornerRadius: 16).fill(.tint.opacity(0.14)) } }
            .overlay { if on { RoundedRectangle(cornerRadius: 16).strokeBorder(.tint, lineWidth: 2).opacity(bright || calm ? 1 : 0.35) } }
            .onAppear {
                guard on, !calm else { return }
                withAnimation(.easeInOut(duration: 0.9).repeatForever(autoreverses: true)) { bright = true }
            }
    }
}
