import CoreMotion
import SwiftUI
import VisorCore

/// This device as the TV's mouse and keyboard, for as long as its screen is open. Nothing typed is kept or logged.
@MainActor @Observable
final class Remote {
    enum State: Equatable {
        case connecting, asking, connected
        case failed(String)
    }

    private(set) var state = State.connecting
    private(set) var keyboardOpen = false
    private(set) var canType = true
    /// Something typed had no key on a US keyboard and this TV takes no text.
    private(set) var lostText = false
    /// Counts clicks, for the haptics.
    private(set) var clicks = 0
    private(set) var aiming = false

    /// This device's keyboard should be up. The screen's button and a text field on the TV both set it.
    var typing = false
    /// The keys that fit the field on the TV.
    private(set) var fieldKind = TVField.Kind.text
    /// This TV says when a text field gets focus. Nil before there is a session.
    private(set) var tellsFields: Bool?

    static let trackpadSpeed = "trackpadSpeed", gyroSpeed = "gyroSpeed", followFields = "keyboardFollowsTV"

    /// Any view of this screen, to see how the picture sits on the device.
    @ObservationIgnored weak var ground: UIView?
    @ObservationIgnored private var follow = FieldKeyboard()

    @ObservationIgnored private var link: ControlLink?
    @ObservationIgnored private var asking: Task<Void, Never>?
    /// Each try has its own number, so a late word from an old one changes nothing.
    @ObservationIgnored private var number = 0
    @ObservationIgnored private var textWorks = true
    @ObservationIgnored private var pointer = PointerFeel()
    @ObservationIgnored private var wheel = ScrollFeel()
    @ObservationIgnored private var gyro = GyroFeel()
    @ObservationIgnored private let motion = CMMotionManager()
    @ObservationIgnored private var sampled: TimeInterval?
    @ObservationIgnored private var demo = false

    var ready: Bool { state == .connected }
    var hasGyro: Bool { demo || motion.isDeviceMotionAvailable }

    // MARK: - The session

    func start(_ app: AppModel) {
        stop()
        demo = app.demo
        if demo {
            state = .connected
            return
        }
        state = .connecting
        let mine = number
        asking = Task {
            var tries = Control.Asking()
            while !Task.isCancelled, mine == number {
                let r = await app.ask("POST", Control.path, body: Control.request(focus: true))
                guard !Task.isCancelled, mine == number else { return }
                let answer = Control.answer(status: r?.status, data: r?.data ?? Data())
                guard let end = tries.take(answer) else {
                    state = tries.cardIsUp ? .asking : .connecting
                    try? await Task.sleep(for: .seconds(1))
                    continue
                }
                if case .session(let s) = end, let tv = app.tv, let token = TokenStore.read() {
                    connect(s, tv: tv.address, token: token, mine)
                } else {
                    state = .failed(end.words ?? Control.Answer.unreadable.words ?? "")
                }
                return
            }
        }
    }

    private func connect(_ s: Control.Session, tv: TVAddress, token: String, _ mine: Int) {
        textWorks = s.text
        canType = s.keyboard
        tellsFields = s.focus && s.keyboard
        let new = ControlLink(address: tv, port: s.port, session: s.session, key: s.key(token: token),
                              ready: { [weak self] in Task { @MainActor in self?.connected(mine) } },
                              focus: { [weak self] field in Task { @MainActor in self?.field(field, mine) } },
                              ended: { [weak self] end in Task { @MainActor in self?.ended(end, mine) } })
        link = new
        new.start()
    }

    private func connected(_ mine: Int) {
        if mine == number { state = .connected }
    }

    /// A text field on the TV got focus or lost it.
    private func field(_ f: TVField, _ mine: Int) {
        guard mine == number, ready, canType else { return }
        follow.follows = UserDefaults.standard.object(forKey: Self.followFields) as? Bool ?? true
        obey(follow.tv(f))
        fieldKind = follow.kind
    }

    private func obey(_ move: FieldKeyboard.Move) {
        switch move {
        case .open: typing = true
        case .close: typing = false
        case .none: break
        }
    }

    /// iOS closes the keyboard when the app is left, which is not the person closing it.
    func left() {
        follow.left()
        typing = false
        keyboard(false)
        aim(false)
    }

    func back() { if ready { obey(follow.back()) } }

    private func ended(_ end: ControlLink.End, _ mine: Int) {
        guard mine == number else { return }
        link = nil
        dropKeyboard()
        aim(false)
        state = .failed(end.words)
    }

    /// Lets go of everything on the TV and ends.
    func stop() {
        number += 1
        asking?.cancel()
        asking = nil
        aim(false)
        link?.close()
        link = nil
        dropKeyboard()
        lostText = false
        tellsFields = nil
        state = .connecting
    }

