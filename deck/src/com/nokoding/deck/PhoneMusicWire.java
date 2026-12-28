package com.nokoding.deck;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * 2.54: what Visor Link says about the music on the phone, read as untrusted input: every number is clamped, every text is
 * cut and stripped of control characters, anything else is refused. Pure Java. Nothing here logs.
 */
final class PhoneMusicWire {
    private PhoneMusicWire() {}

    static final int BODY_MAX = 4096, TEXT_MAX = 200, COVER_MAX = 256 * 1024, COVER_EDGE = 640;
    static final long TIME_MAX = 24 * 3600_000L;

    static final class State {
        long session, seq, posMs, durMs;
        int song;
        boolean on, drop, playing, art;
        float speed = 1f;
        String title = "", artist = "", album = "";
    }

    /** Null when the body is not a music state. */
    static State parse(String body) {
        if (body == null || body.length() > BODY_MAX) return null;
        try {
            JSONObject o = new JSONObject(body);
            if (o.optInt("v", 0) != 1) return null;
            State s = new State();
            s.session = number(o, "s", -1);
            s.seq = number(o, "n", -1);
            if (s.session <= 0 || s.seq < 0 || !(o.opt("on") instanceof Boolean)) return null;
            s.on = o.getBoolean("on");
            s.drop = !s.on && flag(o, "drop");
            if (!s.on) return s;
            long song = number(o, "song", -1);
            if (song < 0 || song > Integer.MAX_VALUE || !(o.opt("playing") instanceof Boolean)) return null;
            s.song = (int) song;
            s.playing = o.getBoolean("playing");
            s.art = flag(o, "art");
            s.title = text(o, "title");
            s.artist = text(o, "artist");
            s.album = text(o, "album");
            s.durMs = clamp(number(o, "dur", 0), 0, TIME_MAX);
            s.posMs = clamp(number(o, "pos", 0), 0, s.durMs > 0 ? s.durMs : TIME_MAX);
            double v = o.opt("speed") instanceof Number ? o.getDouble("speed") : 1;
            s.speed = v >= 0.25 && v <= 4 ? (float) v : 1f;
            return s;
        } catch (JSONException e) {
            return null;
        } catch (StackOverflowError deep) {
            return null;
        }
    }

    private static long clamp(long v, long lo, long hi) { return v < lo ? lo : v > hi ? hi : v; }

    private static boolean flag(JSONObject o, String k) { return Boolean.TRUE.equals(o.opt(k)); }

    private static long number(JSONObject o, String k, long dflt) {
        Object v = o.opt(k);
        return v instanceof Number ? ((Number) v).longValue() : dflt;
    }

    private static String text(JSONObject o, String k) {
        Object v = o.opt(k);
        if (!(v instanceof String)) return "";
        String s = (String) v;
        StringBuilder b = new StringBuilder(Math.min(s.length(), TEXT_MAX));
        for (int i = 0; i < s.length() && b.length() < TEXT_MAX; i++) {
            char c = s.charAt(i);
            // no control characters and no direction overrides
            if (c < 32 || c == 127 || c >= 0x202A && c <= 0x202E || c >= 0x2066 && c <= 0x2069) c = ' ';
            if (Character.isHighSurrogate(c) && b.length() == TEXT_MAX - 1) break;
            b.append(c);
        }
        return b.toString().trim();
    }

    /** A JPEG or a PNG by its first bytes. */
    static boolean picture(byte[] b) {
        if (b == null || b.length < 8) return false;
        boolean jpeg = (b[0] & 255) == 0xFF && (b[1] & 255) == 0xD8 && (b[2] & 255) == 0xFF;
        boolean png = (b[0] & 255) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
        return jpeg || png;
    }
}
