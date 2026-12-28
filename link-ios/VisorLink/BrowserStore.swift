import Foundation
import Network
import Security
import VisorCore

/// What the browser keeps on this device: favorites, recent sites and the Ad Block choices in a file that stays out of
/// backups, the proxy in the defaults and its password in the Keychain. Addresses are never logged.
enum BrowserStore {
    private static let proxyKey = "browserProxy"
    private static let secret: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "com.nokoding.visorlink.proxy",
        kSecAttrAccount as String: "password",
    ]

    /// Made when it is not there, and left out of backups.
    static func folder() -> URL {
        let url = URL.applicationSupportDirectory.appending(path: "Browser", directoryHint: .isDirectory)
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        keepOutOfBackup(url)
        // where WebKit puts a site's cookies and storage, as far as an app can reach it
        keepOutOfBackup(URL.libraryDirectory.appending(path: "WebKit", directoryHint: .isDirectory))
        return url
    }

    static func keepOutOfBackup(_ url: URL) {
        var url = url
        var values = URLResourceValues()
        values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
    }

    static func shelf() -> WebShelf { WebShelf.read(try? Data(contentsOf: folder().appending(path: "shelf.json"))) }

    static func keep(_ shelf: WebShelf) {
        try? shelf.data.write(to: folder().appending(path: "shelf.json"), options: .atomic)
    }

    static func proxy() -> WebProxy {
        UserDefaults.standard.data(forKey: proxyKey).flatMap { try? JSONDecoder().decode(WebProxy.self, from: $0) } ?? WebProxy()
    }

    static func password() -> String {
        var q = secret
        q[kSecReturnData as String] = true
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data else { return "" }
        return String(decoding: data, as: UTF8.self)
    }

    static func keep(_ proxy: WebProxy, password: String) {
        UserDefaults.standard.set(try? JSONEncoder().encode(proxy), forKey: proxyKey)
        SecItemDelete(secret as CFDictionary)
        guard !password.isEmpty else { return }
        var q = secret
        q[kSecValueData as String] = Data(password.utf8)
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(q as CFDictionary, nil)
    }
}

extension WebProxy {
    /// For WebKit and URLSession. Nothing goes around it when the proxy does not answer.
    func configuration(password: String) -> ProxyConfiguration? {
        guard usable, let number = NWEndpoint.Port(rawValue: UInt16(port)) else { return nil }
        let end = NWEndpoint.hostPort(host: NWEndpoint.Host(host), port: number)
        var made = kind == .socks5 ? ProxyConfiguration(socksv5Proxy: end) : ProxyConfiguration(httpCONNECTProxy: end, tlsOptions: nil)
        if !user.isEmpty { made.applyCredential(username: user, password: password) }
        made.allowFailover = false
        return made
    }
}
