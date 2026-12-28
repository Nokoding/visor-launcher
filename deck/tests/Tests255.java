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

/** 2.55 PC Spotify, against a stand in for Spotify on this computer. No real account was used. */
final class Tests255 {
    private Tests255() {}

    static final String CLIENT = "0123456789abcdef0123456789abcdef", REFRESH = "refresh-token-number-one-SECRET";

    static void run() throws IOException {
        opening();
        nav();
        player();
        core();
        errors();
        store();
        guards();
    }

    private static void opening() {
        section("2.55 the tile opens by itself and closes again");
        SpotOpen o = new SpotOpen();
        o.focus(true, 1000, true);
        check(o.value(1000) == 0f && o.value(1000 + SpotOpen.WAIT_MS) == 0f && o.running(1100), "nothing moves during the wait");
        check(o.value(1000 + SpotOpen.WAIT_MS + SpotOpen.OPEN_MS) == 1f && !o.running(1000 + SpotOpen.WAIT_MS + SpotOpen.OPEN_MS), "then it is open");
        o.focus(false, 5000, true);
        check(o.value(5000 + SpotOpen.CLOSE_MS) == 0f, "and closes when the highlight leaves");
        SpotOpen q = new SpotOpen();
        q.focus(true, 0, true);
        q.focus(false, 90, true);
        check(q.value(100) == 0f && q.value(500) == 0f && !q.running(100), "passing quickly never opens it");
        SpotOpen r = new SpotOpen();
        r.focus(true, 0, false);
        check(r.value(SpotOpen.WAIT_MS - 1) == 0f && r.value(SpotOpen.WAIT_MS) == 1f, "Reduce effects: after the wait, at once");
        r.focus(false, 900, false);
        check(r.value(900) == 0f, "and shut at once");
    }

    private static void nav() {
        section("2.55 the highlight inside the tile");
        SpotNav n = new SpotNav();
        check(n.move(0, -1, 0, true) == SpotNav.LEAVE && n.move(1, 0, 0, true) == SpotNav.LEAVE && !n.inside(), "Up and sideways on the tile are the menu's");
        check(n.ok(0, true) == SpotNav.TOGGLE, "OK on the tile is play or pause");
        check(n.move(0, 1, 0, false) == SpotNav.LEAVE, "not signed in, Down is the menu's");
        check(n.move(0, 1, 0, true) == SpotNav.MOVED && n.at == SpotNav.PLAY && n.inside(), "Down goes to the controls");
        n.move(1, 0, 0, true);
        check(n.move(1, 0, 0, true) == SpotNav.MOVED && n.ok(0, true) == SpotNav.LIST && n.list, "SWITCH DEVICE opens the list");
        for (int i = 0; i < 6; i++) n.move(0, 1, 7, true);
        check(n.row == 6 && n.top == 7 - SpotNav.ROWS && n.ok(7, true) == SpotNav.PICK, "the list scrolls to the last device");
        check(n.back() && !n.list && n.at == SpotNav.SWITCH && !n.back(), "Back closes the list first");
        check(n.move(0, -1, 0, true) == SpotNav.MOVED && !n.inside(), "Up comes back to the tile");
    }

    static String song(boolean playing, long pos, String cover) {
        return "{\"is_playing\":" + playing + ",\"progress_ms\":" + pos + ",\"currently_playing_type\":\"track\",\"device\":{\"id\":\"d1\",\"name\":\"Study PC\"},"
                + "\"item\":{\"name\":\"Paper Lanterns\",\"duration_ms\":200000,\"artists\":[{\"name\":\"The Invented\"},{\"name\":\"Nobody\"}],"
                + "\"album\":{\"images\":[{\"url\":\"" + cover + "\",\"width\":300},{\"url\":\"https://evil.example/x.jpg\",\"width\":640}]}}}}";
    }

