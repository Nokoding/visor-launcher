import Foundation

/// Message 10 of the control connection: a text field on the TV got focus, or lost it. What the field holds is never sent.
public struct TVField: Equatable, Sendable {
    public enum Kind: UInt8, Sendable { case unknown = 0, text, number, web, search, password }
    public let on: Bool
    public let kind: Kind

    public init(on: Bool, kind: Kind = .unknown) { self.on = on; self.kind = kind }

    /// Nil for any other message. A kind this app does not know is `unknown`.
    public init?(_ message: Data) {
        let b = [UInt8](message)
        guard b.count >= 3, b[0] == ControlMessage.focus, b[1] <= 1 else { return nil }
        on = b[1] == 1
        kind = Kind(rawValue: b[2]) ?? .unknown
    }
}

/// When this device's keyboard opens and closes by itself. It opens for a field on the TV, and closes with the field only
/// when it was opened for it. Closed by hand it stays closed until the next field.
public struct FieldKeyboard: Sendable {
    public enum Move: Equatable, Sendable { case none, open, close }

    /// The switch in the settings.
    public var follows: Bool
    /// What kind of keys fit, `text` when nothing is known.
    public private(set) var kind = TVField.Kind.text
    private var field = false
    /// The keyboard is up, and whether a field on the TV was the reason.
    private var isOpen = false, forField = false
    /// Closed by hand while this field has focus.
    private var refused = false

    public init(follows: Bool = true) { self.follows = follows }

    /// The TV said something.
    public mutating func tv(_ f: TVField) -> Move {
        guard f.on else {
            field = false
            refused = false
            kind = .text
            defer { forField = false }
            return forField && isOpen ? .close : .none
        }
        field = true
        // also when it is open already: the keys change with the field
        if follows { kind = f.kind == .unknown ? .text : f.kind }
        return want()
    }

    private mutating func want() -> Move {
        guard follows, field, !isOpen, !refused else { return .none }
        forField = true
        return .open
    }

    /// The keyboard opened or closed, whoever did it.
    public mutating func changed(open: Bool) {
        guard open != isOpen else { return }
        isOpen = open
        guard !open else { return }
        // with the field still there it was a hand that closed it
        if field { refused = true }
        forField = false
    }

    /// The app was left with the keyboard up, which iOS closes. That was no hand.
    public mutating func left() {
        isOpen = false
    }

    /// Back in the app, or the switch was turned on.
    public mutating func back() -> Move { want() }

    /// The session is over.
    public mutating func reset() { self = FieldKeyboard(follows: follows) }
}
