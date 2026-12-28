package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import com.sun.net.httpserver.HttpServer;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** 2.56 PREVIOUS, NEXT and VOLUME, against a stand in for Spotify on this computer. No real account was used. */
final class Tests256 {
    private Tests256() {}

    static void run() throws IOException {
        nav();
        parsing();
        skips();
        volume();
        greyed();
        errors();
        guards();
    }

    private static void nav() {
        section("2.56 the highlight across all the controls, grab and let go");
        SpotNav n = new SpotNav();
        check(n.move(0, 1, 0, true) == SpotNav.MOVED && n.at == SpotNav.PLAY, "Down lands on PLAY first");
        n.move(-1, 0, 0, true);
        check(n.at == SpotNav.PREV && n.move(-1, 0, 0, true) == SpotNav.STAY && n.ok(0, true) == SpotNav.SKIP_PREV, "PREVIOUS is left of it, and the end");
        for (int i = 1; i < SpotNav.ORDER.length; i++) {
            n.move(1, 0, 0, true);
            check(n.at == SpotNav.ORDER[i], "Right goes to control " + i);
            if (n.at == SpotNav.NEXT) check(n.ok(0, true) == SpotNav.SKIP_NEXT, "OK on NEXT");
        }
        check(n.move(1, 0, 0, true) == SpotNav.STAY, "VOLUME is the right end");
        check(n.ok(0, false) == SpotNav.NOTHING && !n.grab.holding(), "a greyed volume is not grabbed");
        check(n.ok(0, true) == SpotNav.GRAB && n.grab.holding(), "OK grabs it");
        check(n.move(1, 0, 0, true) == SpotNav.TURN && n.turn == 1 && n.move(-1, 0, 0, true) == SpotNav.TURN && n.turn == -1, "Left and Right turn it");
        check(n.move(0, 1, 0, true) == SpotNav.STAY && n.move(0, -1, 0, true) == SpotNav.STAY && n.at == SpotNav.VOLUME, "Up and Down do nothing while held");
        check(n.back() && !n.grab.holding() && n.at == SpotNav.VOLUME && !n.back(), "Back only lets go, the next Back is the menu's");
        n.ok(0, true);
        check(n.ok(0, false) == SpotNav.RELEASE && !n.grab.holding(), "OK lets go");
        n.ok(0, true);
        n.reset();
        check(!n.grab.holding() && n.at == SpotNav.TILE, "leaving the row lets go");
        float w = 626;
        boolean apart = true;
        for (int i = 1; i < SpotNav.ORDER.length; i++) apart &= SpotNav.left(SpotNav.ORDER[i], w) >= SpotNav.right(SpotNav.ORDER[i - 1], w) + 10;
        check(apart, "the controls do not overlap");
    }

    private static String json(String id, boolean playing, String device, String disallows) {
        return "{\"is_playing\":" + playing + ",\"progress_ms\":1000,\"currently_playing_type\":\"track\",\"device\":{" + device + "},"
                + "\"actions\":{\"disallows\":{" + disallows + "}},\"item\":{\"uri\":\"spotify:track:" + id + "\",\"name\":\"" + id
                + "\",\"duration_ms\":200000,\"artists\":[{\"name\":\"Nobody\"}]}}";
    }

    private static final String PC = "\"id\":\"d1\",\"name\":\"Study PC\",\"supports_volume\":true,\"volume_percent\":50";

    private static void parsing() {
        section("2.56 volume and what is disallowed");
        SpotModel.Now n = SpotModel.parsePlayer(json("a", true, PC, "\"skipping_prev\":true,\"resuming\":true"));
        check(n != null && n.volume == 50 && n.hasDevice && n.noPrev && !n.noNext && n.noResume && !n.noPause && n.id.equals("spotify:track:a"), "read");
        SpotModel.Now c = n.copy();
        check(c.volume == 50 && c.noPrev && c.noResume && c.hasDevice && c.id.equals(n.id), "and copied");
        check(SpotModel.parsePlayer(json("a", true, "\"id\":\"d\",\"volume_percent\":null", "")).volume == -1, "null volume");
        check(SpotModel.parsePlayer(json("a", true, "\"id\":\"d\",\"volume_percent\":900", "")).volume == -1
                && SpotModel.parsePlayer(json("a", true, "\"id\":\"d\",\"volume_percent\":\"9\"", "")).volume == -1, "a volume out of range or not a number");
    }

