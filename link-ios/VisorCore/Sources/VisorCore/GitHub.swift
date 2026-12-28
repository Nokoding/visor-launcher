import Foundation

/// The newest iPhone and iPad version among the public releases of Visor. One release holds the TV launcher and both phone
/// apps, so the name of the file says which one is ours and which version it is.
public struct AppRelease: Equatable, Sendable {
    public let version: String
    /// The release on GitHub, where the file can be downloaded.
    public let page: URL
    public let notes: [String]

    public static let repo = "Nokoding/visor-launcher"
    public static let list = URL(string: "https://api.github.com/repos/\(repo)/releases?per_page=30")!

    private struct Raw: Decodable {
        struct Asset: Decodable { let name: String }
        let html_url: String, draft: Bool?, prerelease: Bool?, body: String?, assets: [Asset]
    }

    /// Every iOS version in the list, newest first. Nil when the answer is no list.
    static func all(_ json: Data) -> [AppRelease]? {
        guard let raw = try? JSONDecoder().decode([Raw].self, from: json) else { return nil }
        var out: [AppRelease] = []
        for r in raw where r.draft != true && r.prerelease != true {
            guard let v = r.assets.lazy.compactMap({ version(ofFile: $0.name) }).first,
                  let page = URL(string: r.html_url), page.scheme == "https", page.host() == "github.com" else { continue }
            out.append(AppRelease(version: v, page: page, notes: news(r.body ?? "")))
        }
        return out.sorted { isNewer($0.version, than: $1.version) }
    }

    /// Nil unless it is really newer than what runs here.
    public func update(for installed: String) -> AppRelease? { Self.isNewer(version, than: installed) ? self : nil }

    /// Nil when the answer is no list. `.some(nil)` when no iOS version is in it.
    public static func newest(_ json: Data) -> AppRelease?? {
        guard let list = all(json) else { return nil }
        return .some(list.first)
    }

    /// "visor-link-v1.17.ipa" gives "1.17". The Android app has the same name with another ending.
    static func version(ofFile name: String) -> String? {
        guard name.hasPrefix("visor-link-v"), name.hasSuffix(".ipa") else { return nil }
        let v = name.dropFirst(12).dropLast(4), parts = v.split(separator: ".", omittingEmptySubsequences: false)
        return (1...4).contains(parts.count) && parts.allSatisfy { $0.isDigits && $0.utf8.count <= 6 } ? String(v) : nil
    }

    public static func isNewer(_ a: String, than b: String) -> Bool {
        let x = a.split(separator: ".").map { Int($0) ?? 0 }, y = b.split(separator: ".").map { Int($0) ?? 0 }
        for i in 0..<max(x.count, y.count) {
            let p = i < x.count ? x[i] : 0, q = i < y.count ? y[i] : 0
            if p != q { return p > q }
        }
        return false
    }

    /// The points under the heading that names the iPhone or iPad, up to the next heading. The rest of the notes is about
    /// the TV and Android.
    static func news(_ body: String) -> [String] {
        var out: [String] = [], on = false
        for line in body.components(separatedBy: .newlines) {
            let s = line.trimmingCharacters(in: .whitespaces)
            if s.hasPrefix("#") {
                on = s.contains("iPhone") || s.contains("iPad") || s.contains("iOS")
            } else if on, s.hasPrefix("- ") || s.hasPrefix("* "), out.count < 12 {
                out.append(String(s.dropFirst(2).replacingOccurrences(of: "**", with: "").prefix(300)))
            }
        }
        return out
    }
}
