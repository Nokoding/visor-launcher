import Foundation
import Security
import VisorCore

/// Secrets in the Keychain of this device only. They are never logged and never leave in a backup. The share extension
/// reads them too: the signers give it the same rights as the app, whatever they rename both to.
enum TokenStore {
    enum Item: String {
        /// The pairing token of the TV.
        case tv = "com.nokoding.visorlink.tv"
        /// The TV's name and address, for the share extension, which cannot see the app's settings.
        case place = "com.nokoding.visorlink.place"
        func good(_ s: String) -> Bool {
            switch self {
            case .tv: PairToken.valid(s)
            case .place: s.utf8.count < 2000
            }
        }
    }

    private static func query(_ i: Item) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: i.rawValue, kSecAttrAccount as String: "token"]
    }

    static func read(_ i: Item = .tv) -> String? {
        var q = query(i)
        q[kSecReturnData as String] = true
        var out: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess, let data = out as? Data,
              let token = String(data: data, encoding: .utf8), i.good(token) else { return nil }
        return token
    }

    static func write(_ token: String, _ i: Item = .tv) -> Bool {
        clear(i)
        var q = query(i)
        q[kSecValueData as String] = Data(token.utf8)
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(q as CFDictionary, nil) == errSecSuccess
    }

    static func clear(_ i: Item = .tv) { SecItemDelete(query(i) as CFDictionary) }
}
