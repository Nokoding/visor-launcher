import Foundation
#if canImport(CryptoKit)
import CryptoKit
#endif

/// SHA-256, SHA-512 and HKDF for adb. Apple's CryptoKit does the hashing. Linux has no CryptoKit, so the tests there use
/// the two short versions below, checked against the same vectors.
enum AdbHash {
    static func sha256(_ d: Data) -> Data {
        #if canImport(CryptoKit)
        return Data(SHA256.hash(data: d))
        #else
        return Linux.sha256(d)
        #endif
    }

    static func sha512(_ d: Data) -> Data {
        #if canImport(CryptoKit)
        return Data(SHA512.hash(data: d))
        #else
        return Linux.sha512(d)
        #endif
    }

    static func hmac256(key: Data, _ message: Data) -> Data {
        var k = [UInt8](key.count > 64 ? sha256(key) : key)
        k += [UInt8](repeating: 0, count: 64 - k.count)
        let inner = sha256(Data(k.map { $0 ^ 0x36 }) + message)
        return sha256(Data(k.map { $0 ^ 0x5c }) + inner)
    }

    /// RFC 5869 with SHA-256. An empty salt is 32 zeros.
    static func hkdf(_ ikm: Data, salt: Data = Data(), info: Data, length: Int) -> Data {
        let prk = hmac256(key: salt.isEmpty ? Data(count: 32) : salt, ikm)
        var out = Data(), t = Data(), i: UInt8 = 1
        while out.count < length {
            t = hmac256(key: prk, t + info + Data([i]))
            out += t
            i &+= 1
        }
        return out.prefix(length)
    }
}

#if !canImport(CryptoKit)
private enum Linux {
    /// The first 64 bits of the fractional parts of the cube roots of the first 80 primes. SHA-256 takes the top halves of the first 64.
    static let k: [UInt64] = [
        0x428a2f98d728ae22, 0x7137449123ef65cd, 0xb5c0fbcfec4d3b2f, 0xe9b5dba58189dbbc, 0x3956c25bf348b538, 0x59f111f1b605d019,
        0x923f82a4af194f9b, 0xab1c5ed5da6d8118, 0xd807aa98a3030242, 0x12835b0145706fbe, 0x243185be4ee4b28c, 0x550c7dc3d5ffb4e2,
        0x72be5d74f27b896f, 0x80deb1fe3b1696b1, 0x9bdc06a725c71235, 0xc19bf174cf692694, 0xe49b69c19ef14ad2, 0xefbe4786384f25e3,
        0x0fc19dc68b8cd5b5, 0x240ca1cc77ac9c65, 0x2de92c6f592b0275, 0x4a7484aa6ea6e483, 0x5cb0a9dcbd41fbd4, 0x76f988da831153b5,
        0x983e5152ee66dfab, 0xa831c66d2db43210, 0xb00327c898fb213f, 0xbf597fc7beef0ee4, 0xc6e00bf33da88fc2, 0xd5a79147930aa725,
        0x06ca6351e003826f, 0x142929670a0e6e70, 0x27b70a8546d22ffc, 0x2e1b21385c26c926, 0x4d2c6dfc5ac42aed, 0x53380d139d95b3df,
        0x650a73548baf63de, 0x766a0abb3c77b2a8, 0x81c2c92e47edaee6, 0x92722c851482353b, 0xa2bfe8a14cf10364, 0xa81a664bbc423001,
        0xc24b8b70d0f89791, 0xc76c51a30654be30, 0xd192e819d6ef5218, 0xd69906245565a910, 0xf40e35855771202a, 0x106aa07032bbd1b8,
        0x19a4c116b8d2d0c8, 0x1e376c085141ab53, 0x2748774cdf8eeb99, 0x34b0bcb5e19b48a8, 0x391c0cb3c5c95a63, 0x4ed8aa4ae3418acb,
        0x5b9cca4f7763e373, 0x682e6ff3d6b2b8a3, 0x748f82ee5defb2fc, 0x78a5636f43172f60, 0x84c87814a1f0ab72, 0x8cc702081a6439ec,
        0x90befffa23631e28, 0xa4506cebde82bde9, 0xbef9a3f7b2c67915, 0xc67178f2e372532b, 0xca273eceea26619c, 0xd186b8c721c0c207,
        0xeada7dd6cde0eb1e, 0xf57d4f7fee6ed178, 0x06f067aa72176fba, 0x0a637dc5a2c898a6, 0x113f9804bef90dae, 0x1b710b35131c471b,
        0x28db77f523047d84, 0x32caab7b40c72493, 0x3c9ebe0a15c9bebc, 0x431d67c49c100d4c, 0x4cc5d4becb3e42b6, 0x597f299cfc657e2a,
        0x5fcb6fab3ad6faec, 0x6c44198c4a475817,
    ]

