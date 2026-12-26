import Foundation

/// Asks a server what a link is. These are links to the internet, so this goes the ordinary way, proxy and all.
nonisolated enum LinkProbe {
    /// The content type, empty when it does not say, nil when there is no answer. Nothing of the video is loaded.
    @concurrent
    static func contentType(_ link: String) async -> String? {
        guard let url = URL(string: link) else { return nil }
        let session = URLSession(configuration: .ephemeral)
        defer { session.invalidateAndCancel() }
        // some servers refuse HEAD: then the first byte
        for method in ["HEAD", "GET"] {
            var r = URLRequest(url: url, timeoutInterval: 5)
            r.httpMethod = method
            if method == "GET" { r.setValue("bytes=0-0", forHTTPHeaderField: "Range") }
            guard let (bytes, answer) = try? await session.bytes(for: r), let http = answer as? HTTPURLResponse else { continue }
            bytes.task.cancel()
            if http.statusCode < 400 { return http.value(forHTTPHeaderField: "Content-Type") ?? "" }
        }
        return nil
    }
}
