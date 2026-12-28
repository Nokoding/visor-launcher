import Foundation
import Testing
@testable import VisorCore

@Suite struct AddressTests {
    @Test(arguments: ["192.168.1.50", "10.0.0.2", "172.16.0.1", "172.31.255.255", "169.254.1.1", "onn-tv", "deck.local", "tv.home.arpa"])
    func home(_ host: String) { #expect(TVAddress(host: host)?.host == host) }

    @Test(arguments: ["8.8.8.8", "172.32.0.1", "192.169.1.1", "example.com", "1.2.3", "999.1.1.1", "", "a b", "x..local", ".local", "127.0.0.1", "192.168.1.1@evil.com"])
    func notHome(_ host: String) { #expect(TVAddress(host: host) == nil) }

    @Test func typed() {
        #expect(TVAddress(typed: " http://192.168.1.20:9000/x ") == TVAddress(host: "192.168.1.20", port: 9000))
        #expect(TVAddress(typed: "192.168.1.20")?.port == 8765)
        for bad in ["192.168.1.20:0", "192.168.1.20:65536", "192.168.1.20:", "192.168.1.20:80x", "192.168.1.20:80:90"] { #expect(TVAddress(typed: bad) == nil) }
        #expect(TVAddress(host: "deck.local")?.url("/ping")?.absoluteString == "http://deck.local:8765/ping")
    }
}

@Suite struct PairingTests {
    @Test func link() throws {
        let l = try #require(PairLink("visorlink://pair?h=192.168.1.50&p=8765&c=123456&n=Living%20room"))
        #expect(l.address == TVAddress(host: "192.168.1.50") && l.code == "123456" && l.name == "Living room")
        let plus = try #require(PairLink("VISORLINK://PAIR?h=10.0.0.5&n=Living+room&c=12345"))
        #expect(plus.name == "Living room" && plus.code.isEmpty && plus.address.port == 8765)
        #expect(PairLink("visorlink://pair?h=10.0.0.5&h=10.0.0.6")?.address.host == "10.0.0.5")
    }

    @Test(arguments: ["https://pair?h=10.0.0.5", "visorlink://other?h=10.0.0.5", "visorlink://pair", "visorlink://pair?h=example.com&c=123456", "visorlink://pair?h=10.0.0.5&p=0", "visorlink://pair?h=10.0.0.5&p=x", ""])
    func badLink(_ s: String) { #expect(PairLink(s) == nil) }

    @Test func codes() {
        #expect(PairCode.valid("012345") && !PairCode.valid("12345") && !PairCode.valid("12345a") && !PairCode.valid("١٢٣٤٥٦"))
        #expect(PairCode.clean("123 456 7") == "123456" && PairCode.clean("a1b2") == "12")
    }

    @Test func names() {
        #expect(TVName.clean("  A\nB  ") == "A B" && TVName.clean(String(repeating: "x", count: 99)).count == 40)
    }

    @Test func answers() {
        #expect(TVResult.forPairing(status: 403) == .wrongCode && TVResult.forPairing(status: 429) == .tooManyTries && TVResult.forPairing(status: 500) == .error(500))
        #expect(TVResult.forToken(status: 204) == .ok && TVResult.forToken(status: 401) == .removed)
    }
}

@Suite struct MessageTests {
    @Test func pair() throws {
        let o = try #require(try JSONSerialization.jsonObject(with: Messages.pair(code: "123456", device: String(repeating: "i", count: 80))) as? [String: Any])
        #expect(o["v"] as? Int == 1 && o["code"] as? String == "123456" && (o["name"] as? String)?.count == 60)
    }

    @Test func token() {
        let good = String(repeating: "0a", count: 32)
        #expect(Messages.token(from: Data(#"{"token":"\#(good)"}"#.utf8)) == good)
        for bad in [#"{"token":"0A"}"#, #"{"token":"\#(good.uppercased())"}"#, "{}", "x", ""] { #expect(Messages.token(from: Data(bad.utf8)) == nil) }
    }

    @Test func note() throws {
        let o = try #require(try JSONSerialization.jsonObject(with: Messages.testNote(now: Date(timeIntervalSince1970: 2))) as? [String: Any])
        #expect(o["when"] as? Int == 2000 && o["id"] as? String == "visorlink-test-2000" && o["dm"] as? Bool == false && o["v"] as? Int == 1)
    }
}
