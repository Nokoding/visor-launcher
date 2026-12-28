package com.nokoding.deck;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads what a sender says about its music (DMAP tags and RTP progress) and the TXT records the native side
 * builds. Everything here comes from the network or from native code, so every length is checked. No Android imports.
 */
final class AirMeta {
    String title = "", artist = "", album = "";

    static final int AUDIO_RATE = 44100;
    private static final int TEXT_MAX = 200;

    boolean isEmpty() {
        return title.isEmpty() && artist.isEmpty() && album.isEmpty();
    }

    /** A DMAP block: 4 letters, a 4 byte big endian length, the value; "mlit" holds more of the same. */
    static AirMeta parse(byte[] dmap) {
        AirMeta m = new AirMeta();
        if (dmap != null) m.read(dmap, 0, dmap.length, 0);
        return m;
    }

    private void read(byte[] d, int at, int end, int depth) {
        while (at >= 0 && end - at >= 8) {
            String tag = new String(d, at, 4, StandardCharsets.ISO_8859_1);
            int len = ((d[at + 4] & 255) << 24) | ((d[at + 5] & 255) << 16) | ((d[at + 6] & 255) << 8) | (d[at + 7] & 255);
            int from = at + 8;
            if (len < 0 || len > end - from) return;
            if (tag.equals("mlit")) {
                if (depth < 3) read(d, from, from + len, depth + 1);
            } else if (tag.equals("minm")) {
                title = text(d, from, len);
            } else if (tag.equals("asar")) {
                artist = text(d, from, len);
            } else if (tag.equals("asal")) {
                album = text(d, from, len);
            }
            at = from + len;
        }
    }

    private static String text(byte[] d, int from, int len) {
        String s = new String(d, from, Math.min(len, TEXT_MAX * 4), StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length() && out.length() < TEXT_MAX; i++) {
            char c = s.charAt(i);
            out.append(Character.isISOControl(c) ? ' ' : c);
        }
        return out.toString().trim();
    }

    /** Seconds between two RTP times. They are 32 bit counters that wrap. */
    static int seconds(long from, long to) {
        long ticks = (to - from) & 0xFFFFFFFFL;
        if (ticks > 0x7FFFFFFFL) return 0; // to is before from
        return (int) (ticks / AUDIO_RATE);
    }

    /** "3:07", or "1:02:09" from an hour up. */
    static String clock(int seconds) {
        int s = Math.max(0, seconds);
        String tail = two(s % 60);
        if (s < 3600) return (s / 60) + ":" + tail;
        return (s / 3600) + ":" + two(s / 60 % 60) + ":" + tail;
    }

    private static String two(int n) {
        return n < 10 ? "0" + n : Integer.toString(n);
    }

    /** A DNS TXT record (a length byte, then "key=value") as a map, in order. */
    static Map<String, String> txt(byte[] record) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (record == null) return out;
        int at = 0;
        while (at < record.length) {
            int len = record[at++] & 255;
            if (len > record.length - at) break;
            String entry = new String(record, at, len, StandardCharsets.UTF_8);
            at += len;
            int eq = entry.indexOf('=');
            if (eq > 0) out.put(entry.substring(0, eq), entry.substring(eq + 1));
        }
        return out;
    }
}
