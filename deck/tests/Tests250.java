package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** 2.50: a zip sent from the phone, and the order of the Windows beacon. Nothing here ran on a TV. */
final class Tests250 {
    private Tests250() {}

    static void run() throws Exception {
        kinds();
        names();
        installs();
        refusals();
        replaced();
        socket();
        beacon();
    }

    private static String kind(String... names) { return ZipKind.detect(Arrays.asList(names)); }

    private static void kinds() {
        section("2.50 what a zip is");
        check(kind("p/pack.json", "p/move.wav").equals("sound") && kind("a.wav", "b.ogg", "readme.txt").equals("sound"), "sounds");
        check(kind("wallpaper.json", "a.png").equals("wallpaper") && kind("x/loop.mp4").equals("wallpaper"), "wallpapers");
        check(kind("com.netflix.ninja.png", "i/com.google.android.youtube.tv.webp", "__MACOSX/._x", ".DS_Store").equals("icon"), "icons, Mac extras not counted");
        check(kind("sky.png").isEmpty() && kind("readme.txt").isEmpty() && kind("pack.json", "wallpaper.json").isEmpty() && kind().isEmpty(), "unclear stays unclear");
        check(ZipKind.packageImage("com.a.b.png") && !ZipKind.packageImage("layer.1.png") && !ZipKind.packageImage("sky.png") && !ZipKind.packageImage(null), "package names");
        check(ZipKind.onlyZips(Arrays.asList("a.zip", "readme.txt")) && !ZipKind.onlyZips(Arrays.asList("a.zip", "b.wav")) && !ZipKind.onlyZips(Arrays.asList("x.txt")), "zips inside");
    }

    private static void names() {
        section("2.50 the zip's name");
        check(ZipRoute.baseName("Steam-Visor-UI.zip").equals("Steam-Visor-UI") && ZipRoute.baseName("My%20Pack.zip").equals("My Pack"), "decoded, without .zip");
        for (String bad : new String[]{"..%2F..%2Fetc%2Fpasswd.zip", "%2e%2e", "%2Fsdcard%2Fx.zip", "C%3A%5Cx.zip", "%00%2f", ".hidden.zip", "%zz", "", null, "%0d%0a.zip"}) {
            String n = ZipRoute.baseName(bad);
            check(!n.isEmpty() && !n.startsWith(".") && n.indexOf('/') < 0 && n.indexOf('\\') < 0 && n.indexOf('\0') < 0 && n.indexOf('\n') < 0 && !n.contains(".."), "safe name from " + bad + " = " + n);
        }
        check(ZipRoute.baseName("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa.zip").length() <= 40, "a long name is cut");
    }

    private static final class Fake implements ZipRoute.Host {
        final File base;
        long free = 1L << 40;
        String kind, name;
        boolean use;
        Fake() throws IOException { base = Files.createTempDirectory("deck250").toFile(); }
        @Override public File base() { return base; }
        @Override public long free() { return free; }
        @Override public void installed(String k, String n, boolean u) { kind = k; name = n; use = u; }
        int leftovers() {
            String[] l = new File(base, ZipRoute.INCOMING).list();
            return l == null ? 0 : l.length;
        }
    }

