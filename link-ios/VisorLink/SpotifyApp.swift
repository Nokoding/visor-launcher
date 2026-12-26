import VisorCore

/// A Client ID that is built in, for people who build Visor Link for themselves. Empty here, and SpotifyView then asks for
/// one. It is not a secret (it is in the address of every sign in), and there is no client secret in this app.
enum SpotifyApp {
    static let clientID = ""

    /// What was typed when it is a Client ID, otherwise the built in one. Nil when neither works.
    static func pick(_ typed: String) -> String? { Spotify.clientID(typed) ?? (typed.isEmpty ? Spotify.clientID(clientID) : nil) }
}
