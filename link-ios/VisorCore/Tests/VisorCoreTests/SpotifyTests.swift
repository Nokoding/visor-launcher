import Foundation
import Testing
@testable import VisorCore

@Suite struct SpotifyTests {
    // Made for these tests only, used nowhere else
    static let publicKey = """
        MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAwlwB27BFQrL/w2cBTqoCse5BCT0J3lvXeaIUmvWvaPCEqRS9ZeEp6jXA6M+hxptV28jSt2dQdxmA
        Y2h82QsO4NT5MI7tKJvOnKeN8+E4BVG/WpNenFLmRDkADq9vXu/sVEjXfXM4pgHW6VSEH2yGoUbpCvGgDp/Likfs8AMewozGSg+BLNGk9cjL8fi19v/a5Ye2
        Ti3eeYQXgcvl/vmnHTX+m39jgWbPZRIWsdghjI9yyBUsmqZ+6qmbyiAOiDBVHHRo+tshMTilxPOYHWTSEjtSrSTKtAi1C10ENnq2rpTIqLv8jRnWE7ldGkDs
        hoddqtl9/0Y6AOQB3c9hsypqDQIDAQAB
        """.filter { !$0.isWhitespace }
    static let publicInside = """
        MIIBCgKCAQEAwlwB27BFQrL/w2cBTqoCse5BCT0J3lvXeaIUmvWvaPCEqRS9ZeEp6jXA6M+hxptV28jSt2dQdxmAY2h82QsO4NT5MI7tKJvOnKeN8+E4BVG/
        WpNenFLmRDkADq9vXu/sVEjXfXM4pgHW6VSEH2yGoUbpCvGgDp/Likfs8AMewozGSg+BLNGk9cjL8fi19v/a5Ye2Ti3eeYQXgcvl/vmnHTX+m39jgWbPZRIW
        sdghjI9yyBUsmqZ+6qmbyiAOiDBVHHRo+tshMTilxPOYHWTSEjtSrSTKtAi1C10ENnq2rpTIqLv8jRnWE7ldGkDshoddqtl9/0Y6AOQB3c9hsypqDQIDAQAB
        """.filter { !$0.isWhitespace }
    static let testKey = """
        MIIEpAIBAAKCAQEAwlwB27BFQrL/w2cBTqoCse5BCT0J3lvXeaIUmvWvaPCEqRS9ZeEp6jXA6M+hxptV28jSt2dQdxmAY2h82QsO4NT5MI7tKJvOnKeN8+E4
        BVG/WpNenFLmRDkADq9vXu/sVEjXfXM4pgHW6VSEH2yGoUbpCvGgDp/Likfs8AMewozGSg+BLNGk9cjL8fi19v/a5Ye2Ti3eeYQXgcvl/vmnHTX+m39jgWbP
        ZRIWsdghjI9yyBUsmqZ+6qmbyiAOiDBVHHRo+tshMTilxPOYHWTSEjtSrSTKtAi1C10ENnq2rpTIqLv8jRnWE7ldGkDshoddqtl9/0Y6AOQB3c9hsypqDQID
        AQABAoIBABBWRQa3Gp9IZgTCAgNfeYIEzZ0t7wgsjqBn/hTnbWLkAramqmPnqQsJkSlQmJ/V20Hx77pgWgxkzZytgf8Jdary4+5PuUIWVKfo0p8LEZcq36uI
        oyV/N2FJLEbPuswPXT1ZcRmXp42Wrn6m7sMob2mbiQe1Nze7eVOqh5FGJd4C6z5DPpNiUt/duNT77XdHs/l8dQqV90BmZGRCX9xqDbYvhTFwwQndgrINKBmX
        I/d6853jxTUB0FdToobU3MXUKkiC0Y70fUTKYrViSdQtCtiKIS7195Ta0VN+xAtf1eLF1CDBHIqgDxcj/ggm4cpeJ3Ktw9laXQIQRiXXxazjGhkCgYEA5Iya
        Fak0x0ciB1b7b9lQ5rt57LJO7FyAhP6hAGVC/+i6Nmt2LDBJ/I7Sp5HqRldAVYip0x0qcFF3iFlAeqW6r87sgP908rKHPSugf3KrrxVsmK6Q7rfT92+tgWhY
        k1ytm2eKx/+v2OpdbuXC3227X8itAA3JWFT00LsrErBhwUkCgYEA2bQkRs6oRjkEEtefZGHrQxBqlwLRC/UuYdx8Ln099fOWPdUGI2jtTbpcMWMve6g8piAX
        Vg/Gpp+cG4dND0rfURaYyKLJj+vKEsnRWX8OvHew5KC7oxDbDce8f3bghQtlURSRg/AgYS6nK+aiI5PVMKZX6xZ7HEaOI1D0VO24JqUCgYAO56R82SYaAOeV
        NvT63F9MTNmsuAwxme6/vaNeVTxDWDgcqHFyfEu27tGKIBf5MmN9sIXywKot3QJAoCF2XiyInqQJ3Z8Q3Ne5A4laBm5v4qPMaUYGa3KlZmEYWWe9ZIPl6KDC
        XkhnixFA1DcbPxrDKmEt6bhBzHiSzEII2/vkEQKBgQCm5xi4wE76J1QcLfshNoDrVXaid6JVDI+Wrzb1XUdXfHw+w0aFdzgXUzzDEEui/gQhSJEbhdTCgbNo
        134Yr0ouHKjdiRAGqrqtVNSPTH27t/eCEEhKZ+3IzsyQ3E6dMXNnieFVyY7Jcr7vRU4hAIF9XsogjYes0dq+8J2hTu7TkQKBgQC1OEPJVoiyDLjcJBAl33F6
        Ji3YEUvWLsZMlYi7bIzdgahUU3XXMBENhbb8kkKqOExOSeA+dzBTUqklClGYlyUt10A6QTl4hGbo+rXyM9u40dhZCoJp4dAPSlQwRqY+41Jm/4OFWwn9M6hl
        Zk/bE2nLAGtE8jzs+RyejQZZCVMC5A==
        """.filter { !$0.isWhitespace }
    /// 0123456789abcdef twice, locked with OAEP, SHA-256 and MGF1 with SHA-256, the way the TV opens it.
    static let locked = """
        NBFIHtikWNdnDOto98pHpOpoGvkfhqh1ZBNdttIzgUO09ETwtmg9FSMiFFcr77nu4mdJHuPS7gyATU6MT21bP8EgNiDYj6Sji3VQUMybcbppCKWPOqNgkDTd
        pnZ6/N7rABv9KGLyGFkj7FVvT1CUdLSmsaOjFpKOw9i8zMKt/yoYdsi/DNBIl1gQ/7jEaVUOcELLjvs67f5CyCL3gM92bVsfF5QLjyvlVd6ZuzUpIm0SnSg6
        xuxHsaB1hDGMaCKmYYHK+6sFVXD4fh6GLP0E1kwi+pGZmwddzAToNT0wod1Y6t0Rd59/uovumoYu2EEsvTxQfQseOT/xBG3DlG4nig==
        """.filter { !$0.isWhitespace }
    static let id = String(repeating: "0a", count: 16)

