package com.nokoding.deck;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/**
 * 2.53: a phone's ADB public key as adb writes it (AOSP android_pubkey, 524 bytes, base64). Pure Java. Nothing here is
 * secret. A blob is only taken when it is exactly what that key encodes to, so no byte of it can be picked freely to
 * make another key show the same check code.
 */
final class TvAdbKey {
    static final int WORDS = 64, MODULUS = 256, SIZE = 4 + 4 + MODULUS + MODULUS + 4;

    final RSAPublicKey key;
    /** Android's own fingerprint of a paired key: MD5 of the blob, upper hex with colons (AdbDebuggingManager). */
    final String fingerprint;
    /** What the TV card and the phone both show: the first 12 hex of SHA-256 of the blob, in three groups. */
    final String code;

    private TvAdbKey(RSAPublicKey key, String fingerprint, String code) {
        this.key = key;
        this.fingerprint = fingerprint;
        this.code = code;
    }

    /** Null for anything that is not a 2048 bit adb public key. Takes "base64" or "base64 name". */
    static TvAdbKey parse(String text) {
        if (text == null || text.length() > 1200) return null;
        int sp = text.indexOf(' ');
        String b64 = sp < 0 ? text : text.substring(0, sp);
        byte[] blob;
        try {
            blob = Base64.getDecoder().decode(b64);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (blob.length != SIZE) return null;
        ByteBuffer b = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN);
        if (b.getInt(0) != WORDS) return null;
        BigInteger n = fromLe(blob, 8);
        int e = b.getInt(SIZE - 4);
        if (n.bitLength() != MODULUS * 8 || !n.testBit(0) || (e != 65537 && e != 3)) return null;
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        if (b.getInt(4) != r32.subtract(n.mod(r32).modInverse(r32)).intValue()) return null;
        BigInteger rr = BigInteger.ONE.shiftLeft(MODULUS * 8).modPow(BigInteger.valueOf(2), n);
        if (!rr.equals(fromLe(blob, 8 + MODULUS))) return null;
        try {
            RSAPublicKey k = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, BigInteger.valueOf(e)));
            return new TvAdbKey(k, hex(MessageDigest.getInstance("MD5").digest(blob), ":", 16, 1),
                    hex(MessageDigest.getInstance("SHA-256").digest(blob), " ", 6, 2));
        } catch (GeneralSecurityException ex) {
            return null;
        }
    }

    /** RSA OAEP with SHA-256 (also for MGF1). Only the holder of the phone's private key can read the result. */
    byte[] encrypt(byte[] secret) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        c.init(Cipher.ENCRYPT_MODE, key, new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        return c.doFinal(secret);
    }

    private static BigInteger fromLe(byte[] a, int off) {
        byte[] be = new byte[MODULUS];
        for (int i = 0; i < MODULUS; i++) be[i] = a[off + MODULUS - 1 - i];
        return new BigInteger(1, be);
    }

    /** The first count bytes as upper hex, with sep after every group bytes. */
    private static String hex(byte[] d, String sep, int count, int group) {
        String digits = "0123456789ABCDEF";
        StringBuilder s = new StringBuilder();
        byte[] a = Arrays.copyOf(d, count);
        for (int i = 0; i < a.length; i++) {
            if (i > 0 && i % group == 0) s.append(sep);
            s.append(digits.charAt((a[i] >> 4) & 15)).append(digits.charAt(a[i] & 15));
        }
        return s.toString();
    }
}
