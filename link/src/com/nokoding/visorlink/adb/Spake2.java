package com.nokoding.visorlink.adb;

import java.math.BigInteger;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * SPAKE2 over edwards25519, written to give the same bytes as BoringSSL's spake25519.cc, which is what
 * Android's adbd uses for Wireless debugging pairing. Written from that algorithm (Apache-2.0) with
 * BigInteger arithmetic and no other library. Pure Java, no Android classes.
 *
 * Steps: generateMessage(password) gives the 32 byte message to send, processMessage(theirs) gives the 64 byte
 * shared key (or null when the peer's point is not valid). Alice is the pairing client (this app),
 * Bob is adbd.
 *
 * Not constant time (BigInteger). That matters for a server that answers many guesses. Here a human types one
 * code on a home network and adbd closes after a wrong try, so it is accepted. Not audited.
 */
public final class Spake2 {
    public enum Role { ALICE, BOB }

    static final BigInteger P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
    /** Order of the prime order subgroup. */
    static final BigInteger L = BigInteger.ONE.shiftLeft(252).add(new BigInteger("27742317777372353535851937790883648493"));
    static final BigInteger D = BigInteger.valueOf(-121665).multiply(BigInteger.valueOf(121666).modInverse(P)).mod(P);
    private static final BigInteger D2 = D.shiftLeft(1).mod(P);
    private static final BigInteger SQRT_M1 = BigInteger.valueOf(2).modPow(P.subtract(BigInteger.ONE).shiftRight(2), P);
    private static final BigInteger EIGHT = BigInteger.valueOf(8);

    /** The two fixed points, as BoringSSL's comments give them. */
    static final String M_HEX = "5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e";
    static final String N_HEX = "10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778";

    /** A point in extended coordinates (X:Y:Z:T), x = X/Z, y = Y/Z, T = XY/Z. */
    static final class Point {
        final BigInteger x, y, z, t;
        Point(BigInteger x, BigInteger y, BigInteger z, BigInteger t) { this.x = x; this.y = y; this.z = z; this.t = t; }

        static Point affine(BigInteger x, BigInteger y) {
            return new Point(x, y, BigInteger.ONE, x.multiply(y).mod(P));
        }

        static final Point ZERO = new Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO);

        /** Unified addition for a = -1 twisted Edwards curves (add-2008-hwcd-3), complete for this curve. */
        Point add(Point q) {
            BigInteger a = y.subtract(x).multiply(q.y.subtract(q.x)).mod(P);
            BigInteger b = y.add(x).multiply(q.y.add(q.x)).mod(P);
            BigInteger c = t.multiply(D2).mod(P).multiply(q.t).mod(P);
            BigInteger dd = z.shiftLeft(1).multiply(q.z).mod(P);
            BigInteger e = b.subtract(a);
            BigInteger f = dd.subtract(c);
            BigInteger g = dd.add(c);
            BigInteger h = b.add(a);
            return new Point(e.multiply(f).mod(P), g.multiply(h).mod(P), f.multiply(g).mod(P), e.multiply(h).mod(P));
        }

        Point negate() {
            return new Point(x.negate().mod(P), y, z, t.negate().mod(P));
        }

        Point multiply(BigInteger k) {
            Point r = ZERO;
            for (int i = k.bitLength() - 1; i >= 0; i--) {
                r = r.add(r);
                if (k.testBit(i)) r = r.add(this);
            }
            return r;
        }

        byte[] encode() {
            BigInteger zi = z.modInverse(P);
            BigInteger ax = x.multiply(zi).mod(P);
            BigInteger ay = y.multiply(zi).mod(P);
            byte[] out = toLe(ay, 32);
            if (ax.testBit(0)) out[31] |= (byte) 0x80;
            return out;
        }

        boolean isZero() {
            return x.mod(P).signum() == 0 && y.subtract(z).mod(P).signum() == 0;
        }
    }

    static final Point BASE;
    static final Point M;
    static final Point N;

    static {
        BigInteger by = BigInteger.valueOf(4).multiply(BigInteger.valueOf(5).modInverse(P)).mod(P);
        BASE = decode(toLe(by, 32)); // sign bit 0 gives the base point with even x
        M = decode(fromHex(M_HEX));
        N = decode(fromHex(N_HEX));
        if (BASE == null || M == null || N == null) throw new IllegalStateException("curve constants");
    }

    /** Decodes a 32 byte point, or returns null when it is not on the curve. */
    static Point decode(byte[] enc) {
        if (enc == null || enc.length != 32) return null;
        boolean sign = (enc[31] & 0x80) != 0;
        byte[] yb = enc.clone();
        yb[31] &= 0x7f;
        BigInteger y = fromLe(yb).mod(P);
        BigInteger y2 = y.multiply(y).mod(P);
        BigInteger u = y2.subtract(BigInteger.ONE).mod(P);
        BigInteger v = D.multiply(y2).add(BigInteger.ONE).mod(P);
        // x = u v^3 (u v^7)^((p-5)/8)
        BigInteger v3 = v.multiply(v).mod(P).multiply(v).mod(P);
        BigInteger v7 = v3.multiply(v3).mod(P).multiply(v).mod(P);
        BigInteger x = u.multiply(v3).mod(P).multiply(u.multiply(v7).mod(P).modPow(P.subtract(BigInteger.valueOf(5)).shiftRight(3), P)).mod(P);
        BigInteger vx2 = v.multiply(x).mod(P).multiply(x).mod(P);
        if (vx2.compareTo(u) != 0) {
            if (vx2.compareTo(u.negate().mod(P)) != 0) return null;
            x = x.multiply(SQRT_M1).mod(P);
        }
        if (x.testBit(0) != sign) x = x.negate().mod(P);
        return Point.affine(x, y);
    }

    private final Role role;
    private final byte[] myName;
    private final byte[] theirName;
    private BigInteger privateKey;
    private BigInteger passwordScalar;
    private byte[] passwordHash;
    private byte[] myMsg;
    private int state; // 0 new, 1 message made, 2 key made

    public Spake2(Role role, byte[] myName, byte[] theirName) {
        this.role = role;
        this.myName = myName.clone();
        this.theirName = theirName.clone();
    }

    /** The 32 byte message to send to the peer. Uses fresh random bytes. */
    public byte[] generateMessage(byte[] password) {
        byte[] rnd = new byte[64];
        new SecureRandom().nextBytes(rnd);
        return generateMessage(password, rnd);
    }

    /** Same with the 64 random bytes given, for test vectors. */
    byte[] generateMessage(byte[] password, byte[] random64) {
        if (state != 0) throw new IllegalStateException("message already made");
        if (random64.length != 64) throw new IllegalArgumentException("need 64 random bytes");
        // private key: random reduced mod l, times the cofactor 8
        privateKey = fromLe(random64).mod(L).multiply(EIGHT);
        Point pub = BASE.multiply(privateKey);
        passwordHash = sha512(password);
        BigInteger w = fromLe(passwordHash).mod(L);
        // The password scalar fix BoringSSL added: make it a multiple of 8 by adding l, 2l, 4l when the low bits are set.
        BigInteger ord = L;
        for (int bit = 0; bit < 3; bit++) {
            if (w.testBit(bit)) w = w.add(ord);
            ord = ord.shiftLeft(1);
        }
        passwordScalar = w;
        Point mask = (role == Role.ALICE ? M : N).multiply(passwordScalar);
        myMsg = pub.add(mask).encode();
        state = 1;
        return myMsg.clone();
    }

    /** The 64 byte shared key, or null when the peer's message is not a valid point. */
    public byte[] processMessage(byte[] theirMsg) {
        if (state != 1) throw new IllegalStateException("make the message first");
        if (theirMsg == null || theirMsg.length != 32) return null;
        Point q = decode(theirMsg);
        if (q == null) return null;
        Point peersMask = (role == Role.ALICE ? N : M).multiply(passwordScalar);
        Point unmasked = q.add(peersMask.negate());
        byte[] dh = unmasked.multiply(privateKey).encode();
        MessageDigest sha = sha512Digest();
        if (role == Role.ALICE) {
            update(sha, myName);
            update(sha, theirName);
            update(sha, myMsg);
            update(sha, theirMsg);
        } else {
            update(sha, theirName);
            update(sha, myName);
            update(sha, theirMsg);
            update(sha, myMsg);
        }
        update(sha, dh);
        update(sha, passwordHash);
        state = 2;
        return sha.digest();
    }

    /** Wipes what it can. */
    public void destroy() {
        if (passwordHash != null) Arrays.fill(passwordHash, (byte) 0);
        privateKey = null;
        passwordScalar = null;
    }

    private static void update(MessageDigest sha, byte[] data) {
        long len = data.length;
        byte[] le = new byte[8];
        for (int i = 0; i < 8; i++) { le[i] = (byte) len; len >>>= 8; }
        sha.update(le);
        sha.update(data);
    }

    private static MessageDigest sha512Digest() {
        try {
            return MessageDigest.getInstance("SHA-512");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] sha512(byte[] in) {
        return sha512Digest().digest(in);
    }

    static BigInteger fromLe(byte[] b) {
        byte[] be = new byte[b.length];
        for (int i = 0; i < b.length; i++) be[i] = b[b.length - 1 - i];
        return new BigInteger(1, be);
    }

    static byte[] toLe(BigInteger v, int len) {
        byte[] be = v.toByteArray();
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int src = be.length - 1 - i;
            out[i] = src >= 0 ? be[src] : 0;
        }
        return out;
    }

    static byte[] fromHex(String h) {
        byte[] out = new byte[h.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return out;
    }
}
