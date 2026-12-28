import Foundation
import VisorCore

/// The TV this device is paired with. The token is not in here, it stays in the Keychain.
struct PairedTV: Codable, Equatable {
    var name: String
    var address: TVAddress

    /// What the share extension finds.
    static func shared() -> PairedTV? {
        TokenStore.read(.place).flatMap { try? JSONDecoder().decode(PairedTV.self, from: Data($0.utf8)) }
    }

    /// Kept for the share extension. Nil takes it away.
    static func share(_ tv: PairedTV?) {
        guard let tv, let data = try? JSONEncoder().encode(tv) else { return TokenStore.clear(.place) }
        if shared() != tv { _ = TokenStore.write(String(decoding: data, as: UTF8.self), .place) }
    }
}

extension ShareBox {
    /// The folder that the app and its extension both may open. Nil when the signer gave them none.
    static var here: ShareBox? {
        let inside = Bundle.main.bundleURL.pathExtension == "appex"
        let named = group(bundle: Bundle.main.bundleIdentifier ?? "", inExtension: inside)
        // or whatever the signer called it
        let profile = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision").flatMap { try? Data(contentsOf: $0) }
        let groups = (named.map { [$0] } ?? []) + (profile.flatMap(Profile.init)?.groups ?? [])
        for g in groups { if let folder = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: g) { return ShareBox(folder) } }
        return nil
    }
}