    static byte[] zip(String... names) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (String n : names) {
                ZipEntry e = new ZipEntry(n);
                e.setTime(0);
                z.putNextEntry(e);
                if (!n.endsWith("/")) z.write(n.getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    private static NoteHttp.Head head(long len, String name, String kind, boolean use) {
        NoteHttp.Head h = new NoteHttp.Head();
        h.method = "PUT";
        h.path = "/zip";
        h.contentLength = len;
        if (name != null) h.headers.put("x-zip-name", name);
        if (kind != null) h.headers.put("x-zip-kind", kind);
        if (use) h.headers.put("x-zip-use", "1");
        return h;
    }

    private static PackRoutes.Reply send(Fake f, byte[] body, String name, String kind, boolean use) {
        return ZipRoute.handle(f, head(body.length, name, kind, use), new ByteArrayInputStream(body));
    }

    private static String code(PackRoutes.Reply r) throws Exception { return new JSONObject(r.json).optString("code"); }

    private static boolean is(PackRoutes.Reply r, int status, String code) throws Exception { return r.status == status && code(r).equals(code); }

    private static void installs() throws Exception {
        section("2.50 a sent zip is installed");
        Fake f = new Fake();
        PackRoutes.Reply r = send(f, zip("My Pack/", "My Pack/move.wav", "My Pack/select.wav", "My Pack/pack.json"), "x.zip", null, true);
        JSONObject o = new JSONObject(r.json);
        check(r.status == 200 && o.getBoolean("ok") && o.getString("kind").equals("sound") && o.getBoolean("used") && o.getInt("review") == 0, "sounds: " + r.json);
        check(o.getInt("files") == 3 && f.kind.equals("sound") && f.name.equals(o.getString("name")) && f.use, "three files, and the TV is told");
        check(new File(f.base, "soundpacks/" + f.name + "/move.wav").isFile() && f.leftovers() == 0, "unpacked, and the zip is gone");

        r = send(f, zip("com.netflix.ninja.png", "com.spotify.tv.android.png"), "Neon%20Icons.zip", "auto", false);
        o = new JSONObject(r.json);
        check(r.status == 200 && o.getString("kind").equals("icon") && o.getString("name").equals("Neon Icons") && !o.getBoolean("used") && !f.use, "icons at the root take the zip's name: " + r.json);

        r = send(f, zip("sky.png"), "sky.zip", null, false);
        check(is(r, 422, "kind") && f.leftovers() == 0, "unclear asks which kind");
        r = send(f, zip("sky.png"), "sky.zip", "wallpaper", false);
        check(r.status == 200 && new File(f.base, "wallpapers/sky/sky.png").isFile(), "and then installs: " + r.json);

        r = send(f, zip("pack.json", "thud.wav", "zap.wav"), "odd.zip", null, true);
        o = new JSONObject(r.json);
        int found = SoundMap.resolve("odd", SmartPacks.files(new File(f.base, "soundpacks/odd")), SmartPacks.json(new File(f.base, "soundpacks/odd"))).found();
        check(r.status == 200 && o.getInt("review") == (SmartPacks.needs(new File(f.base, "soundpacks/odd")) ? SoundMap.EVENTS.length - found : 0), "review counts the sounds still to pick: " + r.json);
    }

    private static void refusals() throws Exception {
        section("2.50 what is refused, with nothing left behind");
        Fake f = new Fake();
        byte[] good = zip("move.wav");
        check(is(send(f, "hello there".getBytes(StandardCharsets.UTF_8), "a.zip", null, false), 415, "not_zip"), "not a zip");
        check(is(send(f, new byte[]{'P', 'K'}, "a.zip", null, false), 415, "not_zip"), "two bytes");
        check(is(ZipRoute.handle(f, head(-1, "a", null, false), new ByteArrayInputStream(good)), 411, "no_length"), "no length");
        check(is(ZipRoute.handle(f, head(ZipRoute.MAX_ANY + 1, "a", null, false), new ByteArrayInputStream(new byte[0])), 413, "too_big"), "over every cap");
        check(is(ZipRoute.handle(f, head(PackZip.SOUND.maxZip + 1, "a", "sound", false), new ByteArrayInputStream(new byte[0])), 413, "too_big"), "over the sound cap");
        check(is(send(f, good, "a.zip", "apk", false), 400, "bad_kind"), "unknown kind");
        NoteHttp.Head post = head(good.length, "a", null, false);
        post.method = "POST";
        check(is(ZipRoute.handle(f, post, new ByteArrayInputStream(good)), 405, "method"), "only PUT");
        check(is(ZipRoute.handle(f, head(good.length + 10, "a", null, false), new ByteArrayInputStream(good)), 400, "cut") && f.leftovers() == 0, "cut off");
        InputStream stall = new InputStream() {
            int at;
            @Override public int read() throws IOException { throw new SocketTimeoutException(); }
            @Override public int read(byte[] b, int off, int len) throws IOException {
                if (at >= 10) throw new SocketTimeoutException();
                int n = Math.min(len, 10 - at);
                System.arraycopy(good, at, b, off, n);
                at += n;
                return n;
            }
        };
        check(is(ZipRoute.handle(f, head(good.length, "a", null, false), stall), 400, "cut") && f.leftovers() == 0, "stalled");
        f.free = ZipRoute.SPARE;
        check(is(send(f, good, "a.zip", null, false), 507, "space"), "no space");
        f.free = 1L << 40;

        PackRoutes.Reply r = send(f, zip("a.zip", "b.zip"), "z.zip", null, false);
        check(is(r, 415, "install") && r.json.contains("ZIPS INSIDE"), "zips inside");
        r = send(f, zip("readme.txt"), "z.zip", "sound", false);
        check(is(r, 415, "install") && r.json.contains("NO SOUND FILES"), "no sounds: " + r.json);
        r = send(f, zip("../../evil.wav"), "z.zip", "sound", false);
        check(is(r, 415, "install") && !new File(f.base.getParentFile(), "evil.wav").exists() && !new File(f.base, "evil.wav").exists(), "a path out of the folder: " + r.json);
        r = send(f, zip("move.wav"), "vl-abc.zip", "sound", false);
        check(is(r, 415, "install") && !new File(f.base, "soundpacks/vl-abc").exists(), "preset folder names are kept: " + r.json);

        byte[] locked = good.clone();
        for (int i = 0; i + 10 < locked.length; i++) {
            if (locked[i] == 'P' && locked[i + 1] == 'K' && locked[i + 2] == 1 && locked[i + 3] == 2) locked[i + 8] |= 1;
        }
        r = send(f, locked, "l.zip", null, false);
        check(is(r, 415, "install") && r.json.contains("PASSWORD"), "a password: " + r.json);
        byte[] empty = new byte[22];
        empty[0] = 'P'; empty[1] = 'K'; empty[2] = 5; empty[3] = 6;
        r = send(f, empty, "e.zip", null, false);
        check(is(r, 415, "install") && r.json.contains("EMPTY"), "empty: " + r.json);
        check(f.leftovers() == 0 && f.kind == null, "nothing left, and the TV was never told");

        Fake two = new Fake();
        final PackRoutes.Reply[] second = new PackRoutes.Reply[1];
        InputStream during = new ByteArrayInputStream(good) {
            @Override public synchronized int read(byte[] b, int off, int len) {
                if (second[0] == null) second[0] = send(two, good, "b.zip", null, false);
                return super.read(b, off, len);
            }
        };
        r = ZipRoute.handle(f, head(good.length, "a", null, false), during);
        check(r.status == 200 && second[0] != null && is(second[0], 409, "busy"), "one zip at a time");
        check(send(two, good, "b.zip", null, false).status == 200, "and free again afterwards");
    }

    private static void replaced() throws Exception {
        section("2.50 sending over what is there");
        Fake f = new Fake();
        File packs = new File(f.base, "soundpacks");
        packs.mkdirs();
        try (OutputStream o = new FileOutputStream(new File(packs, "mine.zip"))) {
            o.write(zip("Mine/move.wav"));
        }
        PackZip.scan(packs);
        PackRoutes.Reply r = send(f, zip("Mine/move.wav", "Mine/back.wav"), "new.zip", null, false);
        check(r.status == 200 && new File(packs, "Mine/back.wav").isFile(), "replaced: " + r.json);
        check(PackZip.scan(packs).isEmpty() && new File(packs, "Mine/back.wav").isFile(), "the older dropped zip does not undo it");

        byte[] odd = zip("thud.wav", "zap.wav");
        send(f, odd, "odd.zip", null, false);
        File pack = new File(packs, "odd");
        SmartReview review = SmartPacks.review(pack);
        review.select(SoundMap.MOVE, 1);
        check(SmartPacks.save(pack, review), "picked on the TV");
        String picked = SmartPacks.json(pack);
        send(f, odd, "odd.zip", null, false);
        check(picked.equals(SmartPacks.json(pack)), "the same zip sent again keeps the picks");
    }

    private static void socket() throws Exception {
        section("2.50 over a real socket");
        Fake f = new Fake();
        byte[] body = zip("Net/move.wav");
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            Thread server = new Thread(() -> {
                try (Socket c = s.accept()) {
                    InputStream in = c.getInputStream();
                    StringBuilder b = new StringBuilder();
                    int ch;
                    while (b.indexOf("\r\n\r\n") < 0 && (ch = in.read()) >= 0) b.append((char) ch);
                    NoteHttp.Head h = NoteHttp.parseHead(b.substring(0, b.length() - 4));
                    PackRoutes.Reply r = ZipRoute.handle(f, h, in);
                    c.getOutputStream().write(NoteHttp.response(r.status, r.json).getBytes(StandardCharsets.UTF_8));
                } catch (IOException ignored) {
                    // the check below fails
                }
            });
            server.start();
            ByteArrayOutputStream got = new ByteArrayOutputStream();
            try (Socket c = new Socket("127.0.0.1", s.getLocalPort())) {
                c.getOutputStream().write(("PUT /zip HTTP/1.1\r\nContent-Length: " + body.length + "\r\nX-Zip-Name: net.zip\r\nX-Zip-Use: 1\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                c.getOutputStream().write(body);
                byte[] buf = new byte[1024];
                int n;
                while ((n = c.getInputStream().read(buf)) > 0) got.write(buf, 0, n);
            }
            server.join(5000);
            String all = got.toString("UTF-8");
            check(all.startsWith("HTTP/1.1 200 ") && all.contains("\"name\":\"Net\"") && f.use, "sent, installed and answered: " + all.substring(all.indexOf("\r\n\r\n") + 4));
        }
        check(NoteHttp.response(422, "{}").startsWith("HTTP/1.1 422 Unprocessable Content"), "422 has its name");
        PackStore st = new PackStore(new File(f.base, "packs"), new File(f.base, "soundpacks"), new File(f.base, "icons"), new File(f.base, "wallpapers"));
        check(new JSONObject(PackRoutes.state(st, "", true)).getInt("zip") == 1 && !new JSONObject(PackRoutes.state(st, "")).has("zip"), "GET /packs says when the TV takes zips");
    }

    private static void beacon() throws Exception {
        section("2.50 the order of the Windows beacon");
        MiceBeaconPlan p = new MiceBeaconPlan();
        MiceBeaconPlan.Do d = p.start();
        check(d.what == MiceBeaconPlan.ARM && d.afterMs == 0 && p.take().isEmpty(), "first: name, sink info and element");
        d = p.elementSet(d.turn);
        check(d.what == MiceBeaconPlan.SEARCH && d.afterMs == 0, "then a search, which is what puts the element on the air");
        d = p.searchStarted(d.turn);
        check(d.what == MiceBeaconPlan.LOOK && d.afterMs == MiceBeaconPlan.LOOK_MS && p.take().equals(Arrays.asList("ON searching")), "ON once the search was accepted");
        d = p.looked(d.turn, MiceBeaconPlan.SEARCHING);
        check(d.what == MiceBeaconPlan.LOOK && p.take().isEmpty(), "a running search is left alone, so the element stays on the air");
        d = p.looked(d.turn, MiceBeaconPlan.STOPPED);
        check(d.what == MiceBeaconPlan.LOOK, "one look at a stopped search waits: a computer may be joining");
        d = p.looked(d.turn, MiceBeaconPlan.JOINED);
        d = p.looked(d.turn, MiceBeaconPlan.JOINED);
        check(d.what == MiceBeaconPlan.LOOK, "no search while a computer is joined over Wi-Fi Direct");
        d = p.looked(p.looked(d.turn, MiceBeaconPlan.STOPPED).turn, MiceBeaconPlan.STOPPED);
        check(d.what == MiceBeaconPlan.ARM && d.afterMs == 0, "a search that stays stopped starts again, everything first");
        d = p.searchStarted(p.elementSet(d.turn).turn);
        check(d.what == MiceBeaconPlan.LOOK && p.take().isEmpty(), "and nothing is said twice");

        int before = d.turn;
        d = p.pause();
        check(d.what == MiceBeaconPlan.QUIET, "PAUSE stops searching");
        check(p.searchStarted(before).what == MiceBeaconPlan.NONE && p.looked(before, MiceBeaconPlan.STOPPED).what == MiceBeaconPlan.NONE
                && p.elementSet(before).what == MiceBeaconPlan.NONE && p.take().isEmpty(), "an answer from before the pause starts nothing");
        d = p.resume();
        check(d.what == MiceBeaconPlan.ARM && d.afterMs == MiceBeaconPlan.AGAIN_MS && d.turn != before && p.resume().what == MiceBeaconPlan.NONE, "RESUME starts over, once");
        check(p.searchStarted(before).what == MiceBeaconPlan.NONE, "still nothing from before");

        p = new MiceBeaconPlan();
        d = p.start();
        p.nameRefused(0);
        p.sinkRefused(2);
        d = p.elementRefused(d.turn, 0);
        List<String> said = p.take();
        check(said.equals(Arrays.asList("failed name (code 0)", "failed sink info (code 2)", "failed vendor element (code 0)", MiceBeaconPlan.REFUSED + "0)")), "each failed step with its code: " + said);
        check(d.what == MiceBeaconPlan.ARM && d.afterMs == MiceBeaconPlan.ARM_MS, "a refused element is tried again in a minute, with no search");
        p.nameRefused(0);
        p.elementRefused(d.turn, 0);
        check(p.take().isEmpty(), "and said only once");
        d = p.searchRefused(p.elementSet(d.turn).turn, 2);
        check(d.what == MiceBeaconPlan.ARM && d.afterMs == MiceBeaconPlan.RETRY_MS && p.take().equals(Arrays.asList("failed search (code 2)", "NO WI-FI DIRECT IS BUSY OR OFF (CODE 2)")), "a refused search is retried");
        p.searchStarted(d.turn);
        check(p.take().equals(Arrays.asList("ON searching")), "and ON is said again when it works");

        MiceDirect m = MiceDirect.parse(MiceDirect.line("192.168.137.1", 0, "-NOLAG- \u00e9"));
        check(m != null && m.ip.equals("192.168.137.1") && m.port == 7236 && m.name.equals("-NOLAG- \u00e9"), "a joined computer: address, the usual port and its name");
        check(MiceDirect.parse(MiceDirect.line("10.0.0.4", 7000, null)).port == 7000, "a port of its own");
        for (String bad : new String[] { null, "", "ON searching", "GROUP", "GROUP 8.8.8.8 7236 x", "GROUP 192.168.1.300 7236 x", "GROUP deck.local 7236 x", "GROUP 192.168.1.2 0 x", "GROUP 192.168.1.2 70000 x", "GROUP 192.168.1.2 7236" })
            check(MiceDirect.parse(bad) == null, "not a joined computer: " + bad);
        check("192.168.49.7".equals(MiceDirect.neighbour("192.168.49.9 FAILED\n192.168.49.7 lladdr 12:a5:1d:44:e0:85 REACHABLE\n")) && MiceDirect.neighbour("") == null && MiceDirect.neighbour("ip: permission denied\n") == null, "the neighbour list, when the TV runs the group");

        byte[] bare = hex("00000001" + "67640c1facb280a00b72" + "00000165b804"), told = hex("00000001" + "67640c1facb280a00b7403c2211960" + "00000165b804");
        check(Arrays.equals(H264Sps.patch(bare, bare.length), told), "a stream that does not say so is told that no picture is out of order (checked with ffmpeg)");
        check(H264Sps.patch(told, told.length) == null, "one that says it itself is left alone");
        byte[] main = bare.clone();
        main[6] = 0;
        check(H264Sps.patch(main, main.length) == null, "a profile that may reorder is left alone");
        check(H264Sps.patch(hex("0000000167"), 5) == null && H264Sps.patch(hex("0000000141aabb"), 7) == null && H264Sps.patch(new byte[0], 0) == null, "nothing to read, nothing changed");
        java.util.Random rnd = new java.util.Random(5);
        boolean calm = true;
        for (int i = 0; i < 20000; i++) {
            byte[] x = bare.clone();
            for (int k = 0; k < 3; k++) x[5 + rnd.nextInt(x.length - 5)] = (byte) rnd.nextInt(256);
            try { H264Sps.patch(x, 5 + rnd.nextInt(x.length - 4)); } catch (RuntimeException e) { calm = false; }
        }
        check(calm, "a broken stream never throws");
        check(MiceReport.text(10000, 300, 290, 5_000_000, 2, 3, 41, 90).equals("30 pictures a second in, 29 out, 4.0 Mbit, 2 gaps, up to 3 waiting, decoder 41 ms (worst 90)"), "the line about a running cast");
        check(LookPlan.castInterval(0) == 3000 && LookPlan.castInterval(100) == 3000 && LookPlan.castInterval(580) == 11600 && LookPlan.castInterval(5000) == 15000, "a slow look at the cast is rare");

        String src = System.getProperty("deck.src", "");
        String all = new String(Files.readAllBytes(new File(src, "MiceShellContext.java").toPath()), StandardCharsets.UTF_8);
        check(all.contains("getOpPackageName") && all.contains("getAttributionSource") && all.contains("SDK_INT >= 31"), "the caller says com.android.shell in every way the Wi-Fi service asks");
        String helper = new String(Files.readAllBytes(new File(src, "MiceBeacon.java").toPath()), StandardCharsets.UTF_8);
        check(!helper.contains("startListening") && helper.contains("requestDiscoveryState"), "the helper never listens without a search");
    }

    private static byte[] hex(String h) {
        byte[] b = new byte[h.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(h.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
