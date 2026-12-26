import Foundation

/// The scrollback of ADB Terminal. Takes raw bytes from the TV's shell (UTF-8, CR LF line ends, sometimes colour
/// codes), keeps readable text, and drops the oldest lines past a limit. Thread safe.
public final class TerminalBuffer: @unchecked Sendable {
    public static let defaultMax = 60000

    private let lock = NSLock()
    private let max: Int
    private var out: [Unicode.Scalar] = []
    private var pending: [UInt8] = []
    private var escape = 0   // 0 normal, 1 after ESC, 2 in a CSI sequence, 3 in an OSC sequence
    private var lastWasCR = false

    public init(max: Int = TerminalBuffer.defaultMax) { self.max = Swift.max(1000, max) }

    public var text: String { lock.withLock { String(String.UnicodeScalarView(out)) } }

    /// A character split between two calls is joined.
    public func append(_ bytes: Data) {
        lock.withLock {
            let all = pending + bytes
            let keep = Self.incompleteTail(all)
            pending = Array(all.suffix(keep))
            add(String(decoding: all.dropLast(keep), as: UTF8.self))
        }
    }

    /// A line of our own (a command echo, a status). Starts on a new line and ends with one.
    public func line(_ s: String) {
        lock.withLock {
            if !out.isEmpty && out.last != "\n" { out.append("\n") }
            add(String(String.UnicodeScalarView(s.unicodeScalars.compactMap { $0 == "\r" ? nil : $0 == "\0" ? " " : $0 })))
            if out.isEmpty || out.last != "\n" { out.append("\n") }
            trim()
        }
    }

    public func clear() {
        lock.withLock {
            out = []
            pending = []
            escape = 0
            lastWasCR = false
        }
    }

    /// How many bytes at the end are the start of a character that is not complete yet (0 to 3).
    static func incompleteTail(_ b: [UInt8]) -> Int {
        var back = 1
        while back <= 3 && back <= b.count {
            let x = b[b.count - back]
            if x & 0xc0 != 0x80 {
                let need = x >= 0xf0 ? 4 : x >= 0xe0 ? 3 : x >= 0xc0 ? 2 : 1
                return need > back ? back : 0
            }
            back += 1
        }
        return 0
    }

    private func add(_ s: String) {
        for c in s.unicodeScalars {
            if escape == 1 { escape = c == "[" ? 2 : c == "]" ? 3 : 0; continue }
            if escape == 2 { if c.value >= 0x40 && c.value <= 0x7e { escape = 0 }; continue }
            if escape == 3 { if c.value == 7 { escape = 0 }; continue }
            if c.value == 0x1b { escape = 1; continue }
            if c == "\r" { lastWasCR = true; continue }
            if c == "\n" { out.append(c); lastWasCR = false; continue }
            if lastWasCR {
                // a lone CR redraws the line (progress bars): a new line instead of overwriting
                if !out.isEmpty && out.last != "\n" { out.append("\n") }
                lastWasCR = false
            }
            if c == "\t" || (c.value >= 0x20 && c.value != 0x7f) { out.append(c) }
        }
        trim()
    }

    private func trim() {
        guard out.count > max else { return }
        let cut = out.count - max
        let newline = out[cut...].firstIndex(of: "\n")
        out.removeFirst(newline.map { $0 + 1 } ?? cut)
    }
}

/// The commands typed in ADB Terminal, newest last.
public struct CommandHistory: Equatable, Sendable {
    public static let defaultMax = 50

    private let max: Int
    public private(set) var items: [String] = []

    public init(max: Int = CommandHistory.defaultMax) { self.max = Swift.max(1, max) }

    /// From one command per line.
    public init(stored: String, max: Int = CommandHistory.defaultMax) {
        self.init(max: max)
        for line in stored.split(separator: "\n") { add(String(line)) }
    }

    /// Empty text, text with a line break and a repeat of the last command are ignored.
    public mutating func add(_ command: String) {
        let c = command.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !c.isEmpty, !c.unicodeScalars.contains(where: { $0 == "\n" || $0 == "\r" }), items.last != c else { return }
        items.append(c)
        if items.count > max { items.removeFirst(items.count - max) }
    }

    public mutating func clear() { items = [] }
    public var stored: String { items.map { $0 + "\n" }.joined() }
}

/// What a person types, checked before anything leaves the phone. Nil means fine.
public enum AdbInput {
    public static let maxCommand = 1000

    /// The address alone, also when a port was typed after it.
    public static func cleanHost(_ raw: String) -> String {
        var s = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if let colon = s.lastIndex(of: ":"), TVAddress.port(String(s[s.index(after: colon)...])) != nil { s = String(s[..<colon]) }
        return TVAddress.cleanHost(s)
    }

    public static func host(_ raw: String) -> String? {
        let h = cleanHost(raw)
        if h.isEmpty { return "Type the TV address." }
        return TVAddress.isPrivate(h) ? nil : "That is not a home network address."
    }

    public static func port(_ raw: String) -> Int? { TVAddress.port(raw.trimmingCharacters(in: .whitespaces)) }

    /// Six plain digits, spaces dropped. Nil for anything else.
    public static func code(_ raw: String) -> String? {
        let s = raw.filter { !$0.isWhitespace }
        return s.utf8.count == 6 && s.utf8.allSatisfy { $0 >= 48 && $0 <= 57 } ? s : nil
    }

    /// One line, not empty, no NUL, at most 1000 characters.
    public static func command(_ raw: String) -> String? {
        if raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Type a command." }
        if raw.unicodeScalars.contains(where: { $0 == "\n" || $0 == "\r" || $0 == "\0" }) { return "One line only." }
        return raw.unicodeScalars.count > maxCommand ? "That command is too long." : nil
    }
}
