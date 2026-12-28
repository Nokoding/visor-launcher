package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.List;

/** 2.54: lets Deck's tests drive Visor Link's own phone music code (package private there). */
public final class Tap254 implements MusicFeed.Env {
    private final MusicFeed feed;
    private final int port;
    private volatile String token;
    public final List<String> keys = new ArrayList<>();
    public final List<String> logged = new ArrayList<>();
    public byte[] jpeg;
    public volatile boolean wasUnpaired;

    public Tap254(int port, String token) {
        this.port = port;
        this.token = token;
        feed = new MusicFeed(this, System.currentTimeMillis());
    }

    public void play(String title, boolean playing, long pos, Object art) {
        MusicSnap s = new MusicSnap();
        s.title = title;
        s.artist = "artist";
        s.durMs = 200_000;
        s.posMs = pos;
        s.posAt = now();
        s.playing = playing;
        s.startedAt = now();
        s.pausedAt = playing ? 0 : now();
        s.art = art;
        s.artStamp = art == null ? 0 : 7;
        feed.offer(s);
    }

    public void switchOff() { feed.off(); }

    public void stop() { feed.stop(); }

    public synchronized List<String> keys() { return new ArrayList<>(keys); }

    public synchronized List<String> log() { return new ArrayList<>(logged); }

    @Override public long now() { return System.nanoTime() / 1_000_000L; }

    @Override public AddressCache.Addr tv() { return new AddressCache.Addr("127.0.0.1", port); }

    @Override public String token() { return token; }

    @Override public void unpaired(String t) { wasUnpaired = true; token = null; }

    @Override public void lost() {}

    @Override public byte[] encode(Object art) { return jpeg; }

    @Override public synchronized void key(String a, long v) { keys.add(a + " " + v); }

    @Override public synchronized void log(String words) { logged.add(words); }
}
