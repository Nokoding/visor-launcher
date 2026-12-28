import Foundation

/// What is typed on this device, as keys of a US keyboard (HID page 7). What has no key there goes as text.
public enum Keys {
    public static let enter: UInt16 = 0x28, escape: UInt16 = 0x29, delete: UInt16 = 0x2A, tab: UInt16 = 0x2B, space: UInt16 = 0x2C
    public static let right: UInt16 = 0x4F, left: UInt16 = 0x50, down: UInt16 = 0x51, up: UInt16 = 0x52
    public static let control: UInt16 = 0xE0, shift: UInt16 = 0xE1, alt: UInt16 = 0xE2

    /// From this length on, what arrives in one piece (paste, dictation) goes as text.
    static let paste = 8

    public struct Stroke: Equatable, Sendable {
        public let usage: UInt16
        public let shift: Bool
    }

    private static let table: [Character: Stroke] = {
        var t: [Character: Stroke] = [:]
        func add(_ c: Character, _ usage: UInt16, _ shift: Bool = false) { t[c] = Stroke(usage: usage, shift: shift) }
        for (i, c) in "abcdefghijklmnopqrstuvwxyz".enumerated() {
            add(c, 0x04 + UInt16(i))
            add(Character(c.uppercased()), 0x04 + UInt16(i), true)
        }
        for (i, (c, s)) in zip("1234567890", "!@#$%^&*()").enumerated() {
            add(c, 0x1E + UInt16(i))
            add(s, 0x1E + UInt16(i), true)
        }
        let signs: [(Character, Character, UInt16)] = [
            ("-", "_", 0x2D), ("=", "+", 0x2E), ("[", "{", 0x2F), ("]", "}", 0x30), ("\\", "|", 0x31),
            (";", ":", 0x33), ("'", "\"", 0x34), ("`", "~", 0x35), (",", "<", 0x36), (".", ">", 0x37), ("/", "?", 0x38),
        ]
        for (plain, shifted, usage) in signs {
            add(plain, usage)
            add(shifted, usage, true)
        }
        add(" ", space)
        add("\t", tab)
        for c: Character in ["\n", "\r", "\r\n"] { add(c, enter) }
        return t
    }()

    public static func stroke(for c: Character) -> Stroke? { table[c] }

    /// One key down and up, with its modifiers around it.
    public static func press(_ usage: UInt16, with modifiers: [UInt16] = []) -> [Data] {
        modifiers.map { ControlMessage.key($0, down: true) }
            + [ControlMessage.key(usage, down: true), ControlMessage.key(usage, down: false)]
            + modifiers.reversed().map { ControlMessage.key($0, down: false) }
    }

    /// The messages for what was typed. `textWorks` false: the TV cannot take text, and `lost` says something had no key.
    public static func type(_ s: String, textWorks: Bool) -> (messages: [Data], lost: Bool) {
        if textWorks && s.count >= paste { return (ControlMessage.text(s), false) }
        var out: [Data] = [], other = "", lost = false
        func flush() {
            guard !other.isEmpty else { return }
            if textWorks { out += ControlMessage.text(other) } else { lost = true }
            other = ""
        }
        for c in s {
            guard let k = stroke(for: c) else {
                other.append(c)
                continue
            }
            flush()
            out += press(k.usage, with: k.shift ? [shift] : [])
        }
        flush()
        return (out, lost)
    }
}
