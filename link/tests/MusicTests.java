package com.nokoding.visorlink;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** JVM tests for PHONE MUSIC (1.7). Deck's own routes are tested against this code in Deck's tests (Tests254Link). */
public final class MusicTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    public static void main(String[] args) throws Exception {
        apps();
        choose();
        plan();
        answers();
        unreachable();
        System.out.println(pass + " passed, " + fail + " failed (music tests)");
        if (fail > 0) System.exit(1);
    }

    private static void apps() {
        section("what counts as music");
        check(MusicApps.counts("com.spotify.music", 0) && MusicApps.counts("com.sec.android.app.music", 0), "known music apps");
        check(MusicApps.counts("some.player", MusicApps.CONTENT_MUSIC) && !MusicApps.counts("some.player", 0) && !MusicApps.counts(null, 2), "or a playback that says music");
        check(!MusicApps.counts("com.google.android.youtube", MusicApps.CONTENT_MUSIC) && !MusicApps.counts("com.netflix.mediaclient", 2), "never a video app");
        check(!MusicApps.counts("com.android.chrome", 2) && !MusicApps.counts("com.whatsapp", 2) && !MusicApps.counts("com.discord", 2), "never a browser or a chat app");
        check(!MusicApps.counts("com.spotify.music", MusicApps.CONTENT_MOVIE), "nor a film");
    }

    private static MusicSnap snap(String title, boolean playing, long started, long paused) {
        MusicSnap s = new MusicSnap();
        s.title = title;
        s.playing = playing;
        s.startedAt = started;
        s.pausedAt = paused;
        s.durMs = 200_000;
        s.posAt = 1000;
        return s;
    }

    private static void choose() {
        section("which session, and the position");
        MusicSnap a = snap("a", true, 100, 0), b = snap("b", true, 200, 0), c = snap("c", false, 0, 900_000);
        check(MusicSnap.choose(Arrays.asList(a, b, c), 1_000_000) == b, "the one that started last");
        check(MusicSnap.choose(Arrays.asList(c, a), 1_000_000) == a, "playing before paused");
        check(MusicSnap.choose(Arrays.asList(c), 1_000_000) == c && MusicSnap.choose(Arrays.asList(c), 900_000 + MusicSnap.KEEP_MS) == null, "paused for five minutes at most");
        check(MusicSnap.choose(Arrays.asList(snap("d", false, 0, 0)), 1000) == null && MusicSnap.choose(new ArrayList<MusicSnap>(), 1) == null, "paused since nobody knows when, or nothing");
        a.posMs = 1000;
        check(a.position(4000) == 4000 && a.position(1_000_000) == 200_000, "the position runs on, never past the end");
        a.speed = 2f;
        check(a.position(4000) == 7000, "at the player's speed");
        a.playing = false;
        check(a.position(9000) == 1000, "paused stands still");
    }

    private static void plan() throws Exception {
        section("when the TV is told");
        MusicPlan p = new MusicPlan(77);
        check(p.due(null, 1000) == -1, "nothing plays, nothing is sent");
        MusicSnap s = snap("One", true, 1000, 0);
        check(p.due(s, 1000) == 0, "a song starts");
        String body = p.body(s, 1000);
        check(body.contains("\"s\":77") && body.contains("\"n\":1") && body.contains("\"song\":1") && body.contains("\"title\":\"One\""), "the report");
        p.sent(s, 1000);
        check(p.due(s, 1100) == MusicPlan.BEAT_MS - 100, "then only the position, 10 seconds apart");
        MusicSnap same = snap("One", true, 1000, 0);
        same.posMs = 1000;
        same.posAt = 2000;
        check(p.due(same, 2000) > 0, "a player that repeats itself is not a change");
        same.posMs = 90_000;
        check(p.due(same, 2000) == 0, "a jump is");
        check(p.due(same, 1100) == MusicPlan.GAP_MS - 100, "never two reports at once");
        p.slow = true;
        check(p.due(s, 1100) == MusicPlan.SLOW_BEAT_MS - 100, "slower while the TV is off");
        p.slow = false;
        MusicSnap two = snap("Two", true, 3000, 0);
        check(p.due(two, 3000) == 0 && p.body(two, 3000).contains("\"song\":2") && p.song() == 2, "a new song gets a new number");
        p.sent(two, 3000);
        two.playing = false;
        two.pausedAt = 4000;
        check(p.due(two, 4000) == 0, "a pause");
        String paused = p.body(two, 4000);
        check(paused.contains("\"song\":2") && paused.contains("\"playing\":false"), "of the same song");
        p.sent(two, 4000);
        check(p.due(two, 5000) == -1, "paused: nothing more is sent");
        check(p.due(two, 4000 + MusicSnap.KEEP_MS) == 0 && p.body(two, 4000 + MusicSnap.KEEP_MS).contains("\"on\":false"), "after five minutes it is nothing");
        check(p.saidSomething() && p.off().contains("\"drop\":true") && !p.saidSomething(), "switched off says so once");
        String big = "x";
        while (big.length() < 5000) big += big;
        MusicSnap l = snap(big, true, 1, 0);
        l.artist = big;
        l.album = big;
        String b = new MusicPlan(1).body(l, 1000);
        check(b.length() < 1000 && MusicPlan.cap("ab\uD83D\uDE00", 3).equals("ab"), "long names are cut");
    }

    private static void answers() {
        section("the TV's answers are untrusted");
        MusicPlan.Answer a = MusicPlan.answer("{\"ok\":true,\"cover\":true,\"off\":false,\"idle\":true,\"keys\":[{\"a\":\"toggle\",\"v\":0},{\"a\":\"volume\",\"v\":99},{\"a\":\"seek\",\"v\":-999999},{\"a\":\"rm\"},7]}");
        check(a.ok && a.cover && !a.off && a.idle && a.keys.size() == 3, "read, unknown keys left out");
        check(a.keys.get(1).v == 5 && a.keys.get(2).v == -60_000, "numbers are held in");
        StringBuilder many = new StringBuilder("{\"keys\":[");
        for (int i = 0; i < 40; i++) many.append(i > 0 ? "," : "").append("{\"a\":\"next\"}");
        check(MusicPlan.answer(many.append("]}").toString()).keys.size() == MusicPlan.MAX_KEYS, "never many keys");
        check(!MusicPlan.answer(null).ok && !MusicPlan.answer("nonsense").ok && MusicPlan.answer("{\"keys\":5}").keys.isEmpty(), "broken input");
        char[] huge = new char[5000];
        Arrays.fill(huge, '[');
        check(!MusicPlan.answer(new String(huge)).ok, "too big");
    }

    private static void unreachable() throws Exception {
        section("a TV that goes away");
        final List<String> log = new CopyOnWriteArrayList<>();
        final int[] lost = {0};
        final ServerSocket ss = new ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"));
        final int port = ss.getLocalPort();
        ss.close();
        MusicFeed feed = new MusicFeed(new MusicFeed.Env() {
            @Override public long now() { return System.nanoTime() / 1_000_000L; }
            @Override public AddressCache.Addr tv() { return new AddressCache.Addr("127.0.0.1", port); }
            @Override public String token() { return "ab"; }
            @Override public void unpaired(String t) {}
            @Override public void lost() { lost[0]++; }
            @Override public byte[] encode(Object art) { return null; }
            @Override public void key(String a, long v) {}
            @Override public void log(String words) { log.add(words); }
        }, 1);
        MusicSnap s = snap("Secret", true, 1, 0);
        s.posAt = System.nanoTime() / 1_000_000L;
        feed.offer(s);
        Thread.sleep(300);
        check(!feed.idleNow() && log.isEmpty(), "it waits and tries again, without noise");
        feed.stop();
        for (int i = 0; i < 100 && !feed.idleNow(); i++) Thread.sleep(10);
        check(feed.idleNow(), "stopped: no thread is left");
        check(!log.toString().contains("Secret"), "no song name in the log");
    }
}