    private func dropKeyboard() {
        follow.reset()
        keyboardOpen = false
        typing = false
        fieldKind = .text
    }

    #if DEBUG
    /// For the pictures.
    func show(_ s: State) { state = s }
    #endif

    // MARK: - Pointer

    func take(_ act: Touches.Act) {
        switch act {
        case .move(let dx, let dy, let dt):
            pointer.speed = Self.speed(Self.trackpadSpeed)
            let m = pointer.move(dx: dx, dy: dy, dt: dt)
            link?.move(m.x, m.y)
        case .scroll(let dx, let dy):
            let s = wheel.move(dx: dx, dy: dy)
            link?.scroll(vertical: s.vertical, horizontal: s.horizontal)
        case .click(let b):
            clicks += 1
            link?.send([ControlMessage.button(b, down: true), ControlMessage.button(b, down: false)])
        case .down(let b):
            clicks += 1
            link?.send(ControlMessage.button(b, down: true))
        case .up(let b):
            link?.send(ControlMessage.button(b, down: false))
        }
    }

    private static func speed(_ key: String) -> Double { UserDefaults.standard.object(forKey: key) as? Double ?? 1 }

    /// While true, turning the device moves the pointer.
    func aim(_ on: Bool) {
        guard on != aiming, !on || ready else { return }
        aiming = on
        guard on else {
            motion.stopDeviceMotionUpdates()
            return
        }
        clicks += 1
        gyro = GyroFeel(speed: Self.speed(Self.gyroSpeed))
        sampled = nil
        guard motion.isDeviceMotionAvailable else { return }
        motion.deviceMotionUpdateInterval = 1.0 / 90
        motion.startDeviceMotionUpdates(to: .main) { [weak self] data, _ in
            guard let data else { return }
            let rate = data.rotationRate, down = data.gravity, at = data.timestamp
            MainActor.assumeIsolated { self?.turned((rate.x, rate.y, rate.z), (down.x, down.y, down.z), at) }
        }
    }

    private func turned(_ rate: GyroFeel.Vector, _ gravity: GyroFeel.Vector, _ at: TimeInterval) {
        defer { sampled = at }
        guard aiming, let before = sampled else { return }
        let m = gyro.move(rate: rate, gravity: gravity, picture: picture, dt: at - before)
        link?.move(m.x, m.y)
    }

    /// How the picture sits on the device, asked of the window this screen is in, not of any window of the app.
    private var picture: ScreenTurn {
        guard let ground, let scene = ground.window?.windowScene else { return .upright }
        // these coordinates never turn with the screen
        let fixed = scene.screen.fixedCoordinateSpace
        let a = ground.convert(CGPoint(x: 0, y: 0), to: fixed), b = ground.convert(CGPoint(x: 100, y: 0), to: fixed)
        let said: ScreenTurn? = switch scene.effectiveGeometry.interfaceOrientation {
        case .portrait: .upright
        case .portraitUpsideDown: .upsideDown
        // named after the side of the Home button, which was the bottom
        case .landscapeRight: .topLeft
        case .landscapeLeft: .topRight
        default: nil
        }
        return .picture(ScreenTurn(stepRight: b.x - a.x, b.y - a.y), said)
    }

    // MARK: - Keys

    func press(_ usage: UInt16) {
        clicks += 1
        link?.send(Keys.press(usage))
    }

    func press(_ media: ControlMessage.Media) {
        clicks += 1
        link?.send([ControlMessage.media(media, down: true), ControlMessage.media(media, down: false)])
    }

    /// Held on the screen, so it is down on the TV just as long.
    func hold(_ usage: UInt16, _ down: Bool) {
        if down { clicks += 1 }
        link?.send(ControlMessage.key(usage, down: down))
    }

    /// At most 1000 characters at once. Goes through the TV's clipboard, or as keys when the TV has none to give.
    func paste(_ text: String) { typed(String(text.prefix(1000))) }

    /// A key of a hardware keyboard, as it goes down and as it comes up.
    func key(_ usage: UInt16, down: Bool) {
        if keyboardOpen { link?.send(ControlMessage.key(usage, down: down)) }
    }

    func typed(_ text: String) {
        guard keyboardOpen else { return }
        let r = Keys.type(text, textWorks: textWorks)
        if r.lost { lostText = true }
        link?.send(r.messages)
    }

    /// The TV plugs its virtual keyboard in and out with this, which is what hides its own on-screen one.
    func keyboard(_ open: Bool) {
        guard open != keyboardOpen, !open || (ready && canType) else { return }
        keyboardOpen = open
        follow.changed(open: open)
        link?.send(ControlMessage.keyboard(open: open))
    }
}
