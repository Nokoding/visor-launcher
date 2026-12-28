import Foundation

/// Where the share extension leaves something for the app: a folder that both may open. Each thing has a folder of its
/// own with one file in it, so its name survives.
public struct ShareBox: Sendable {
    /// Older ones are forgotten, nobody waits for them any more.
    public static let freshFor = 15.0 * 60

    /// The signer renames the app and gives it the group "group." + the app's new name. The extension's own name is the
    /// app's with one more part.
    public static func group(bundle: String, inExtension: Bool) -> String? {
        var parts = bundle.split(separator: ".", omittingEmptySubsequences: false)
        if inExtension { _ = parts.popLast() }
        guard parts.count >= 2, !parts.contains(where: \.isEmpty) else { return nil }
        return "group." + parts.joined(separator: ".")
    }

    /// Opens the app, which then looks into the box itself. There is nothing in the link, so a web page that uses it does no harm.
    public static let link = "visorlink://shared"
    public static func isLink(_ url: String) -> Bool { url.lowercased() == link || url.lowercased() == link + "/" }

    private let root: URL, half: URL
    public init(_ container: URL) {
        root = container.appendingPathComponent("Shared", isDirectory: true)
        half = container.appendingPathComponent("Arriving", isDirectory: true)
    }

    /// Moves the file in, where the app does not see it yet. Whatever was in there goes: only the last one counts.
    @discardableResult public func put(_ file: URL) throws -> URL {
        clear()
        let folder = half.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let to = folder.appendingPathComponent(file.lastPathComponent)
        // on the same disk this takes no time and no room
        do { try FileManager.default.moveItem(at: file, to: to) } catch { try FileManager.default.copyItem(at: file, to: to) }
        return to
    }

    /// Now the app may have it. Without this a cancelled one never plays.
    public func offer() -> Bool {
        try? FileManager.default.removeItem(at: root)
        return (try? FileManager.default.moveItem(at: half, to: root)) != nil
    }

    /// The file that waits, nil when there is none. An old one is thrown away.
    public func waiting(now: Date = .now) -> URL? {
        let files = FileManager.default
        for folder in (try? files.contentsOfDirectory(at: root, includingPropertiesForKeys: nil)) ?? [] {
            guard let made = (try? files.attributesOfItem(atPath: folder.path))?[.modificationDate] as? Date,
                  abs(now.timeIntervalSince(made)) < Self.freshFor,
                  let file = (try? files.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil))?.first else { continue }
            return file
        }
        clear()
        return nil
    }

    public func clear() { for folder in [root, half] { try? FileManager.default.removeItem(at: folder) } }
}

/// What the extension got: the first thing in it that can play.
public enum SharedThing: Equatable, Sendable {
    /// The type to ask the provider for.
    case file(String), link(String), text(String)

    /// `types` are the type names of each attachment, `isVideo` says whether a type is one.
    public static func pick(_ types: [[String]], isVideo: (String) -> Bool) -> (index: Int, thing: SharedThing)? {
        for (i, all) in types.enumerated() { if let t = all.first(where: isVideo) { return (i, .file(t)) } }
        // a link before a text: YouTube and others send both
        for (i, all) in types.enumerated() where all.contains("public.url") && !all.contains("public.file-url") { return (i, .link("public.url")) }
        for (i, all) in types.enumerated() { if let t = all.first(where: { ["public.plain-text", "public.utf8-plain-text", "public.text"].contains($0) }) { return (i, .text(t)) } }
        return nil
    }
}
