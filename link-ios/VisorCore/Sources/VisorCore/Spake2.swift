import Foundation

/// SPAKE2 over edwards25519 as BoringSSL's spake25519.cc does it, which is what Android's adbd uses for Wireless
/// debugging pairing. A port of the Android app's Spake2.java: same names, same transcript. Alice is the pairing
/// client (this app), Bob is adbd.
///
/// Not constant time. A person types one code on a home network and adbd closes after a wrong try, so that is accepted.
/// Not audited.
public struct Spake2 {
    public enum Role: Sendable { case alice, bob }

    static let M_HEX = "5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"
    static let N_HEX = "10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"

    static let BASE = Point.decode(Field(4).times(Field(5).inverse()).encode())!   // sign bit 0: the base point with even x
    static let M = Point.decode(Data(adbHex: M_HEX))!
    static let N = Point.decode(Data(adbHex: N_HEX))!

    private let role: Role
    private let myName, theirName: Data
    private var privateKey = Scalar(), passwordScalar = Scalar()
    private var passwordHash = Data(), myMsg = Data()

    public init(role: Role, myName: Data, theirName: Data) {
        self.role = role
        self.myName = myName
        self.theirName = theirName
    }

    /// The 32 byte message to send to the peer. `random64` is given only by the tests.
    public mutating func generateMessage(password: Data, random64: Data? = nil) -> Data {
        var rng = SystemRandomNumberGenerator()
        let random = random64 ?? Data((0..<64).map { _ in UInt8.random(in: 0...255, using: &rng) })
        precondition(random.count == 64, "need 64 random bytes")
        // private key: random reduced mod l, times the cofactor 8
        privateKey = Scalar.reduce(random).shiftedLeft(3)
        let pub = Self.BASE.multiply(privateKey)
        passwordHash = AdbHash.sha512(password)
        var w = Scalar.reduce(passwordHash)
        // the password scalar fix BoringSSL added: make it a multiple of 8 by adding l, 2l, 4l when the low bits are set
        var ord = Scalar.L
        for bit in 0..<3 {
            if w.bit(bit) { w = w.adding(ord) }
            ord = ord.shiftedLeft(1)
        }
        passwordScalar = w
        let mask = (role == .alice ? Self.M : Self.N).multiply(passwordScalar)
        myMsg = pub.add(mask).encode()
        return myMsg
    }

    /// The 64 byte shared key, or nil when the peer's message is not a valid point. Call `generateMessage` first.
    public func processMessage(_ theirMsg: Data) -> Data? {
        guard !myMsg.isEmpty, let q = Point.decode(theirMsg) else { return nil }
        let peersMask = (role == .alice ? Self.N : Self.M).multiply(passwordScalar)
        let dh = q.add(peersMask.negated()).multiply(privateKey).encode()
        let theirs = Data(theirMsg)
        let order = role == .alice ? [myName, theirName, myMsg, theirs, dh, passwordHash] : [theirName, myName, theirs, myMsg, dh, passwordHash]
        var all = Data()
        for part in order {
            var n = UInt64(part.count)
            for _ in 0..<8 { all.append(UInt8(truncatingIfNeeded: n)); n >>= 8 }
            all += part
        }
        return AdbHash.sha512(all)
    }

    // MARK: - Curve

    /// A point in extended coordinates (X:Y:Z:T), x = X/Z, y = Y/Z, T = XY/Z.
    struct Point {
        let x, y, z, t: Field

        static let zero = Point(x: Field(0), y: Field(1), z: Field(1), t: Field(0))
        static let d = Field(121665).negated().times(Field(121666).inverse())
        static let d2 = d.plus(d)
        static let sqrtM1 = Field(2).power(Field.sqrtM1Exponent)

        /// Unified addition for a = -1 twisted Edwards curves (add-2008-hwcd-3), complete for this curve.
        func add(_ q: Point) -> Point {
            let a = y.minus(x).times(q.y.minus(q.x))
            let b = y.plus(x).times(q.y.plus(q.x))
            let c = t.times(Self.d2).times(q.t)
            let dd = z.plus(z).times(q.z)
            let e = b.minus(a), f = dd.minus(c), g = dd.plus(c), h = b.plus(a)
            return Point(x: e.times(f), y: g.times(h), z: f.times(g), t: e.times(h))
        }

        func negated() -> Point { Point(x: x.negated(), y: y, z: z, t: t.negated()) }

