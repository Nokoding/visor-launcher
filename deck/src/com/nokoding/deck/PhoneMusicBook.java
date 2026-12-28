package com.nokoding.deck;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

/**
 * 2.54: what Deck knows about music on the paired phones: which report is newer, which phone is shown (the one that started
 * last), when a silent phone counts as gone, the one cover and the keys that wait to be fetched. Pure Java, not thread safe
 * (PhoneMusicServe holds one lock around it). Times are any steady clock in milliseconds.
 */
final class PhoneMusicBook {
    /** A playing phone that says nothing for this long is gone. It reports every 10 seconds, 30 while the TV is off. */
    static final long LOST_MS = 45_000L;
    /** A key nobody fetched in this time is dropped, so an old "next" never fires later. */
    static final long KEY_TTL_MS = 4_000L;
    static final int MAX_PHONES = 4, MAX_KEYS = 8;

    static final int KEY_TOGGLE = 0, KEY_PREV = 1, KEY_NEXT = 2, KEY_SEEK = 3, KEY_VOLUME = 4;
    private static final String[] KEY_NAMES = {"toggle", "prev", "next", "seek", "volume"};

    static final class Phone {
        final String id;
        String name = "";
        long session, seq, posMs, durMs, at, seenAt;
        int song, badSong = -1;
        boolean playing, art;
        float speed = 1f;
        String title = "", artist = "", album = "";
        private final ArrayList<long[]> keys = new ArrayList<>();
        Phone(String id) { this.id = id; }
    }

    private final Map<String, Phone> phones = new HashMap<>();
    private MusicPick pick = new MusicPick();
    private String coverOwner = "";
    private long coverSession;
    private int coverSong;
    private byte[] cover;

    /** One report. @return false when it is older than what Deck has, or there is no room */
    boolean update(String id, String name, PhoneMusicWire.State s, long now) {
        Phone p = phones.get(id);
        if (p != null) {
            if (s.session == p.session && s.seq <= p.seq) return false;
            // an earlier start of the phone app, unless the phone has been quiet (its clock was moved back)
            if (s.session < p.session && now - p.seenAt < LOST_MS) return false;
        }
        if (!s.on && s.drop) {
            remove(id);
            return true;
        }
        if (p == null) {
            if (!s.on) return true;
            if (phones.size() >= MAX_PHONES) prune(now);
            if (phones.size() >= MAX_PHONES) return false;
            p = new Phone(id);
            phones.put(id, p);
        }
        p.name = name == null ? "" : name;
        p.session = s.session;
        p.seq = s.seq;
        p.seenAt = now;
        if (!s.on) {
            freeze(p, now);
            pick.gone(id, now);
            return true;
        }
        p.song = s.song;
        p.title = s.title;
        p.artist = s.artist;
        p.album = s.album;
        p.posMs = s.posMs;
        p.durMs = s.durMs;
        p.speed = s.speed;
        p.playing = s.playing;
        p.art = s.art;
        p.at = now;
        // the phone only reports a paused song that was paused a moment ago
        pick.update(id, MusicPick.SRC_PHONE, s.playing, now, now);
        return true;
    }

    /** The phone asked for keys: it is still there. */
    void seen(String id, long now) {
        Phone p = phones.get(id);
        if (p != null) p.seenAt = now;
    }

    private static void freeze(Phone p, long until) {
        if (p.playing) {
            long pos = p.posMs + (long) (Math.max(0, until - p.at) * p.speed);
            p.posMs = p.durMs > 0 ? Math.min(p.durMs, pos) : pos;
            p.at = until;
        }
        p.playing = false;
    }

    /** Phones that stopped talking stop playing. @return true when something changed */
    boolean expire(long now) {
        boolean changed = false;
        for (Phone p : phones.values()) {
            if (!p.playing || now - p.seenAt <= LOST_MS) continue;
            freeze(p, p.seenAt);
            pick.gone(p.id, now);
            changed = true;
        }
        int before = phones.size();
        prune(now);
        return changed || before != phones.size();
    }

    private void prune(long now) {
        pick.prune(now);
        for (String id : new ArrayList<>(phones.keySet())) {
            Phone p = phones.get(id);
            boolean old = !p.playing && now - p.at >= MusicPick.KEEP_MS && now - p.seenAt >= MusicPick.KEEP_MS;
            if (pick.get(id) == null || old) remove(id);
        }
    }