    /** A stand in, and a worker the test runs by hand so answers can be made late. */
    private static final class Rig implements AutoCloseable {
        final HttpServer server;
        final List<String> asked = new ArrayList<>();
        final List<Runnable> jobs = new ArrayList<>(), timers = new ArrayList<>();
        final List<Long> waits = new ArrayList<>();
        String player = json("a", true, PC, ""), retry;
        int keyStatus = 204;
        long now = 100_000;
        final SpotCore core;

        Rig() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", x -> {
                try (InputStream in = x.getRequestBody()) { in.readAllBytes(); }
                String path = x.getRequestURI().getPath(), q = x.getRequestURI().getQuery();
                asked.add(x.getRequestMethod() + " " + path + (q != null && q.startsWith("volume") ? "?" + q : ""));
                int status;
                String body = "{}";
                if (path.equals("/token")) { status = 200; body = "{\"access_token\":\"access-1\",\"expires_in\":3600}"; }
                else if (path.equals("/me/player") && x.getRequestMethod().equals("GET")) { status = 200; body = player; }
                else status = keyStatus;
                if (retry != null && status == 429) x.getResponseHeaders().add("Retry-After", retry);
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(status, status == 204 ? -1 : b.length);
                if (status != 204) try (OutputStream o = x.getResponseBody()) { o.write(b); }
                x.close();
            });
            server.start();
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            File d = Files.createTempDirectory("spot").toFile();
            d.deleteOnExit();
            core = new SpotCore(new SpotStore(new File(d, "spot.sign")), new SpotWire.Http(u -> u.getHost().equals("127.0.0.1")), jobs::add, () -> now,
                    new SpotCore.Host() {
                        @Override public void changed() {}
                        @Override public void later(Runnable r, long ms) { timers.add(r); waits.add(ms); }
                        @Override public Object decode(byte[] picture) { return null; }
                    }, base, base + "/token");
            core.signIn(Tests255.CLIENT, Tests255.REFRESH);
            core.visible(true);
            core.tick();
            run();
        }

        void run() { while (!jobs.isEmpty()) jobs.remove(0).run(); }

        void timer() {
            List<Runnable> due = new ArrayList<>(timers);
            timers.clear();
            for (Runnable r : due) r.run();
        }

        void tickAfter(long ms) { now += ms; core.tick(); run(); }

        int count(String start) {
            int n = 0;
            for (String s : asked) if (s.startsWith(start)) n++;
            return n;
        }

        String last() { return asked.get(asked.size() - 1); }

        SpotFace face() { return SpotFace.of(core.view(), now); }

        @Override public void close() { server.stop(0); }
    }

    private static void skips() throws IOException {
        section("2.56 previous, next, the queue and a late song");
        try (Rig r = new Rig()) {
            for (int i = 0; i < 9; i++) r.core.skip(true);
            check(r.jobs.size() == 1, "one request at a time");
            r.run();
            check(r.count("POST /me/player/next") == SpotCore.SKIPS_MAX, "nine fast presses send five");
            check(r.count("GET /me/player") == 1 && r.face().title.equals("a"), "nothing asked between, the old song stays");
            r.tickAfter(SpotCore.AFTER_KEY_MS - 1);
            check(r.count("GET /me/player") == 1, "not before the short wait");
            r.tickAfter(1);
            check(r.count("GET /me/player") == 2, "then it asks");
            r.tickAfter(SpotCore.AGAIN_MS - 1);
            check(r.count("GET /me/player") == 2, "the old song again: it waits");
            r.player = json("b", true, PC, "");
            r.tickAfter(1);
            check(r.count("GET /me/player") == 3 && r.face().title.equals("b"), "asks once more and the new song shows");
            r.tickAfter(SpotCore.AGAIN_MS);
            check(r.count("GET /me/player") == 3, "no loop");

            r.core.skip(false);
            r.run();
            check(r.last().equals("POST /me/player/previous"), "PREVIOUS");
            r.tickAfter(SpotCore.AFTER_KEY_MS);
            r.tickAfter(SpotCore.AGAIN_MS);
            int polls = r.count("GET /me/player");
            r.tickAfter(SpotCore.AGAIN_MS);
            check(r.count("GET /me/player") == polls, "a song that stays is asked for only twice");

            r.keyStatus = 403;
            for (int i = 0; i < 4; i++) r.core.skip(true);
            int before = r.count("POST /me/player/next");
            r.run();
            check(r.count("POST /me/player/next") == before + 1, "a refused skip drops the rest");
        }
    }

    private static void volume() throws IOException {
        section("2.56 volume steps, its pace, and late answers");
        try (Rig r = new Rig()) {
            r.core.volume(5);
            check(r.face().volume == 55 && r.jobs.size() == 1, "shown at once");
            r.core.volume(5);
            r.core.volume(5);
            check(r.face().volume == 65 && r.jobs.size() == 1, "never two requests at once");
            r.run();
            check(r.count("PUT /me/player/volume") == 1 && r.last().endsWith("volume_percent=55"), "the first goes at once");
            check(r.timers.size() == 1 && r.waits.get(0) == SpotCore.VOLUME_GAP_MS, "the rest waits its turn, one timer");
            r.now += SpotCore.VOLUME_GAP_MS;
            r.timer();
            r.run();
            check(r.count("PUT /me/player/volume") == 2 && r.last().endsWith("volume_percent=65"), "and the last value wins");

            // turning for two seconds, a press every 100 ms
            int sent = r.count("PUT /me/player/volume");
            for (int i = 0; i < 20; i++) {
                r.now += 100;
                r.core.volume(-5);
                r.run();
                if (i % 4 == 3) r.timer();
                r.run();
            }
            r.now += SpotCore.VOLUME_GAP_MS;
            r.timer();
            r.run();
            int n = r.count("PUT /me/player/volume") - sent;
            check(n <= 7 && r.asked.contains("PUT /me/player/volume?volume_percent=0") && r.face().volume == 0, "about three a second, ending on the last");
            r.core.volume(-5);
            check(r.jobs.isEmpty(), "below zero is not sent");

            r.now += 10_000;
            r.core.volume(5);
            r.core.skip(true);
            r.run();
            r.tickAfter(SpotCore.AFTER_KEY_MS);
            check(r.face().volume == 5, "an answer right after the change, still with the old number, is not believed");
        }
        try (Rig r = new Rig()) {
            r.core.open(true);
            r.now += SpotCore.OPEN_MS;
            r.core.tick();
            // the poll is out, the volume is turned before its answer lands
            r.core.volume(5);
            r.run();
            check(r.face().volume == 55, "a poll during a turn does not jump the number back");
            r.tickAfter(SpotCore.OPEN_MS);
            check(r.face().volume == 50, "a later poll is believed again");

            r.core.volume(5);
            r.keyStatus = 403;
            r.core.volume(5);
            r.run();
            r.now += 1000;
            r.timer();
            r.run();
            r.tickAfter(SpotCore.FORBIDDEN_MS);
            check(r.face().volume == 50, "refused: the real number comes back");
        }
        try (Rig r = new Rig()) {
            r.core.volume(5);
            r.run();
            r.core.volume(5);
            r.core.visible(false);
            r.now += SpotCore.VOLUME_GAP_MS;
            r.timer();
            r.run();
            check(r.last().endsWith("volume_percent=60") && r.count("GET /me/player") == 1, "leaving the tile still sends the last value, and asks nothing");
        }
    }

    private static void greyed() throws IOException {
        section("2.56 every reason for grey");
        try (Rig r = new Rig()) {
            SpotFace f = r.face();
            check(f.whyPlay.isEmpty() && f.whyPrev.isEmpty() && f.whyNext.isEmpty() && f.whyVolume.isEmpty(), "all live");
            show(r, json("a", true, PC, "\"skipping_prev\":true,\"skipping_next\":true,\"pausing\":true"));
            f = r.face();
            check(f.whyPrev.contains("GO BACK") && f.whyNext.contains("SKIP") && f.whyPlay.contains("PAUSE") && f.whyVolume.isEmpty(), "disallowed");
            check(f.why(SpotNav.TILE).equals(f.whyPlay) && f.why(SpotNav.SWITCH).isEmpty(), "the reason follows the highlight");
            r.core.skip(true);
            r.core.skip(false);
            r.core.toggle();
            check(r.jobs.isEmpty(), "nothing disallowed is sent");
            show(r, json("a", false, PC, "\"resuming\":true"));
            check(r.face().whyPlay.contains("RESUME"), "resume disallowed");
            show(r, json("a", true, PC, "\"resuming\":true"));
            r.core.toggle();
            r.run();
            check(!r.core.view().now.playing && r.face().whyPlay.isEmpty(), "after PAUSE, PLAY is live at once");
            show(r, json("a", true, "\"id\":\"d\",\"supports_volume\":false,\"volume_percent\":50", ""));
            check(r.face().whyVolume.contains("NO VOLUME CONTROL"), "no volume support");
            show(r, json("a", true, "\"id\":\"d\",\"volume_percent\":null", ""));
            check(r.face().whyVolume.contains("DOES NOT REPORT"), "null volume");
            r.core.volume(5);
            check(r.jobs.isEmpty(), "and it is not sent");
            show(r, json("a", true, PC + ",\"is_restricted\":true", ""));
            f = r.face();
            check(f.whyPlay.equals(SpotFace.RESTRICTED) && f.whyNext.equals(SpotFace.RESTRICTED) && f.whyVolume.equals(SpotFace.RESTRICTED), "restricted");
            r.core.skip(true);
            r.core.volume(5);
            r.core.toggle();
            check(r.jobs.isEmpty(), "restricted: nothing sent");
            r.player = "";
            r.now += SpotCore.CLOSED_MS;
            r.core.tick();
            r.run();
            show(r, "{\"is_playing\":false}");
            check(r.face().whyPrev.equals("NO ACTIVE DEVICE") && r.face().whyVolume.equals("NO ACTIVE DEVICE") && r.face().whyPlay.isEmpty(), "no device");
        }
        SpotCore.View v = new SpotCore.View();
        v.signedIn = true;
        v.asked = true;
        SpotFace f = SpotFace.of(v, 0);
        check(f.whyPrev.equals("NOTHING PLAYING") && f.whyNext.equals("NOTHING PLAYING") && f.whyVolume.equals("NOTHING PLAYING") && f.whyPlay.isEmpty(), "nothing playing");
    }

    private static void show(Rig r, String player) {
        r.player = player;
        r.tickAfter(SpotCore.CLOSED_MS);
    }

    private static void errors() throws IOException {
        section("2.56 403, 404 and 429 on the new keys");
        try (Rig r = new Rig()) {
            r.keyStatus = 403;
            r.core.skip(true);
            r.run();
            check(r.core.view().problem == SpotCore.FORBIDDEN, "403");
            r.keyStatus = 404;
            r.core.volume(5);
            r.run();
            check(r.core.view().problem == SpotCore.NO_DEVICE && r.face().whyNext.equals("NO ACTIVE DEVICE"), "404 greys them");
        }
        try (Rig r = new Rig()) {
            r.keyStatus = 429;
            r.retry = "60";
            r.core.volume(5);
            r.core.skip(true);
            r.core.skip(true);
            r.run();
            int asked = r.asked.size();
            r.now += 1000;
            r.timer();
            r.core.skip(true);
            r.core.volume(5);
            r.tickAfter(30_000);
            check(r.asked.size() == asked && r.core.view().problem == SpotCore.WAIT, "429 stops everything, the queue too");
            r.keyStatus = 204;
            r.tickAfter(31_000);
            check(r.count("GET /me/player") == 2 && r.count("PUT /me/player/volume") + r.count("POST /me/player/next") == 1, "then only polls");
        }
    }

    private static void guards() throws IOException {
        section("2.56 guards");
        check(src("QuickMenu.java").contains("extra != null && extra.wanted()"), "SPOTIFY TILE OFF leaves the row out");
        check(src("SpotTile.java").contains("getBoolean(PREF, true)") && src("HomeActivity.java").contains("getBoolean(PageTile.PREF, true)"), "and it is on by default");
        check(java.util.Arrays.asList(SetupMap.rows(SetupMap.SPOTIFY)).contains("SPOTIFY TILE"), "the Setup row");
    }

    private static String src(String name) throws IOException {
        return new String(Files.readAllBytes(new File(System.getProperty("deck.src"), name).toPath()), StandardCharsets.UTF_8);
    }
}