        func multiply(_ k: Scalar) -> Point {
            var r = Point.zero
            for i in (0..<256).reversed() {
                r = r.add(r)
                if k.bit(i) { r = r.add(self) }
            }
            return r
        }

        func encode() -> Data {
            let zi = z.inverse()
            var out = y.times(zi).encode()
            if x.times(zi).isOdd { out[31] |= 0x80 }
            return out
        }

        var isZero: Bool { x.isZero && y.equals(z) }

        /// Nil when it is not 32 bytes or not on the curve.
        static func decode(_ enc: Data) -> Point? {
            guard enc.count == 32 else { return nil }
            var bytes = [UInt8](enc)
            let sign = bytes[31] & 0x80 != 0
            bytes[31] &= 0x7f
            let y = Field(bytes: bytes), y2 = y.times(y)
            let u = y2.minus(Field(1)), v = d.times(y2).plus(Field(1))
            // x = u v^3 (u v^7)^((p-5)/8)
            let v3 = v.times(v).times(v), v7 = v3.times(v3).times(v)
            var x = u.times(v3).times(u.times(v7).power(Field.rootExponent))
            let vx2 = v.times(x).times(x)
            if !vx2.equals(u) {
                guard vx2.equals(u.negated()) else { return nil }
                x = x.times(sqrtM1)
            }
            if x.isOdd != sign { x = x.negated() }
            return Point(x: x, y: y, z: Field(1), t: x.times(y))
        }
    }

    /// A number mod p = 2^255 - 19 in four 64 bit limbs, lowest first. It is kept below 2^256 and only brought below p
    /// when it is compared or written. 2^256 is 38 mod p, which is all the reducing there is.
    struct Field {
        var l: (UInt64, UInt64, UInt64, UInt64)

        init(_ v: UInt64) { l = (v, 0, 0, 0) }
        private init(_ a: [UInt64]) { l = (a[0], a[1], a[2], a[3]) }
        /// Little endian.
        init(bytes: [UInt8]) { self.init(Scalar.limbs(bytes, 4)) }

        private var a: [UInt64] { [l.0, l.1, l.2, l.3] }

        static let p: [UInt64] = [0xffff_ffff_ffff_ffed, UInt64.max, UInt64.max, 0x7fff_ffff_ffff_ffff]
        /// p - 2
        static let inverseExponent: [UInt64] = [0xffff_ffff_ffff_ffeb, UInt64.max, UInt64.max, 0x7fff_ffff_ffff_ffff]
        /// (p - 5) / 8
        static let rootExponent: [UInt64] = [0xffff_ffff_ffff_fffd, UInt64.max, UInt64.max, 0x0fff_ffff_ffff_ffff]
        /// (p - 1) / 4
        static let sqrtM1Exponent: [UInt64] = [0xffff_ffff_ffff_fffb, UInt64.max, UInt64.max, 0x1fff_ffff_ffff_ffff]

        /// Adds `carry` times 2^256, as 38 each.
        private static func fold(_ r: inout [UInt64], _ carry: UInt64) {
            var add = carry &* 38
            while add != 0 {
                var i = 0
                while i < 4 && add != 0 {
                    let (s, o) = r[i].addingReportingOverflow(add)
                    r[i] = s
                    add = o ? 1 : 0
                    i += 1
                }
                add = add != 0 ? 38 : 0
            }
        }

        func plus(_ o: Field) -> Field {
            var r = a
            let carry = Scalar.add(&r, o.a)
            Self.fold(&r, carry)
            return Field(r)
        }

        func minus(_ o: Field) -> Field {
            var r = a
            var borrow = Scalar.subtract(&r, o.a)
            while borrow != 0 { borrow = Scalar.subtract(&r, [38, 0, 0, 0]) }
            return Field(r)
        }

        func negated() -> Field { Field(0).minus(self) }

        func times(_ o: Field) -> Field {
            let x = a, y = o.a
            var t = [UInt64](repeating: 0, count: 8)
            for i in 0..<4 {
                var carry: UInt64 = 0
                for j in 0..<4 {
                    let (hi, lo) = x[i].multipliedFullWidth(by: y[j])
                    let (s1, o1) = t[i + j].addingReportingOverflow(lo)
                    let (s2, o2) = s1.addingReportingOverflow(carry)
                    t[i + j] = s2
                    carry = hi &+ (o1 ? 1 : 0) &+ (o2 ? 1 : 0)
                }
                t[i + 4] = carry
            }
            var r = Array(t[0..<4]), carry: UInt64 = 0
            for i in 0..<4 {
                let (hi, lo) = t[i + 4].multipliedFullWidth(by: 38)
                let (s1, o1) = r[i].addingReportingOverflow(lo)
                let (s2, o2) = s1.addingReportingOverflow(carry)
                r[i] = s2
                carry = hi &+ (o1 ? 1 : 0) &+ (o2 ? 1 : 0)
            }
            Self.fold(&r, carry)
            return Field(r)
        }

