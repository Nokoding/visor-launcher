import Foundation

/// Fractions of a count are kept for the next time, so slow movement still arrives.
struct Rest: Sendable {
    private var x = 0.0, y = 0.0

    mutating func take(_ dx: Double, _ dy: Double) -> (x: Int, y: Int) {
        guard dx.isFinite, dy.isFinite else { return (0, 0) }
        x += max(-30_000, min(30_000, dx))
        y += max(-30_000, min(30_000, dy))
        let out = (Int(x), Int(y))
        x -= Double(out.0)
        y -= Double(out.1)
        return out
    }
}

/// How a finger on the trackpad turns into mouse counts: faster swipes go further. Android adds a little of its own.
public struct PointerFeel: Sendable {
    public var speed: Double
    private var rest = Rest()
    public init(speed: Double = 1) { self.speed = speed }

    /// Counts per point of finger movement, by how fast it moves in points per second.
    static func gain(_ pointsPerSecond: Double) -> Double { 1.3 * (1 + min(max(pointsPerSecond - 120, 0) / 700, 1.8)) }

    /// `dx` and `dy` in points, `dt` in seconds since the sample before.
    public mutating func move(dx: Double, dy: Double, dt: Double) -> (x: Int, y: Int) {
        let time = max(1.0 / 240, min(dt, 0.05))
        let g = Self.gain((dx * dx + dy * dy).squareRoot() / time) * speed
        return rest.take(dx * g, dy * g)
    }
}

/// Two fingers to wheel movement, 120 to a notch. The page follows the fingers, as on this device.
public struct ScrollFeel: Sendable {
    static let perPoint = 4.0
    private var rest = Rest()
    public init() {}

    public mutating func move(dx: Double, dy: Double) -> (vertical: Int, horizontal: Int) {
        let r = rest.take(-dx * Self.perPoint, dy * Self.perPoint)
        return (r.y, r.x)
    }
}

/// How the picture on the screen sits on the device. The gyro's axes belong to the device and never turn: x to its right
/// edge, y to its top edge, held upright. The screen's right edge moves around them.
public enum ScreenTurn: CaseIterable, Sendable {
    case upright, upsideDown
    /// On its side, with the device's top edge at the left or at the right of the picture.
    case topLeft, topRight

    /// The screen's right edge in the device's axes.
    public var right: GyroFeel.Vector {
        switch self {
        case .upright: (1, 0, 0)
        case .upsideDown: (-1, 0, 0)
        case .topLeft: (0, -1, 0)
        case .topRight: (0, 1, 0)
        }
    }

    /// From where a step to the right on the screen goes in the coordinates that are fixed to the device (x right, y down).
    /// Nil when it says nothing clear.
    public init?(stepRight dx: Double, _ dy: Double) {
        guard dx.isFinite, dy.isFinite, max(abs(dx), abs(dy)) > 0.01 else { return nil }
        if abs(dx) > 2 * abs(dy) { self = dx > 0 ? .upright : .upsideDown }
        else if abs(dy) > 2 * abs(dx) { self = dy > 0 ? .topLeft : .topRight }
        else { return nil }
    }

    /// From which edge of the device is down. Nil when it lies rather flat or is held at a slant, where nobody can tell.
    public init?(gravity g: GyroFeel.Vector) {
        let all = (g.x * g.x + g.y * g.y + g.z * g.z).squareRoot(), x = abs(g.x), y = abs(g.y)
        guard all > 0.1, (x * x + y * y).squareRoot() > 0.5 * all, max(x, y) > 1.7 * min(x, y) else { return nil }
        if y > x { self = g.y < 0 ? .upright : .upsideDown } else { self = g.x < 0 ? .topLeft : .topRight }
    }

    /// iOS has two ways to say how the picture sits, and one was seen to say "upright" on an iPad held sideways. So an
    /// answer that is not "upright" counts more.
    public static func picture(_ a: ScreenTurn?, _ b: ScreenTurn?) -> ScreenTurn {
        [a, b].compactMap { $0 }.first { $0 != .upright } ?? .upright
    }
}

/// Turning the device moves the pointer, like a laser pointer.
public struct GyroFeel: Sendable {
    public typealias Vector = (x: Double, y: Double, z: Double)
    /// Radians a second below this are a resting hand.
    static let dead = 0.035
    static let countsPerRadian = 1100.0

    /// What the hand does right after it turned the device on its side is no aiming.
    static let settle = 0.35

    public var speed: Double
    private var rest = Rest()
    private var turn: ScreenTurn?
    private var quiet = 0.0
    public init(speed: Double = 1) { self.speed = speed }

