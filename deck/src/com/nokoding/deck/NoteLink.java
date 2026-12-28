package com.nokoding.deck;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Random;

/**
 * 2.23 Visor Link, the small pure helpers of the LAN receiver: SHA-256 hex, constant time compare, the private
 * address test, the per sender rate limit, token and code making, and the pairing QR text. No Android types.
 */
final class NoteLink {
    private NoteLink() {}

    static final int BODY_MAX = 8192, RATE_PER_SECOND = 10, TOKEN_HEX = 64, CODE_DIGITS = 6;

    private static final char[] HEX = "0123456789abcdef".toCharArray();

    static String hex(byte[] b) {
        char[] c = new char[b.length * 2];
        for (int i = 0; i < b.length; i++) {
            c[i * 2] = HEX[(b[i] >> 4) & 15];
            c[i * 2 + 1] = HEX[b[i] & 15];
        }
        return new String(c);
    }

    /** Lowercase hex SHA-256 of the UTF-8 bytes. Never null (a missing algorithm cannot happen on Android or the JVM). */
    static String sha256Hex(String s) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest((s == null ? "" : s).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Compares two strings without stopping at the first difference. A different length is a difference. */
    static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        byte[] x = a.getBytes(StandardCharsets.UTF_8), y = b.getBytes(StandardCharsets.UTF_8);
        int d = x.length ^ y.length;
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) d |= (i < x.length ? x[i] : 0) ^ (i < y.length ? y[i] : 0);
        return d == 0;
    }

    static boolean isHex(String s, int len) {
        if (s == null || s.length() != len) return false;
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

    /** A token as the phone sends it: exactly 64 lowercase hex characters. */
    static boolean validToken(String t) { return isHex(t, TOKEN_HEX); }

    /** A pairing code as typed: exactly 6 digits. */
    static boolean validCode(String c) {
        if (c == null || c.length() != CODE_DIGITS) return false;
        for (int i = 0; i < c.length(); i++) if (c.charAt(i) < '0' || c.charAt(i) > '9') return false;
        return true;
    }

    /** 32 random bytes as 64 lowercase hex characters. The Random must be a SecureRandom outside tests. */
    static String newToken(Random r) {
        byte[] b = new byte[32];
        r.nextBytes(b);
        return hex(b);
    }

    /** Six digits, zero padded. */
    static String newCode(Random r) {
        int v = r.nextInt(1000000);
        return String.format(java.util.Locale.ROOT, "%06d", v);
    }

    /** A short device id: 8 hex characters. */
    static String newId(Random r) {
        byte[] b = new byte[4];
        r.nextBytes(b);
        return hex(b);
    }

    /**
     * True for a sender that is on a private network: IPv4 10/8, 172.16/12, 192.168/16 and link local 169.254/16,
     * IPv6 unique local fc00::/7 and link local fe80::/10. Loopback and public addresses are not. 16 bytes that
     * hold an IPv4 mapped address (::ffff:a.b.c.d) are tested as that IPv4 address.
     */
    static boolean privateAddress(byte[] a) {
        if (a == null) return false;
        if (a.length == 16) {
            boolean mapped = true;
            for (int i = 0; i < 10; i++) if (a[i] != 0) mapped = false;
            if (mapped && (a[10] & 255) == 255 && (a[11] & 255) == 255) return privateAddress(new byte[]{a[12], a[13], a[14], a[15]});
            int b0 = a[0] & 255, b1 = a[1] & 255;
            return (b0 & 0xFE) == 0xFC || (b0 == 0xFE && (b1 & 0xC0) == 0x80);
        }
        if (a.length != 4) return false;
        int o0 = a[0] & 255, o1 = a[1] & 255;
        if (o0 == 10) return true;
        if (o0 == 172 && o1 >= 16 && o1 <= 31) return true;
        if (o0 == 192 && o1 == 168) return true;
        return o0 == 169 && o1 == 254;
    }

    /** Sliding window limit: at most RATE_PER_SECOND requests a second per sender. */
    static final class RateLimit {
        private static final int MAX_SENDERS = 64;
        private final HashMap<String, long[]> seen = new HashMap<>();

        boolean allow(String sender, long nowMs) {
            if (sender == null) return false;
            if (seen.size() > MAX_SENDERS) {
                // forget senders that were quiet for a second
                seen.values().removeIf(w -> nowMs - w[RATE_PER_SECOND] > 1000);
                if (seen.size() > MAX_SENDERS) seen.clear();
            }
            long[] w = seen.get(sender);
            if (w == null) {
                w = new long[RATE_PER_SECOND + 1];   // [0..9] times, [10] last seen
                java.util.Arrays.fill(w, Long.MIN_VALUE / 2);
                seen.put(sender, w);
            }
            w[RATE_PER_SECOND] = nowMs;
            int oldest = 0;
            for (int i = 1; i < RATE_PER_SECOND; i++) if (w[i] < w[oldest]) oldest = i;
            if (nowMs - w[oldest] < 1000) return false;
            w[oldest] = nowMs;
            return true;
        }
    }

    /** Percent encodes text for the QR link: letters, digits and - . _ ~ stay, every other byte of the UTF-8 becomes %XX. */
    static String pct(String s) {
        StringBuilder b = new StringBuilder();
        for (byte x : (s == null ? "" : s).getBytes(StandardCharsets.UTF_8)) {
            int c = x & 255;
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_' || c == '~') b.append((char) c);
            else b.append('%').append(Character.toUpperCase(HEX[c >> 4])).append(Character.toUpperCase(HEX[c & 15]));
        }
        return b.toString();
    }

    /** The text inside the pairing QR code: visorlink://pair?h=ADDRESS&p=PORT&c=CODE&n=NAME */
    static String qrPayload(String host, int port, String code, String name) {
        return "visorlink://pair?h=" + pct(host) + "&p=" + port + "&c=" + pct(code) + "&n=" + pct(name);
    }
}