        func power(_ e: [UInt64]) -> Field {
            var r = Field(1)
            for i in (0..<256).reversed() {
                r = r.times(r)
                if e[i / 64] >> (i % 64) & 1 == 1 { r = r.times(self) }
            }
            return r
        }

        func inverse() -> Field { power(Self.inverseExponent) }

        private var canonical: [UInt64] {
            var r = a
            while !Scalar.less(r, Self.p) { _ = Scalar.subtract(&r, Self.p) }
            return r
        }

        var isOdd: Bool { canonical[0] & 1 == 1 }
        var isZero: Bool { canonical == [0, 0, 0, 0] }
        func equals(_ o: Field) -> Bool { canonical == o.canonical }
        func encode() -> Data { Scalar.bytes(canonical) }
    }

    /// A 256 bit number for the scalars.
    struct Scalar {
        var a: [UInt64] = [0, 0, 0, 0]

        /// The order of the prime order subgroup.
        static let L = Scalar(a: [0x5812_631a_5cf5_d3ed, 0x14de_f9de_a2f7_9cd6, 0, 0x1000_0000_0000_0000])

        /// A little endian number of any length, mod L.
        static func reduce(_ d: Data) -> Scalar {
            let bytes = [UInt8](d)
            var r = Scalar()
            for i in (0..<bytes.count * 8).reversed() {
                r = r.shiftedLeft(1)
                r.a[0] |= UInt64(bytes[i / 8] >> (i % 8) & 1)
                if !less(r.a, L.a) { _ = subtract(&r.a, L.a) }
            }
            return r
        }

        func bit(_ i: Int) -> Bool { a[i / 64] >> (i % 64) & 1 == 1 }

        func shiftedLeft(_ n: Int) -> Scalar {
            var r = a
            for i in (0..<4).reversed() { r[i] = a[i] << n | (i > 0 ? a[i - 1] >> (64 - n) : 0) }
            return Scalar(a: r)
        }

        func adding(_ o: Scalar) -> Scalar {
            var r = a
            _ = Self.add(&r, o.a)
            return Scalar(a: r)
        }

        // Limb arithmetic, shared with the field and with the RSA key format. Both arrays have the same length.

        static func add(_ r: inout [UInt64], _ b: [UInt64]) -> UInt64 {
            var carry: UInt64 = 0
            for i in r.indices {
                let (s1, o1) = r[i].addingReportingOverflow(b[i])
                let (s2, o2) = s1.addingReportingOverflow(carry)
                r[i] = s2
                carry = (o1 || o2) ? 1 : 0
            }
            return carry
        }

        static func subtract(_ r: inout [UInt64], _ b: [UInt64]) -> UInt64 {
            var borrow: UInt64 = 0
            for i in r.indices {
                let (s1, o1) = r[i].subtractingReportingOverflow(b[i])
                let (s2, o2) = s1.subtractingReportingOverflow(borrow)
                r[i] = s2
                borrow = (o1 || o2) ? 1 : 0
            }
            return borrow
        }

        static func less(_ x: [UInt64], _ y: [UInt64]) -> Bool {
            for i in x.indices.reversed() where x[i] != y[i] { return x[i] < y[i] }
            return false
        }

        /// Little endian bytes into `count` limbs.
        static func limbs(_ bytes: [UInt8], _ count: Int) -> [UInt64] {
            var out = [UInt64](repeating: 0, count: count)
            for (i, b) in bytes.prefix(count * 8).enumerated() { out[i / 8] |= UInt64(b) << (8 * (i % 8)) }
            return out
        }

        static func bytes(_ limbs: [UInt64]) -> Data {
            var out = Data(capacity: limbs.count * 8)
            for l in limbs { for i in 0..<8 { out.append(UInt8(truncatingIfNeeded: l >> (8 * i))) } }
            return out
        }
    }
}

extension Data {
    /// For the fixed points and the tests. The text must be hex.
    init(adbHex: String) {
        let c = Array(adbHex.utf8)
        self.init((0..<c.count / 2).map { UInt8(String(decoding: c[2 * $0..<2 * $0 + 2], as: UTF8.self), radix: 16)! })
    }
}
