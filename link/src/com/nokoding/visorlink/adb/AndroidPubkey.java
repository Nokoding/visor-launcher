package com.nokoding.visorlink.adb;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;

/**
 * An RSA public key in the binary format adb uses (AOSP libcrypto_utils android_pubkey.cpp): 2048 bit only.
 * Layout, little endian: word count (64), n0inv = -1/n mod 2^32, the modulus (256 bytes), rr = (2^2048)^2 mod n
 * (256 bytes), the exponent (4 bytes). 524 bytes in all. Also the AUTH signature padding for old style adb
 * over TCP. Pure Java.
 */
final class AndroidPubkey {
    static final int MODULUS_BYTES = 256;
    static final int ENCODED_SIZE = 4 + 4 + MODULUS_BYTES + MODULUS_BYTES + 4;

    private AndroidPubkey() {}

    static byte[] encode(RSAPublicKey key) {
        BigInteger n = key.getModulus();
        if (n.bitLength() != MODULUS_BYTES * 8) throw new IllegalArgumentException("adb needs a 2048 bit key");
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = r32.subtract(n.mod(r32).modInverse(r32));
        BigInteger rr = BigInteger.ONE.shiftLeft(MODULUS_BYTES * 8).modPow(BigInteger.valueOf(2), n);
        ByteBuffer b = ByteBuffer.allocate(ENCODED_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(MODULUS_BYTES / 4);
        b.putInt(n0inv.intValue());
        b.put(Spake2.toLe(n, MODULUS_BYTES));
        b.put(Spake2.toLe(rr, MODULUS_BYTES));
        b.putInt(key.getPublicExponent().intValue());
        return b.array();
    }

    /** What adb sends in a PeerInfo or an AUTH_RSAPUBLICKEY packet: base64 of the key, a space, a name, a NUL. */
    static byte[] encodeWithName(RSAPublicKey key, String name) {
        String safe = name == null || name.isEmpty() ? "visorlink" : name.replace('\u0000', ' ');
        String line = Base64.getEncoder().encodeToString(encode(key)) + " " + safe;
        byte[] text = line.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[text.length + 1];
        System.arraycopy(text, 0, out, 0, text.length);
        return out;
    }

    /** The modulus bytes of an encoded key, for tests. */
    static BigInteger modulusOf(byte[] encoded) {
        byte[] mod = new byte[MODULUS_BYTES];
        System.arraycopy(encoded, 8, mod, 0, MODULUS_BYTES);
        return Spake2.fromLe(mod);
    }

    // PKCS#1 v1.5 padding for a SHA-1 digest, without the digest itself. adb signs the 20 byte AUTH token as if it
    // were a SHA-1 hash, so the raw RSA operation runs over this padding plus the token.
    private static final byte[] SHA1_PREFIX = {
        0x00, 0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    /** The 256 byte block to run through a raw RSA private key operation, for a 20 byte AUTH token. */
    static byte[] authBlock(byte[] token) {
        if (token == null || token.length != 20) throw new IllegalArgumentException("AUTH token is 20 bytes");
        byte[] block = new byte[MODULUS_BYTES];
        block[0] = 0x00;
        block[1] = 0x01;
        int padEnd = MODULUS_BYTES - SHA1_PREFIX.length - token.length;
        for (int i = 2; i < padEnd; i++) block[i] = (byte) 0xff;
        System.arraycopy(SHA1_PREFIX, 0, block, padEnd, SHA1_PREFIX.length);
        System.arraycopy(token, 0, block, MODULUS_BYTES - token.length, token.length);
        return block;
    }
}
