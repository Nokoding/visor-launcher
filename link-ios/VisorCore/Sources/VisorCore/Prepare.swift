import Foundation

/// Turns a picked file into the file a slot takes: long sounds become short AAC, big pictures get smaller, themes and
/// models are checked. The numbers are Android's (PackLimits, AudioPlan, ImagePlan).
public enum Prepare {
    public struct Done: Sendable, Equatable {
        public let url: URL, ending: String, bytes: Int
        /// "Converted, 212 KB"
        public let how: String
    }

    /// `message` is for a person.
    public struct Problem: Error, Equatable { public let message: String; public init(_ m: String) { message = m } }

    /// Blocking. The result lies in `folder`.
    public static func file(_ from: URL, for slot: Slot, in folder: URL) throws -> Done {
        let size = (try? FileManager.default.attributesOfItem(atPath: from.path)[.size] as? NSNumber)?.intValue ?? 0
        guard size > 0 else { throw Problem("The file is empty or cannot be read.") }
        let to = folder.appendingPathComponent("prepared-" + UUID().uuidString)
        switch slot.kind {
        case .theme, .model:
            guard size <= slot.cap else { throw Problem(slot.kind == .theme ? "A theme file has at most 8 KB." : "The model is over 1.5 MB. Make it smaller first.") }
            let data = try read(from)
            if let p = slot.kind == .theme ? themeProblem(data) : modelProblem(data) { throw Problem(p) }
            return try keep(from, to, slot.kind == .theme ? "json" : "obj", "Checked")
        case .sound:
            guard size <= 100 << 20 else { throw Problem("The file is over 100 MB.") }
            if let e = slot.ending(from.pathExtension), size <= (slot.isCall ? 1 << 20 : 512 << 10) { return try keep(from, to, e, "Sent as it is") }
            #if canImport(AVFAudio)
            return try sound(from, slot, to)
            #else
            throw Problem("No sound converter here.")
            #endif
        case .icon, .wallpaper:
            guard size <= 60 << 20 else { throw Problem("The picture is over 60 MB.") }
            #if canImport(ImageIO)
            return try picture(from, slot, to, size)
            #else
            throw Problem("No picture converter here.")
            #endif
        }
    }

    static func read(_ u: URL) throws -> Data {
        guard let d = try? Data(contentsOf: u) else { throw Problem("The file cannot be read.") }
        return d
    }

    static func keep(_ from: URL, _ to: URL, _ ending: String, _ how: String) throws -> Done {
        do { try FileManager.default.copyItem(at: from, to: to) } catch { throw Problem("The file could not be saved.") }
        return try done(to, ending, how)
    }

    static func done(_ to: URL, _ ending: String, _ how: String) throws -> Done {
        let n = (try? FileManager.default.attributesOfItem(atPath: to.path)[.size] as? NSNumber)?.intValue ?? 0
        guard n > 0 else { throw Problem("The file could not be saved.") }
        return Done(url: to, ending: ending, bytes: n, how: how)
    }

    /// The bitrate that aims at a good size, inside what sounds fine.
    static func bitrate(call: Bool, channels: Int, seconds: Double) -> Int {
        let target = call ? 1536 << 10 : 384 << 10, range = channels == 2 ? 48_000...128_000 : 32_000...96_000
        return min(range.upperBound, max(range.lowerBound, Int(Double(target * 8) / max(0.05, seconds))))
    }

    /// Smaller so it fits, never bigger.
    static func fit(_ w: Int, _ h: Int, into mw: Int, _ mh: Int) -> (Int, Int) {
        let s = min(1, min(Double(mw) / Double(max(1, w)), Double(mh) / Double(max(1, h))))
        return (max(1, Int((Double(w) * s).rounded())), max(1, Int((Double(h) * s).rounded())))
    }

    /// The same test the TV makes. Nil when the theme is fine.
    static func themeProblem(_ d: Data) -> String? {
        guard d.count <= 8 << 10, let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { return "This is not a theme file." }
        guard let colors = o["colors"] as? [String: Any], let format = o["format"] as? NSNumber else { return "This is not a Visor theme. It needs \"format\" and \"colors\"." }
        guard format.doubleValue == 1 else { return "The TV cannot read this theme format." }
        func good(_ v: Any?) -> Bool {
            guard let s = v as? String else { return false }
            let h = s.hasPrefix("#") ? String(s.dropFirst()) : s
            return h.utf8.count == 6 && h.isHex
        }
        for k in ["accent", "accent2", "background", "panel", "text"] where !good(colors[k]) { return "The color \(k) has to be six hex digits, like #FF2E97." }
        for k in ["background2", "dim"] where colors[k] != nil && !good(colors[k]) { return "The color \(k) has to be six hex digits, like #FF2E97." }
        return nil
    }

    static func modelProblem(_ d: Data) -> String? {
        guard !d.prefix(4096).contains(0) else { return "This is not an OBJ text file." }
        var v = 0, f = 0
        for line in d.split(separator: 10) {
            let s = line.prefix(2)
            if s.elementsEqual([118, 32]) { v += 1 } else if s.elementsEqual([102, 32]) { f += 1 }
        }
        return v >= 4 && f >= 1 ? nil : "This is not an OBJ model."
    }

    static func size(_ bytes: Int) -> String { bytes >= 1 << 20 ? String(format: "%.1f MB", Double(bytes) / 1_048_576) : "\(max(1, (bytes + 512) / 1024)) KB" }
}
