package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.7 phone music: when the TV is told and what, and how its answers are read (Deck's docs/visor-link.md). A report goes
 * when something changed, and while a song plays once every 10 seconds for the position. Pure Java, not thread safe.
 */
final class MusicPlan {
    static final long BEAT_MS = 10_000L, SLOW_BEAT_MS = 30_000L, GAP_MS = 400L, JUMP_MS = 2_000L;
    static final int TEXT_MAX = 200, MAX_KEYS = 8, ANSWER_MAX = 2048;

    private final long session;
    private long seq;
    private int song;
    /** What the TV was last told, null when it believes there is nothing. */
    private MusicSnap told;
    private MusicSnap numbered;
    private long toldAt = Long.MIN_VALUE / 2;
    /** The TV's screen is off, or phone music is off there. */
    boolean slow;

    MusicPlan(long session) { this.session = session; }

    /** At most max characters, never half of a pair. */
    static String cap(String s, int max) {
        if (s == null) return "";
        if (s.length() <= max) return s;
        return s.substring(0, Character.isHighSurrogate(s.charAt(max - 1)) ? max - 1 : max);
    }

    long session() { return session; }

    /** The song number of the last report: a cover is sent for it. */
    int song() { return song; }

    /** Something a person would see changed. */
    private boolean changed(MusicSnap s, long now) {
        if (s == null || told == null) return s != told;
        return s.playing != told.playing || !s.sameSong(told) || Math.abs(s.position(now) - told.position(now)) > JUMP_MS;
    }

    /** Milliseconds until a report is due: 0 now, -1 not until something changes. */
    long due(MusicSnap s, long now) {
        if (s != null && !s.alive(now)) s = null;
        if (changed(s, now)) return Math.max(0, toldAt + GAP_MS - now);
        if (s == null || !s.playing) return -1;
        return Math.max(0, toldAt + (slow ? SLOW_BEAT_MS : BEAT_MS) - now);
    }

    /** The next report. */
    String body(MusicSnap s, long now) {
        if (s != null && !s.alive(now)) s = null;
        try {
            JSONObject o = new JSONObject().put("v", 1).put("s", session).put("n", ++seq).put("on", s != null);
            if (s == null) return o.toString();
            if (!s.sameSong(numbered)) {
                song++;
                numbered = s;
            }
            o.put("song", song).put("playing", s.playing).put("art", s.artStamp != 0)
                    .put("title", cap(s.title, TEXT_MAX)).put("artist", cap(s.artist, TEXT_MAX))
                    .put("album", cap(s.album, TEXT_MAX)).put("dur", Math.max(0, s.durMs)).put("pos", s.position(now));
            if (s.speed > 0 && !Float.isInfinite(s.speed)) o.put("speed", (double) s.speed);
            return o.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** PHONE MUSIC was switched off: the TV drops the song at once. */
    String off() {
        told = null;
        try {
            return new JSONObject().put("v", 1).put("s", session).put("n", ++seq).put("on", false).put("drop", true).toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The TV took the report made from s. */
    void sent(MusicSnap s, long now) {
        told = s != null && s.alive(now) ? s.copy() : null;
        toldAt = now;
    }

    /** True while the TV believes it shows a song. */
    boolean saidSomething() { return told != null; }

    // ------------------------------------------------------------------ the TV's answers

    static final class Key {
        final String a;
        final long v;
        Key(String a, long v) { this.a = a; this.v = v; }
    }

    static final class Answer {
        boolean ok, cover, off, idle;
        final List<Key> keys = new ArrayList<>();
    }

    /** Reads an answer as untrusted input. Unknown keys are left out, numbers are clamped. */
    static Answer answer(String body) {
        Answer a = new Answer();
        if (body == null || body.length() > ANSWER_MAX) return a;
        try {
            JSONObject o = new JSONObject(body);
            a.ok = Boolean.TRUE.equals(o.opt("ok"));
            a.cover = Boolean.TRUE.equals(o.opt("cover"));
            a.off = Boolean.TRUE.equals(o.opt("off"));
            a.idle = Boolean.TRUE.equals(o.opt("idle"));
            JSONArray k = o.optJSONArray("keys");
            for (int i = 0; k != null && i < k.length() && a.keys.size() < MAX_KEYS; i++) {
                JSONObject one = k.optJSONObject(i);
                if (one == null) continue;
                String name = String.valueOf(one.opt("a"));
                long v = one.opt("v") instanceof Number ? ((Number) one.opt("v")).longValue() : 0;
                if (name.equals("toggle") || name.equals("next") || name.equals("prev")) a.keys.add(new Key(name, 0));
                else if (name.equals("seek")) a.keys.add(new Key(name, Math.max(-60_000, Math.min(60_000, v))));
                else if (name.equals("volume")) a.keys.add(new Key(name, Math.max(-5, Math.min(5, v))));
            }
        } catch (JSONException | StackOverflowError e) {
            return new Answer();
        }
        return a;
    }
}
