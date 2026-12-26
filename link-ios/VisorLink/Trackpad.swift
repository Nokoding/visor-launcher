import SwiftUI
import VisorCore

/// UIKit touches, because SwiftUI's gestures cannot tell one finger, two fingers and tap-then-drag apart cleanly.
/// What the fingers mean is in VisorCore (`Touches`).
struct Trackpad: UIViewRepresentable {
    let act: (Touches.Act) -> Void

    func makeUIView(context: Context) -> Pad { Pad() }
    func updateUIView(_ view: Pad, context: Context) { view.act = act }

    final class Pad: UIView {
        var act: (Touches.Act) -> Void = { _ in }
        private var fingers = Touches()
        private var ids: [ObjectIdentifier: Int] = [:]
        private var fingersSeen = 0
        private var wait: Task<Void, Never>?

        override init(frame: CGRect) {
            super.init(frame: frame)
            isMultipleTouchEnabled = true
            isAccessibilityElement = true
            accessibilityLabel = "Trackpad"
            accessibilityTraits = .allowsDirectInteraction
        }

        @available(*, unavailable)
        required init?(coder: NSCoder) { fatalError() }

        private func send(_ acts: [Touches.Act]) { acts.forEach(act) }

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
            for t in touches {
                fingersSeen += 1
                ids[ObjectIdentifier(t)] = fingersSeen
                let p = t.location(in: self)
                send(fingers.began(fingersSeen, x: p.x, y: p.y, at: t.timestamp))
            }
            wait?.cancel()
            guard fingers.waitsToDrag else { return }
            wait = Task { [weak self] in
                try? await Task.sleep(for: .seconds(Touches.hold + 0.01))
                guard !Task.isCancelled, let self else { return }
                self.send(self.fingers.tick(at: CACurrentMediaTime()))
            }
        }

        override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
            for t in touches {
                guard let id = ids[ObjectIdentifier(t)] else { continue }
                // every sample since the last frame, for smooth movement
                for sample in event?.coalescedTouches(for: t) ?? [t] {
                    let p = sample.location(in: self)
                    send(fingers.moved(id, x: p.x, y: p.y, at: sample.timestamp))
                }
            }
        }

        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
            for t in touches {
                guard let id = ids.removeValue(forKey: ObjectIdentifier(t)) else { continue }
                send(fingers.ended(id, at: t.timestamp))
            }
        }

        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { drop() }

        override func willMove(toWindow newWindow: UIWindow?) {
            super.willMove(toWindow: newWindow)
            if newWindow == nil { drop() }
        }

        private func drop() {
            wait?.cancel()
            ids = [:]
            send(fingers.cancelled())
        }
    }
}