    private static func pad(_ d: Data, block: Int) -> [UInt8] {
        var m = [UInt8](d)
        m.append(0x80)
        while m.count % block != block - block / 8 { m.append(0) }
        let bits = UInt64(d.count) * 8
        if block == 128 { m += [UInt8](repeating: 0, count: 8) }
        for i in (0..<8).reversed() { m.append(UInt8(truncatingIfNeeded: bits >> (8 * UInt64(i)))) }
        return m
    }

    private static func run<W: FixedWidthInteger & UnsignedInteger>(_ d: Data, start: [W], rounds: Int, k: [W], big0: [Int], big1: [Int], small0: [Int], small1: [Int]) -> Data {
        let size = W.bitWidth / 8, m = pad(d, block: size * 16)
        func rot(_ x: W, _ n: Int) -> W { (x >> n) | (x << (W.bitWidth - n)) }
        var h = start
        for base in stride(from: 0, to: m.count, by: size * 16) {
            var w = [W](repeating: 0, count: rounds)
            for i in 0..<16 { for j in 0..<size { w[i] = (w[i] << 8) | W(m[base + i * size + j]) } }
            for i in 16..<rounds {
                let a = w[i - 15], b = w[i - 2]
                let s0 = rot(a, small0[0]) ^ rot(a, small0[1]) ^ (a >> small0[2])
                let s1 = rot(b, small1[0]) ^ rot(b, small1[1]) ^ (b >> small1[2])
                w[i] = w[i - 16] &+ s0 &+ w[i - 7] &+ s1
            }
            var v = h
            for i in 0..<rounds {
                let e1 = rot(v[4], big1[0]) ^ rot(v[4], big1[1]) ^ rot(v[4], big1[2])
                let ch = (v[4] & v[5]) ^ (~v[4] & v[6])
                let t1 = v[7] &+ e1 &+ ch &+ k[i] &+ w[i]
                let e0 = rot(v[0], big0[0]) ^ rot(v[0], big0[1]) ^ rot(v[0], big0[2])
                let maj = (v[0] & v[1]) ^ (v[0] & v[2]) ^ (v[1] & v[2])
                v = [t1 &+ e0 &+ maj, v[0], v[1], v[2], v[3] &+ t1, v[4], v[5], v[6]]
            }
            for i in 0..<8 { h[i] = h[i] &+ v[i] }
        }
        var out = Data()
        for x in h { for i in (0..<size).reversed() { out.append(UInt8(truncatingIfNeeded: x >> (8 * i))) } }
        return out
    }

    static func sha256(_ d: Data) -> Data {
        run(d, start: [0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19] as [UInt32],
            rounds: 64, k: k.prefix(64).map { UInt32($0 >> 32) }, big0: [2, 13, 22], big1: [6, 11, 25], small0: [7, 18, 3], small1: [17, 19, 10])
    }

    static func sha512(_ d: Data) -> Data {
        run(d, start: [0x6a09e667f3bcc908, 0xbb67ae8584caa73b, 0x3c6ef372fe94f82b, 0xa54ff53a5f1d36f1,
                       0x510e527fade682d1, 0x9b05688c2b3e6c1f, 0x1f83d9abfb41bd6b, 0x5be0cd19137e2179] as [UInt64],
            rounds: 80, k: k, big0: [28, 34, 39], big1: [14, 18, 41], small0: [1, 8, 7], small1: [19, 61, 6])
    }
}
#endif