    private static void player() {
        section("2.55 what the player answers say");
        SpotModel.Now n = SpotModel.parsePlayer(song(true, 61000, "https://i.scdn.co/image/a"));
        check(n != null && n.title.equals("Paper Lanterns") && n.artist.equals("The Invented, Nobody") && n.device.equals("Study PC") && n.cover.equals("https://i.scdn.co/image/a"), "a song");
        n = SpotModel.parsePlayer("{\"is_playing\":true,\"currently_playing_type\":\"episode\",\"item\":{\"name\":\"Ep 4\",\"show\":{\"name\":\"A Show\"}}}");
        check(n != null && n.kind == SpotModel.EPISODE && n.artist.equals("A Show"), "a podcast");
        n = SpotModel.parsePlayer("{\"is_playing\":true,\"currently_playing_type\":\"ad\",\"item\":null}");
        check(n != null && n.kind == SpotModel.AD && n.title.isEmpty(), "an advert");
        n = SpotModel.parsePlayer("{\"is_playing\":true,\"item\":{\"name\":\"mine\",\"is_local\":true,\"album\":{\"images\":[]}}}");
        check(n != null && n.local && n.cover.isEmpty(), "a local file has no cover");
        check(SpotModel.parsePlayer("{\"is_playing\":") == null && SpotModel.parsePlayer("[]") == null && SpotModel.parsePlayer("{}") == null, "broken JSON");
        check(SpotModel.clean("a\u202eb\u0000c", 99).equals("abc") && SpotModel.clean("abcdef", 3).equals("abc"), "names are cleaned and capped");
        check(SpotWire.coverUrl("https://i.scdn.co/image/a") && !SpotWire.coverUrl("http://i.scdn.co/a") && !SpotWire.coverUrl("https://i.scdn.co.evil.example/a")
                && !SpotWire.SPOTIFY.allowed(url("https://evil.example/v1")) && SpotWire.SPOTIFY.allowed(url("https://api.spotify.com/v1/me")), "only Spotify's hosts, over HTTPS");
        List<SpotModel.Device> l = SpotModel.parseDevices("{\"devices\":[{\"id\":\"a\",\"name\":\"PC\",\"type\":\"Computer\",\"is_active\":true},{\"id\":null,\"name\":\"TV\"}]}");
        check(l != null && l.size() == 2 && l.get(0).active && !l.get(0).restricted && l.get(1).restricted, "the device list");
        check(SpotFace.time(0).equals("0:00") && SpotFace.time(187000).equals("3:07") && SpotFace.time(3765000).equals("1:02:45"), "times");
    }

    private static java.net.URL url(String s) {
        try { return java.net.URI.create(s).toURL(); } catch (java.net.MalformedURLException e) { throw new IllegalStateException(e); }
    }

    /** A stand in: it answers by path from what the test last set, and keeps what was asked. */
    private static final class Fake implements AutoCloseable {
        final HttpServer server;
        final List<String> asked = new ArrayList<>();
        int playerStatus = 200, keyStatus = 204, tokenStatus = 200, stale;
        String player = song(true, 1000, "https://i.scdn.co/image/a"), token = "{\"access_token\":\"access-1\",\"expires_in\":3600}", error = "{}", retry;
        long now = 100_000;