    @Test func clientID() {
        #expect(Spotify.clientID(" 0123456789abcdefABCDEF0123456789 \n") == "0123456789abcdefABCDEF0123456789")
        #expect(Spotify.clientID("0123") == nil && Spotify.clientID(String(repeating: "g", count: 32)) == nil)
    }

    @Test func answers() throws {
        func a(_ s: String) throws -> Spotify.Answer { Spotify.answer(try #require(URL(string: s)), state: "S") }
        #expect(try a("visorlink-spotify://callback?code=AB-c_1&state=S") == .code("AB-c_1"))
        #expect(try a("Visorlink-Spotify://callback/?state=S&code=x#_=_") == .code("x"))
        for bad in ["visorlink-spotify://callback?code=x&state=T", "visorlink-spotify://callback?code=x", "visorlink-spotify://callback?state=S",
                    "visorlink-spotify://callback?error=access_denied&state=S", "visorlink://callback?code=x&state=S", "visorlink-spotify://other?code=x&state=S"] {
            guard case .refused = try a(bad) else { Issue.record("took \(bad)"); continue }
        }
        #expect(Spotify.answer(URL(string: "visorlink-spotify://callback?code=x&state=")!, state: "") != .code("x"))
    }

    @Test func form() {
        let s = String(decoding: Spotify.exchangeBody(clientID: "c", code: "a+b/&=", verifier: "v"), as: UTF8.self)
        #expect(s == "grant_type=authorization_code&code=a%2Bb%2F%26%3D&redirect_uri=visorlink-spotify%3A%2F%2Fcallback&client_id=c&code_verifier=v")
        let u = Spotify.authorizeURL(clientID: "c", challenge: "h", state: "s")?.absoluteString ?? ""
        #expect(u.contains("scope=user-read-playback-state%20user-modify-playback-state") && u.contains("code_challenge_method=S256"))
        let v = Spotify.random(bytes: 64)
        #expect(v.count == 86 && v != Spotify.random(bytes: 64) && !v.contains("="))
    }

    @Test func replies() {
        #expect(Spotify.refreshToken(Data(#"{"access_token":"x","refresh_token":"AQ_abc-DEF.1234567890"}"#.utf8)) == "AQ_abc-DEF.1234567890")
        #expect(Spotify.refreshToken(Data(#"{"access_token":"x"}"#.utf8)) == nil && Spotify.refreshToken(Data(#"{"refresh_token":"has spaces in the text"}"#.utf8)) == nil)
        #expect(Spotify.offerState(Data(#"{"state":"ready"}"#.utf8)) == "ready" && Spotify.offerState(Data()).isEmpty)
        #expect(Spotify.Offer(Data(#"{"id":"../../x","key":"AAAA"}"#.utf8)) == nil)
    }

    @Test func keyHeader() throws {
        let x509 = try #require(Data(base64Encoded: Self.publicKey))
        #expect(Spotify.inner(x509)?.base64EncodedString() == Self.publicInside)
        for n in 0..<40 { _ = Spotify.inner(x509.prefix(n)) }   // must not crash
        #expect(Spotify.inner(Data([0x30, 0x84, 1, 1, 1, 1])) == nil)
    }
}

#if canImport(CryptoKit)
import CryptoKit
import Security

extension SpotifyTests {
    private func key() throws -> SecKey {
        let a: [CFString: Any] = [kSecAttrKeyType: kSecAttrKeyTypeRSA, kSecAttrKeyClass: kSecAttrKeyClassPrivate]
        let der = try #require(Data(base64Encoded: Self.testKey))
        return try #require(SecKeyCreateWithData(der as CFData, a as CFDictionary, nil))
    }

    @Test func challenge() {
        // the example of RFC 7636
        let u = Spotify.signInURL(clientID: "c", verifier: "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", state: "s")?.absoluteString ?? ""
        #expect(u.contains("code_challenge=E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"))
    }

    @Test func sameLockAsTheTV() throws {
        let open = SecKeyCreateDecryptedData(try key(), .rsaEncryptionOAEPSHA256, try #require(Data(base64Encoded: Self.locked)) as CFData, nil)
        #expect(open as Data? == Data("0123456789abcdef0123456789abcdef".utf8))
    }

    @Test func handOver() throws {
        let offer = try #require(Spotify.Offer(Data(#"{"id":"\#(Self.id)","key":"\#(Self.publicKey)"}"#.utf8)))
        #expect(Spotify.checkCode(offer) == "EEC2 4219 E0C0")
        let body = try #require(Spotify.seal(offer, clientID: "client", refresh: "secret"))
        let o = try #require(try JSONSerialization.jsonObject(with: body) as? [String: String])
        func part(_ n: String) throws -> Data { try #require(Data(base64Encoded: o[n] ?? "")) }
        #expect(o["id"] == Self.id && !String(decoding: body, as: UTF8.self).contains("secret"))
        let once = try #require(SecKeyCreateDecryptedData(try key(), .rsaEncryptionOAEPSHA256, try part("k") as CFData, nil)) as Data
        let all = try part("data")
        let box = try AES.GCM.SealedBox(nonce: AES.GCM.Nonce(data: try part("iv")), ciphertext: all.dropLast(16), tag: all.suffix(16))
        let plain = try AES.GCM.open(box, using: SymmetricKey(data: once), authenticating: Data(Self.id.utf8))
        #expect(try JSONSerialization.jsonObject(with: plain) as? [String: String] == ["c": "client", "r": "secret"])
    }
}
#endif
