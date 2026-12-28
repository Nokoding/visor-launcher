package com.nokoding.visorlink;

import java.util.List;

/**
 * 1.7 phone music: one media session as it is now, and which one is reported. Pure Java. Times are one steady clock
 * that keeps counting in sleep (elapsedRealtime), in milliseconds.
 */
final class MusicSnap {
    /** A paused song is reported, and its keys are waited for, this long. Deck keeps it on the screen as long. */
    static final long KEEP_MS = 5 * 60000L;

    String title = "", artist = "", album = "";
    long durMs, posMs, posAt;
    float speed = 1f;
    boolean playing;
    /** When it started playing, and when it was paused (0: not known). */
    long startedAt, pausedAt;
    /** Stands for the picture, 0 for none. */
    int artStamp;
    /** The picture itself, for the Android side to encode. */
    Object art;

    long position(long now) {
        long p = posMs + (playing && posAt > 0 ? (long) ((now - posAt) * speed) : 0);
        return Math.max(0, durMs > 0 ? Math.min(durMs, p) : p);
    }

    /** Playing, or paused a moment ago. */
    boolean alive(long now) { return playing || pausedAt > 0 && now - pausedAt < KEEP_MS; }

    /** The same song with the same picture. */
    boolean sameSong(MusicSnap o) {
        return o != null && title.equals(o.title) && artist.equals(o.artist) && album.equals(o.album) && durMs == o.durMs && artStamp == o.artStamp;
    }

    /** Its own copy: the feed's threads never see one that the main thread is changing. */
    MusicSnap copy() {
        MusicSnap c = new MusicSnap();
        c.title = title; c.artist = artist; c.album = album; c.durMs = durMs; c.posMs = posMs; c.posAt = posAt;
        c.speed = speed; c.playing = playing; c.startedAt = startedAt; c.pausedAt = pausedAt; c.artStamp = artStamp; c.art = art;
        return c;
    }

    /** Of the playing ones the one that started last, else the one paused last, else none. */
    static MusicSnap choose(List<MusicSnap> all, long now) {
        MusicSnap best = null;
        for (MusicSnap s : all) if (s.playing && (best == null || s.startedAt > best.startedAt)) best = s;
        if (best != null) return best;
        for (MusicSnap s : all) if (s.alive(now) && (best == null || s.pausedAt > best.pausedAt)) best = s;
        return best;
    }
}