        Fake() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", x -> {
                byte[] sent;
                try (InputStream in = x.getRequestBody()) { sent = in.readAllBytes(); }
                String path = x.getRequestURI().getPath();
                asked.add(x.getRequestMethod() + " " + path + " " + new String(sent, StandardCharsets.UTF_8));
                int status;
                String body;
                if (path.equals("/token")) { status = tokenStatus; body = tokenStatus == 200 ? token : error; }
                else if (stale > 0) { stale--; status = 401; body = "{}"; }
                else if (path.equals("/me/player") && x.getRequestMethod().equals("GET")) { status = playerStatus; body = status == 200 ? player : error; }
                else if (path.equals("/me/player/devices")) { status = 200; body = "{\"devices\":[{\"id\":\"d2\",\"name\":\"Phone\",\"type\":\"Smartphone\"}]}"; }
                else if (path.startsWith("/image/")) { status = 200; body = "picture"; }
                else { status = keyStatus; body = error; }
                if (retry != null) x.getResponseHeaders().add("Retry-After", retry);
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(status, status == 204 ? -1 : b.length);
                if (status != 204) try (OutputStream o = x.getResponseBody()) { o.write(b); }
                x.close();
            });
            server.start();
        }

        String base() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

        SpotCore core(SpotStore store) {
            SpotWire.Net real = new SpotWire.Http(u -> u.getHost().equals("127.0.0.1"));
            SpotWire.Net net = (m, u, bearer, type, body, max) -> real.call(m, u.replace("https://i.scdn.co", base()), bearer, type, body, max);
            return new SpotCore(store, net, Runnable::run, () -> now, new SpotCore.Host() {
                @Override public void changed() {}
                @Override public void later(Runnable r, long ms) {}
                @Override public Object decode(byte[] picture) { return "decoded " + picture.length; }
            }, base(), base() + "/token");
        }

        int count(String start) {
            int n = 0;
            for (String s : asked) if (s.startsWith(start)) n++;
            return n;
        }

        @Override public void close() { server.stop(0); }
    }

    private static SpotStore tempStore() throws IOException {
        File d = Files.createTempDirectory("spot").toFile();
        d.deleteOnExit();
        return new SpotStore(new File(d, "spot.sign"));
    }

    private static void core() throws IOException {
        section("2.55 asking Spotify");
        try (Fake f = new Fake()) {
            SpotStore store = tempStore();
            SpotCore c = f.core(store);
            c.visible(true);
            c.tick();
            check(f.asked.isEmpty() && !c.view().signedIn && SpotFace.of(c.view(), f.now).title.equals("NOT SIGNED IN"), "not signed in: nothing is asked");
            c.visible(false);
            check(c.signIn(CLIENT, REFRESH), "signed in");
            c.tick();
            check(f.asked.isEmpty(), "not on screen: nothing is asked");
            c.visible(true);
            c.tick();
            SpotCore.View v = c.view();
            check(v.now != null && v.now.title.equals("Paper Lanterns") && v.cover != null && f.count("POST /token") == 1 && f.count("GET /me/player ") == 1, "a token, the song and its cover");
            check(SpotCore.position(v, f.now + 3000) == 4000 && SpotCore.position(v, f.now + 999_999) == 200000, "the progress runs on by itself and stops at the end");
            f.now += SpotCore.CLOSED_MS - 1;
            c.tick();
            check(f.count("GET /me/player ") == 1, "closed: not again before its time");
            c.open(true);
            c.tick();
            check(f.count("GET /me/player ") == 2 && f.count("GET /image/") == 1, "opening asks, and the same cover is not fetched twice");
            f.now += SpotCore.OPEN_MS;
            c.tick();
            check(f.count("GET /me/player ") == 3, "open: every few seconds");
            c.toggle();
            check(f.count("PUT /me/player/pause") == 1 && !c.view().now.playing, "PAUSE, shown at once");
            c.toggle();
            check(f.count("PUT /me/player/play") == 1, "and PLAY");
            c.askDevices();
            check(c.view().devices != null && c.view().devices.size() == 1, "the device list");
            c.moveTo("d2");
            check(f.asked.contains("PUT /me/player {\"device_ids\":[\"d2\"]}") && f.count("PUT /me/player {") == 1, "switching names the device and nothing else");
            f.playerStatus = 204;
            f.now += SpotCore.OPEN_MS;
            c.tick();
            check(c.view().now == null && SpotFace.of(c.view(), f.now).title.equals("NOTHING PLAYING"), "204 is nothing playing");
            c.visible(false);
            check(c.view().cover == null && c.view().devices == null, "off screen the cover is let go");

            section("2.55 tokens");
            f.playerStatus = 200;
            f.stale = 1;
            f.token = "{\"access_token\":\"access-2\",\"refresh_token\":\"refresh-token-number-two\",\"expires_in\":3600}";
            f.now += SpotCore.CLOSED_MS;
            c.visible(true);
            c.tick();
            check(f.count("POST /token") == 2 && c.view().now != null, "a 401 renews once and asks again");
            check(store.load().refresh.equals("refresh-token-number-two"), "a new refresh token is stored at once");
            f.now += 3600_000;
            f.tokenStatus = 400;
            f.error = "{\"error\":\"invalid_grant\"}";
            c.tick();
            check(store.load() == null && !c.signedIn() && c.view().revoked && SpotFace.of(c.view(), f.now).title.equals("SPOTIFY SIGNED THIS TV OUT"), "signed out by Spotify");
        }
    }

    private static SpotCore ready(Fake f) throws IOException {
        SpotCore c = f.core(tempStore());
        c.signIn(CLIENT, REFRESH);
        c.visible(true);
        return c;
    }

    private static void errors() throws IOException {
        section("2.55 when Spotify says no");
        try (Fake f = new Fake()) {
            SpotCore c = ready(f);
            f.playerStatus = 403;
            c.tick();
            check(c.view().problem == SpotCore.FORBIDDEN && SpotFace.of(c.view(), f.now).message.contains("PREMIUM"), "403");
            f.playerStatus = 429;
            f.retry = "90";
            f.now += SpotCore.FORBIDDEN_MS;
            c.tick();
            int asked = f.asked.size();
            f.now += 89_000;
            c.tick();
            c.toggle();
            check(c.view().problem == SpotCore.WAIT && f.asked.size() == asked && SpotFace.of(c.view(), f.now).message.contains("1 SECONDS"), "429: nothing is sent until Retry-After is over");
            f.retry = null;
            f.playerStatus = 200;
            f.now += 1000;
            c.tick();
            check(c.view().problem == SpotCore.OK, "then it carries on");
            f.keyStatus = 404;
            f.error = "{\"error\":{\"reason\":\"NO_ACTIVE_DEVICE\"}}";
            c.toggle();
            check(c.view().problem == SpotCore.NO_DEVICE, "404 on a key: no active device");
            f.playerStatus = 500;
            f.keyStatus = 204;
            c.open(true);
            f.now += 10_000;
            c.tick();
            check(c.view().problem == SpotCore.DOWN, "500");
        }
        SpotCore c = new SpotCore(tempStore(), (m, u, b, t, body, max) -> SpotWire.Answer.none(), Runnable::run, () -> 5000, new SpotCore.Host() {
            @Override public void changed() {}
            @Override public void later(Runnable r, long ms) {}
            @Override public Object decode(byte[] picture) { return null; }
        });
        c.signIn(CLIENT, REFRESH);
        c.visible(true);
        c.tick();
        check(c.view().problem == SpotCore.OFFLINE && c.signedIn() && SpotFace.of(c.view(), 5000).message.equals("NO INTERNET"), "no internet keeps the sign in");
    }

    private static void store() throws IOException {
        section("2.55 the sign in file");
        SpotStore s = tempStore();
        check(s.load() == null && !s.save("abc", REFRESH) && !s.save(CLIENT, "has a space in it and more"), "bad shapes are not saved");
        check(s.save(CLIENT, REFRESH) && s.load().clientId.equals(CLIENT) && s.load().refresh.equals(REFRESH), "saved and read");
        s.clear();
        check(s.load() == null, "SIGN OUT deletes it");
    }

    private static String source(String name) throws IOException {
        return new String(Files.readAllBytes(new File(System.getProperty("deck.src"), name).toPath()), StandardCharsets.UTF_8);
    }

    private static void guards() throws IOException {
        section("2.55 guards");
        boolean quiet = true;
        for (String f : new String[]{"SpotCore", "SpotStore", "SpotWire", "SpotModel", "SpotTile", "SpotFace", "SpotArt"}) {
            String s = source(f + ".java");
            quiet &= !s.contains("Log.") && !s.contains("LinkLog") && !s.contains("System.out");
        }
        check(quiet, "no log in anything that sees a token or a name");
        boolean tiles = true;
        for (int s = 0; s < CcModel.COUNT; s++) for (CcModel.Tile t : CcModel.defaults(s)) tiles &= !t.id.equals("x.tile");
        check(tiles, "the row is not one of CcModel's tiles, so saved layouts are as they were");
        String menu = source("QuickMenu.java");
        check(menu.indexOf("if (t.id.equals(\"n.header\")) addNotes();") < menu.indexOf("new Item(K_EXTRA)"), "it comes after every saved tile");
        String pkg = source("../../../../tools/build.sh");
        check(pkg.contains("! -name 'Spot*.java'") && pkg.contains("assets/spotify"), "the public build leaves it out");
    }
}