    void remove(String id) {
        phones.remove(id);
        MusicPick next = new MusicPick();
        // MusicPick has no way to take one out at once, so it is built again from what is left
        for (Phone p : phones.values()) {
            MusicPick.Entry e = pick.get(p.id);
            if (e != null) next.copy(e);
        }
        pick = next;
        if (id.equals(coverOwner)) { coverOwner = ""; cover = null; }
    }

    void clear() {
        phones.clear();
        pick = new MusicPick();
        coverOwner = "";
        cover = null;
    }

    boolean playingAny() {
        for (Phone p : phones.values()) if (p.playing) return true;
        return false;
    }

    ArrayList<String> ids() { return new ArrayList<>(phones.keySet()); }

    Phone get(String id) { return phones.get(id); }

    int size() { return phones.size(); }

    /** The phone Deck shows: of the playing ones the one that started last, else the one paused last. Null: none. */
    Phone winner(long now) {
        MusicPick.Entry e = pick.pick(now);
        return e == null ? null : phones.get(e.id);
    }

    // ------------------------------------------------------------------ the one cover

    boolean wantsCover(String id, long now) {
        Phone p = winner(now);
        return p != null && p.id.equals(id) && p.art && p.badSong != p.song && !covers(p);
    }

    private boolean covers(Phone p) { return cover != null && p.id.equals(coverOwner) && p.session == coverSession && p.song == coverSong; }

    /** Keeps the cover when it is for the song that is shown. */
    boolean cover(String id, long session, int song, byte[] b, long now) {
        Phone p = winner(now);
        if (p == null || !p.id.equals(id) || p.session != session || p.song != song || b == null) return false;
        coverOwner = id;
        coverSession = session;
        coverSong = song;
        cover = b;
        return true;
    }

    /** The cover of this song could not be used: it is not asked for again. */
    void badCover(String id, int song) {
        Phone p = phones.get(id);
        if (p != null) p.badSong = song;
    }

    byte[] coverOf(Phone p) { return p != null && covers(p) ? cover : null; }

    /** Changes with the phone and the song, never 0. */
    static int stamp(Phone p) {
        int v = (p.id + '/' + p.session + '/' + p.song).hashCode();
        return v == 0 ? 1 : v;
    }

    // ------------------------------------------------------------------ keys

    /** A key for one phone. Volume and seek steps that wait are added up. */
    void press(String id, int key, long value, long now) {
        Phone p = phones.get(id);
        if (p == null || key < 0 || key >= KEY_NAMES.length) return;
        expireKeys(p, now);
        if (!p.keys.isEmpty()) {
            long[] last = p.keys.get(p.keys.size() - 1);
            if (last[0] == key && (key == KEY_VOLUME || key == KEY_SEEK)) {
                long limit = key == KEY_VOLUME ? 10 : 60_000;
                last[1] = Math.max(-limit, Math.min(limit, last[1] + value));
                last[2] = now;
                return;
            }
        }
        if (p.keys.size() < MAX_KEYS) p.keys.add(new long[]{key, value, now});
    }

    private static void expireKeys(Phone p, long now) {
        for (int i = p.keys.size() - 1; i >= 0; i--) if (now - p.keys.get(i)[2] > KEY_TTL_MS) p.keys.remove(i);
    }

    boolean hasKeys(String id, long now) {
        Phone p = phones.get(id);
        if (p == null) return false;
        expireKeys(p, now);
        return !p.keys.isEmpty();
    }

    /** The waiting keys as a JSON array, each handed out once. */
    String takeKeys(String id, long now) {
        if (!hasKeys(id, now)) return "[]";
        Phone p = phones.get(id);
        StringBuilder b = new StringBuilder("[");
        for (long[] k : p.keys) {
            if (b.length() > 1) b.append(',');
            b.append("{\"a\":\"").append(KEY_NAMES[(int) k[0]]).append("\",\"v\":").append(k[1]).append('}');
        }
        p.keys.clear();
        return b.append(']').toString();
    }

    /** The answer to a report or a key request. */
    static String answer(boolean cover, boolean off, boolean idle, String keys) {
        return "{\"ok\":true,\"cover\":" + cover + ",\"off\":" + off + ",\"idle\":" + idle + (keys == null ? "" : ",\"keys\":" + keys) + "}";
    }
}