    /// For a device that may be turned on its side while the pointer moves. Held up, its weight tells which side is up.
    /// Held flat, it stays as it was, and at the start `picture` tells. After a turn the pointer rests a moment and goes on
    /// from where it is.
    public mutating func move(rate: Vector, gravity: Vector, picture: ScreenTurn, dt: Double) -> (x: Int, y: Int) {
        let now = ScreenTurn(gravity: gravity) ?? turn ?? picture
        if let turn, turn != now {
            quiet = Self.settle
            rest = Rest()
        }
        turn = now
        guard quiet <= 0 else {
            quiet -= max(0, dt)
            return (0, 0)
        }
        return move(rate: rate, gravity: gravity, right: now.right, dt: dt)
    }

    /// `rate` is how fast the device turns around its own axes, `gravity` points down, `right` is the screen's right
    /// edge, all in the device's axes. So it works held flat like a remote and held upright, in any orientation.
    public mutating func move(rate: Vector, gravity: Vector, right: Vector, dt: Double) -> (x: Int, y: Int) {
        let length = (gravity.x * gravity.x + gravity.y * gravity.y + gravity.z * gravity.z).squareRoot()
        guard length > 0.1 else { return (0, 0) }
        let turn = (rate.x * gravity.x + rate.y * gravity.y + rate.z * gravity.z) / length
        let tilt = rate.x * right.x + rate.y * right.y + rate.z * right.z
        let size = (turn * turn + tilt * tilt).squareRoot()
        guard size > Self.dead else { return (0, 0) }
        let k = (size - Self.dead) / size * Self.countsPerRadian * speed * max(0, min(dt, 0.05))
        return rest.take(turn * k, -tilt * k)
    }
}

/// What waits to be sent. Movement is collected and leaves at most 90 times a second, everything keeps its order, and
/// what is held down is known so it can be let go at the end.
struct Outbox: Sendable {
    static let every = 1.0 / 90
    static let most = 4000

    private enum Item: Sendable {
        case move(Int, Int), scroll(Int, Int), message(Data)
    }

    private var items: [Item] = []
    private var lastMotion = -Double.infinity
    /// The release of everything that is down, by what it releases.
    private var held: [Data: Data] = [:]
    private var keyboardOpen = false

    var isEmpty: Bool { items.isEmpty }

    mutating func move(_ dx: Int, _ dy: Int) {
        guard dx != 0 || dy != 0 else { return }
        if case .move(let x, let y)? = items.last { items[items.count - 1] = .move(x + dx, y + dy) } else { append(.move(dx, dy)) }
    }

    mutating func scroll(_ v: Int, _ h: Int) {
        guard v != 0 || h != 0 else { return }
        if case .scroll(let a, let b)? = items.last { items[items.count - 1] = .scroll(a + v, b + h) } else { append(.scroll(v, h)) }
    }

    mutating func add(_ m: Data) {
        let b = [UInt8](m)
        switch b.first {
        case ControlMessage.button, ControlMessage.key, ControlMessage.media:
            guard b.count >= 3 else { break }
            let what = Data(b.dropLast())
            if b[b.count - 1] == 1 { held[what] = Data(what + [0]) } else { held[what] = nil }
        case ControlMessage.keyboard:
            keyboardOpen = b.count == 2 && b[1] == 1
        default: break
        }
        append(.message(m))
    }

    /// Never drops a message: past the limit only movement is left out.
    private mutating func append(_ i: Item) {
        if items.count >= Self.most, case .move = i { return }
        items.append(i)
    }

    /// Lets go of every key and button, closes the keyboard, says goodbye.
    mutating func finish() {
        for release in held.values.sorted(by: { $0.lexicographicallyPrecedes($1) }) { append(.message(release)) }
        held = [:]
        if keyboardOpen { add(ControlMessage.keyboard(open: false)) }
        append(.message(ControlMessage.bye()))
    }

    private var hasMotion: Bool {
        items.contains { if case .message = $0 { false } else { true } }
    }

    /// When the next send may happen, nil when there is nothing to send.
    func due(now: Double) -> Double? {
        if items.isEmpty { return nil }
        return hasMotion ? max(now, lastMotion + Self.every) : now
    }

    /// The messages to send now, nil when there are none yet.
    mutating func take(now: Double) -> [Data]? {
        guard let at = due(now: now), at <= now else { return nil }
        if hasMotion { lastMotion = now }
        var out: [Data] = []
        for i in items {
            switch i {
            case .message(let m): out.append(m)
            case .move(var x, var y):
                repeat {
                    let a = Int(Int16(clamping: x)), b = Int(Int16(clamping: y))
                    out.append(ControlMessage.move(a, b))
                    x -= a
                    y -= b
                } while x != 0 || y != 0
            case .scroll(let v, let h): out.append(ControlMessage.scroll(vertical: v, horizontal: h))
            }
        }
        items = []
        return out
    }
}
