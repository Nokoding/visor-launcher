package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.util.Locale;

/**
 * A very small mDNS answerer for one name. The beacon tells Windows the TV's host name, and Android's own mDNS
 * does not answer for a name an app chooses, so Deck answers "NAME.local" itself with the TV's address.
 * No Android imports.
 */
final class MiceDns {
    private MiceDns() {
    }

    /**
     * The reply to a query that asks for host.local, or null. legacy is a query from a port other than 5353, which
     * is answered like plain DNS: same id and the question repeated.
     */
    static byte[] answer(byte[] q, int len, String host, byte[] ipv4, boolean legacy) {
        if (len < 12 || (q[2] & 0x80) != 0 || ipv4 == null || ipv4.length != 4) return null;
        int questions = u16(q, 4), at = 12;
        String want = (host + ".local").toLowerCase(Locale.ROOT);
        boolean asked = false;
        for (int i = 0; i < questions && i < 32; i++) {
            StringBuilder name = new StringBuilder();
            int next = name(q, len, at, name);
            if (next < 0 || next + 4 > len) return null;
            int type = u16(q, next);
            if ((type == 1 || type == 255) && name.toString().toLowerCase(Locale.ROOT).equals(want)) asked = true;
            at = next + 4;
        }
        if (!asked) return null;
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        put16(o, legacy ? u16(q, 0) : 0);
        put16(o, 0x8400);
        put16(o, legacy ? 1 : 0);
        put16(o, 1);
        put16(o, 0);
        put16(o, 0);
        if (legacy) {
            labels(o, want);
            put16(o, 1);
            put16(o, 1);
        }
        labels(o, want);
        put16(o, 1);
        put16(o, legacy ? 1 : 0x8001);
        put16(o, 0);
        put16(o, legacy ? 10 : 120);
        put16(o, 4);
        o.write(ipv4, 0, 4);
        return o.toByteArray();
    }

    /** Reads a possibly compressed name. Returns the offset after it, or -1. */
    private static int name(byte[] q, int len, int at, StringBuilder out) {
        int after = -1;
        for (int hops = 0; hops < 32; hops++) {
            if (at >= len) return -1;
            int n = q[at] & 255;
            if (n == 0) return after >= 0 ? after : at + 1;
            if ((n & 0xC0) == 0xC0) {
                if (at + 1 >= len) return -1;
                if (after < 0) after = at + 2;
                at = ((n & 0x3F) << 8) | (q[at + 1] & 255);
                continue;
            }
            if (n > 63 || at + 1 + n > len || out.length() > 255) return -1;
            if (out.length() > 0) out.append('.');
            for (int i = 0; i < n; i++) out.append((char) (q[at + 1 + i] & 255));
            at += 1 + n;
        }
        return -1;
    }

    private static void labels(ByteArrayOutputStream o, String name) {
        for (String l : name.split("\\.")) {
            o.write(l.length());
            for (int i = 0; i < l.length(); i++) o.write(l.charAt(i));
        }
        o.write(0);
    }

    private static int u16(byte[] b, int at) {
        return ((b[at] & 255) << 8) | (b[at + 1] & 255);
    }

    private static void put16(ByteArrayOutputStream o, int v) {
        o.write(v >> 8);
        o.write(v);
    }
}
