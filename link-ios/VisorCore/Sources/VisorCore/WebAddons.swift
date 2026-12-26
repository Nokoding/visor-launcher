import Foundation

/// What an add-on asks for, in plain words.
public enum WebAddons {
    private static let words: [String: String] = [
        "activeTab": "See the page you are on when you use it",
        "alarms": "Run things later",
        "clipboardWrite": "Put things on the clipboard",
        "contextMenus": "Add entries to menus",
        "cookies": "Read and change your cookies, which includes your sign ins",
        "declarativeNetRequest": "Block or change what pages load",
        "declarativeNetRequestFeedback": "See which things it blocked",
        "declarativeNetRequestWithHostAccess": "Block or change what pages load",
        "menus": "Add entries to menus",
        "nativeMessaging": "Talk to this app",
        "scripting": "Run its own code in pages",
        "storage": "Keep its settings",
        "tabs": "See the address and title of your pages",
        "unlimitedStorage": "Keep a lot of data",
        "webNavigation": "See which pages you open",
        "webRequest": "See everything pages load",
    ]

    public static func permission(_ name: String) -> String {
        words[name] ?? "Use \"\(PlayFile.plain(name).prefix(40))\""
    }

    /// patterns: match patterns such as "<all_urls>" or "*://*.example.com/*".
    public static func sites(_ patterns: [String]) -> String? {
        if patterns.isEmpty { return nil }
        var hosts: [String] = []
        for p in patterns {
            if p == "<all_urls>" { return "Read and change every site you visit" }
            guard let r = p.range(of: "://") else { continue }
            var h = String(p[r.upperBound...].prefix { $0 != "/" })
            if h == "*" { return "Read and change every site you visit" }
            if h.hasPrefix("*.") { h.removeFirst(2) }
            if !h.isEmpty && !hosts.contains(h) { hosts.append(h) }
        }
        if hosts.isEmpty { return nil }
        let shown = hosts.sorted().prefix(3).joined(separator: ", ")
        return "Read and change \(shown)" + (hosts.count > 3 ? " and \(hosts.count - 3) more" : "")
    }
}
