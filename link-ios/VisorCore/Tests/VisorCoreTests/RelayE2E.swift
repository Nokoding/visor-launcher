import Foundation
import Testing
@testable import VisorCore

/// The relay as the app runs it (WebProbe, WebRelay, WebServer), for link-ios/tools/relay-e2e.sh. Skipped in an ordinary run.
/// The one difference to the app: the script's web server is on this computer, so this machine's own address is let through.
/// Writes the choice and the address for "the TV" to VISOR_E2E_OUT and serves until VISOR_E2E_OUT.stop is there.
struct RelayE2E {
    @Test(.enabled(if: ProcessInfo.processInfo.environment["VISOR_E2E_URL"] != nil))
    func serve() throws {
        let env = ProcessInfo.processInfo.environment
        let url = try #require(env["VISOR_E2E_URL"]), out = try #require(env["VISOR_E2E_OUT"])
        let cookies = WebCookies([.init(name: "sid", value: "letmein", domain: "localhost")])
        let up = WebUpstream(jar: cookies, rule: NetGuard.Rule(name: { $0 == "localhost" },
                                                               address: { $0 == [127, 0, 0, 1] || $0 == Array(repeating: 0, count: 15) + [1] }))
        defer { up.close() }
        var finds = WebFind()
        finds.add(url, referer: "https://videosite.example/", userAgent: "Mozilla/5.0 (test page)")
        var v = try #require(finds.video(url))
        WebProbe.look(&v, up)
        let plain = WebProbe.plain(v, up)
        let relay = WebRelay(up: up, as: .init(userAgent: v.userAgent, referer: v.referer, origin: v.origin), url: url, hls: v.kind == .hls)
        let server = try #require(WebServer(relay: relay, only: "127.0.0.1"))
        defer { server.stop() }
        let said = "found: \(v.label) master=\(v.master) dead=\(v.dead) locked=\(v.locked)\nplain: \(plain)\nurl: \(server.url(local: "127.0.0.1"))\n"
        try said.write(toFile: out, atomically: true, encoding: .utf8)
        let end = Date().addingTimeInterval(200)
        while !FileManager.default.fileExists(atPath: out + ".stop") && Date() < end { Thread.sleep(forTimeInterval: 0.1) }
        try (said + "sent: \(server.sent)\n").write(toFile: out, atomically: true, encoding: .utf8)
    }
}
