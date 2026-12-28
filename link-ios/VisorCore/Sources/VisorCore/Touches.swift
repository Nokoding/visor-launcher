import Foundation

/// Fingers on the trackpad: one moves, a tap clicks, two fingers scroll, a two finger tap right clicks, and tap, then
/// touch and hold (or move) drags.
public struct Touches: Sendable {
    public enum Act: Equatable, Sendable {
        case move(dx: Double, dy: Double, dt: Double)
        case scroll(dx: Double, dy: Double)
        case click(ControlMessage.Button)
        case down(ControlMessage.Button)
        case up(ControlMessage.Button)
    }

    /// Points a finger may wander and still be a tap.
    static let slop = 7.0
    static let tapTime = 0.25, twoTapTime = 0.35
    /// A touch this soon after a tap may drag.
    static let again = 0.3
    /// Resting this long, it does.
    public static let hold = 0.22

    private struct Finger: Sendable { var x, y, startX, startY, at: Double }

    private var fingers: [Int: Finger] = [:]
    private var first = 0
    private var started = 0.0
    private var most = 0
    private var moved = false
    private var mayDrag = false, dragging = false
    private var lastTap = -Double.infinity

    public init() {}

    public var isDragging: Bool { dragging }
    /// True while a `tick` after `hold` could still start a drag.
    public var waitsToDrag: Bool { mayDrag && !dragging }

    public mutating func began(_ id: Int, x: Double, y: Double, at t: Double) -> [Act] {
        if fingers.isEmpty {
            first = id
            started = t
            most = 0
            moved = false
            mayDrag = t - lastTap <= Self.again
            dragging = false
        } else if !dragging {
            mayDrag = false
        }
        fingers[id] = Finger(x: x, y: y, startX: x, startY: y, at: t)
        most = max(most, fingers.count)
        return []
    }

    public mutating func moved(_ id: Int, x: Double, y: Double, at t: Double) -> [Act] {
        guard var f = fingers[id] else { return [] }
        let dx = x - f.x, dy = y - f.y, dt = t - f.at
        f.x = x
        f.y = y
        f.at = t
        fingers[id] = f
        var out: [Act] = []
        if !moved {
            guard ((x - f.startX) * (x - f.startX) + (y - f.startY) * (y - f.startY)).squareRoot() > Self.slop else { return [] }
            moved = true
            // the way up to here is left out, so the pointer does not jump
            if mayDrag && !dragging && id == first { out += startDrag() }
            return out
        }
        if dragging || most == 1 {
            if id == first && (dx != 0 || dy != 0) { out.append(.move(dx: dx, dy: dy, dt: dt)) }
        } else if most == 2 && fingers.count == 2 {
            out.append(.scroll(dx: dx / 2, dy: dy / 2))
        }
        return out
    }

    public mutating func tick(at t: Double) -> [Act] {
        guard mayDrag, !dragging, fingers[first] != nil, t - started >= Self.hold else { return [] }
        return startDrag()
    }

    private mutating func startDrag() -> [Act] {
        dragging = true
        return [.down(.left)]
    }

    public mutating func ended(_ id: Int, at t: Double) -> [Act] {
        guard fingers.removeValue(forKey: id) != nil else { return [] }
        if dragging {
            guard id == first else { return [] }
            dragging = false
            mayDrag = false
            moved = true
            lastTap = -.infinity
            return [.up(.left)]
        }
        guard fingers.isEmpty, !moved else { return [] }
        let time = t - started
        if most == 1 && time <= Self.tapTime {
            // the second tap of a double click starts no drag after it
            lastTap = mayDrag ? -.infinity : t
            return [.click(.left)]
        }
        if most == 2 && time <= Self.twoTapTime {
            lastTap = -.infinity
            return [.click(.right)]
        }
        return []
    }

    /// The system took the touches away, or the pad went.
    public mutating func cancelled() -> [Act] {
        let was = dragging
        fingers = [:]
        dragging = false
        mayDrag = false
        lastTap = -.infinity
        return was ? [.up(.left)] : []
    }
}
