package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** 2.63 PLAY ON TV: what the phone may send, the players, the card's states, the test clip and its little server. */
final class Tests263 {
    private Tests263() {}

    static void run() {
        try {
            addresses();
            types();
            sites();
            body();
            players();
            desk();
            clip();
            guards();
        } catch (Exception e) {
            check(false, "Tests263 " + e);
        }
    }

    private static InetAddress ip(String s) throws UnknownHostException { return InetAddress.getByName(s); }

    /** Names as a made up home network knows them. Numbers go through as they are. */
    private static final PtvWire.Names NAMES = host -> {
        if (host.equals("phone.local")) return new InetAddress[]{ip("192.168.1.20")};
        if (host.equals("nas.local")) return new InetAddress[]{ip("192.168.1.9")};
        if (host.equals("example.com")) return new InetAddress[]{ip("93.184.216.34")};
        if (host.equals("both.test")) return new InetAddress[]{ip("93.184.216.34"), ip("192.168.1.1")};
        if (host.equals("localhost")) return new InetAddress[]{ip("127.0.0.1")};
        if (host.matches("[0-9.]+") || host.contains(":")) return new InetAddress[]{ip(host)};
        throw new UnknownHostException(host);
    };

    private static boolean ok(String s) throws Exception {
        PtvWire.Url u = PtvWire.url(s);
        return u != null && PtvWire.reachable(u, ip("192.168.1.20"), NAMES);
    }

    private static void addresses() throws Exception {
        section("2.63 play on TV: which addresses");
        for (String s : new String[]{"http://192.168.1.20:4000/ab/c.mp4", "http://phone.local/x", "http://example.com/a.mkv",
                "https://example.com:443/a?b=1#c", "HTTP://Example.COM/A.mp4", "https://192.168.1.9/x", "http://93.184.216.34/v"}) {
            check(ok(s), "may play " + s);
        }
        for (String s : new String[]{"http://192.168.1.1/x", "http://nas.local/x", "http://10.0.0.2/", "http://172.16.0.1/", "http://169.254.1.1/",
                "http://127.0.0.1/", "https://localhost/", "http://0.0.0.0/", "http://224.0.0.1/", "http://[::1]/", "http://[fe80::1]/",
                "http://[fd00::2]/", "http://both.test/", "http://nowhere.test/", "ftp://example.com/a", "file:///sdcard/a.mp4",
                "content://x/y", "intent://x", "javascript:alert(1)", "http://", "http:///x", "http://user@example.com/",
                "http://192.168.1.20@192.168.1.1/", "http://2130706433/", "http://0x7f.0.0.1/", "http://127.1/", "http://0177.0.0.1/",
                "http://example.com:99999/", "http://example.com:x/", "http://exa mple.com/", "http://example.com/a b",
                "http://example.com/a\nb", "http://example.com\\@192.168.1.1/", "http://example.com/\u202e", "http://exa%41mple.com/"}) {
            check(!ok(s), "refused " + s.replace('\n', '~'));
        }
        String at = "http://example.com/";
        StringBuilder long1 = new StringBuilder(at);
        while (long1.length() < 2000) long1.append('a');
        check(PtvWire.url(long1.toString()) != null && PtvWire.url(long1 + "a") == null, "2000 characters and no more");
        check(PtvWire.url("HTTPS://Example.COM/A?B=C").text.equals("https://example.com/A?B=C"), "scheme and host in small letters only");
    }

    private static void types() {
        section("2.63 play on TV: type and title");
        PtvWire.Url u = PtvWire.url("http://example.com/films/One.MKV?x=.mp4");
        check("video/x-matroska".equals(PtvWire.type("", u)) && "video/x-matroska".equals(PtvWire.type("application/octet-stream", u)),
                "no type: the file name says");
        check(PtvWire.HLS.equals(PtvWire.type("application/vnd.apple.mpegurl", u)) && PtvWire.HLS.equals(PtvWire.type("Application/X-MpegURL", u))
                && PtvWire.HLS.equals(PtvWire.type("", PtvWire.url("http://example.com/a.m3u8"))), "one spelling for HLS");
        check("video/mp4".equals(PtvWire.type("Video/MP4; codecs=avc1", u)), "parameters cut, small letters");
        check("video/*".equals(PtvWire.type("", PtvWire.url("https://example.com/stream?id=4"))), "no hint at all");
        check(PtvWire.type("text/html", u) == null && PtvWire.type("audio/mpeg", u) == null && PtvWire.type("video/mp4 x", u) == null
                && PtvWire.type("video/", u) == null, "not a video");
        check(PtvWire.title("  A\nfilm\u0000 \u202e name \u2028x ").equals("A film name x"), "one plain line");
        check(PtvWire.title(new String(new char[300]).replace('\0', 'a')).length() == 200, "200 characters");
        String wide = new String(new char[199]).replace('\0', 'a') + "\ud83d\ude00";
        check(PtvWire.title(wide).length() == 199, "an emoji is not cut in half");
    }

    private static String site(String s) {
        PtvWire.Site x = PtvWire.site(PtvWire.url(s), 0);
        return x == null ? null : x.name + " " + x.url;
    }

    private static void sites() {
        section("2.63 play on TV: YouTube and Twitch links");
        String watch = "YOUTUBE https://www.youtube.com/watch?v=dQw4w9WgXcQ";
        check(watch.equals(site("https://youtu.be/dQw4w9WgXcQ?si=abc")), "youtu.be");
        check(watch.equals(site("https://youtube.com/shorts/dQw4w9WgXcQ")) && watch.equals(site("https://www.youtube.com/live/dQw4w9WgXcQ?feature=share")),
                "shorts and live");
        check(watch.equals(site("https://m.youtube.com/watch?app=desktop&v=dQw4w9WgXcQ")), "m.youtube.com");
        check((watch + "&list=PL123&t=1m30s").equals(site("https://youtu.be/dQw4w9WgXcQ?list=PL123&t=1m30s")), "list and time stay");
        check((watch + "&t=12").equals("YOUTUBE " + PtvWire.site(PtvWire.url("https://youtu.be/dQw4w9WgXcQ"), 12500).url), "the phone's position");
        check("YOUTUBE https://www.youtube.com/@someone".equals(site("https://youtube.com/@someone")), "another page stays itself");
        check("TWITCH https://www.twitch.tv/somebody".equals(site("https://m.twitch.tv/somebody"))
                && "TWITCH https://clips.twitch.tv/Abc".equals(site("https://clips.twitch.tv/Abc")), "Twitch");
        check(site("https://youtube.com.example.com/watch?v=dQw4w9WgXcQ") == null && site("https://notyoutube.com/") == null
                && site("https://example.com/?u=youtu.be") == null, "look-alikes are not the site");
    }

    private static String read(String body, PtvWire.Item out) throws Exception {
        return PtvWire.read(body, ip("192.168.1.20"), NAMES, out);
    }

    private static void body() throws Exception {
        section("2.63 play on TV: the body");
        PtvWire.Item i = new PtvWire.Item();
        check(read("{\"v\":1,\"url\":\"http:\\/\\/192.168.1.20:5000\\/r\\/a.mp4\",\"title\":\"T\",\"type\":\"video/mp4\",\"player\":\"\"}", i) == null
                && i.url.equals("http://192.168.1.20:5000/r/a.mp4") && i.type.equals("video/mp4") && i.title.equals("T") && i.site == null, "a phone file");
        i = new PtvWire.Item();
        check(read("{\"v\":1,\"url\":\"https://youtu.be/dQw4w9WgXcQ\",\"type\":\"text/html\",\"pos\":-5}", i) == null && i.site != null && i.pos == 0,
                "a site link needs no type");
        String[][] bad = {{"nope", "request"}, {"{}", "version"}, {"{\"v\":2,\"url\":\"http://example.com/\"}", "version"},
                {"{\"v\":1}", "url"}, {"{\"v\":1,\"url\":5}", "url"}, {"{\"v\":1,\"url\":\"ftp://example.com/\"}", "url"},
                {"{\"v\":1,\"url\":\"http://192.168.1.1/a.mp4\"}", "host"}, {"{\"v\":1,\"url\":\"http://example.com/a\",\"type\":\"text/html\"}", "type"},
                {"{\"v\":1,\"url\":\"http://example.com/a\",\"title\":3}", "request"}, {"{\"v\":1,\"url\":\"http://example.com/a\",\"pos\":\"1\"}", "request"},
                {"{\"v\":1,\"url\":\"http://example.com/a\",\"player\":\"a b;c\"}", "player"}};
        for (String[] b : bad) check(b[1].equals(read(b[0], new PtvWire.Item())), "400 " + b[1] + " for " + b[0]);
    }

    private static PtvList.Found found(String pkg, String label) { return new PtvList.Found(pkg, pkg + ".Play", label, true); }

    private static void players() {
        section("2.63 play on TV: which players, and what they are told");
        List<PtvList.App> l = PtvList.order(Arrays.asList(found("z.player", "zplay"), found(PtvList.NOVA, "Nova Video Player"), found("com.web.browser", "Web"),
                found("a.player", "A\u202e Play"), found(PtvList.MX, "MX Player"), found(PtvList.VLC, "VLC for Android"), found(PtvList.VLC, "VLC again"),
                found("com.nokoding.deck", "Visor"), found("com.google.android.tv.frameworkpackagestubs", "Stub"),
                new PtvList.Found("off.player", "x", "Off", false)), new HashSet<>(Arrays.asList("com.web.browser", PtvList.VLC)), "com.nokoding.deck");
        StringBuilder s = new StringBuilder();
        for (PtvList.App a : l) s.append(a.name).append('|');
        check(s.toString().equals("MX PLAYER|NOVA|VLC|A  Play|zplay|"), "known first, no browser, no Visor, no stand in: " + s);
        Map<String, Object> vlc = PtvList.extras(PtvList.VLC, "T", 90000), mx = PtvList.extras(PtvList.MX, "T", 90000);
        check(vlc.get("title").equals("T") && vlc.get("position").equals(90000L) && !vlc.containsKey("secure_uri"), "VLC: a long position");
        check(mx.get("position").equals(90000) && Boolean.TRUE.equals(mx.get("secure_uri")), "MX: an int, address kept out of its box");
        check(PtvList.extras(PtvList.NOVA, "", 0).isEmpty(), "nothing to say, nothing put");
    }

    /** A TV made of fields. */
    static final class Tv implements PtvDesk.Host {
        final List<PtvList.App> all = new ArrayList<>();
        String chosen = "", blocker = "", log = "";
        boolean show = true, opens = true, site = true, smart;
        String siteChosen = "";

        Tv(String... pkgs) { for (String p : pkgs) all.add(new PtvList.App(p, p + ".P", p.equals(PtvList.VLC) ? "VLC" : "NOVA")); }

        @Override public List<PtvList.App> players(String type) {
            return type.equals(PtvWire.DASH) ? new ArrayList<>() : new ArrayList<>(all);
        }
        @Override public List<PtvList.App> siteApps(PtvWire.Site s) {
            List<PtvList.App> l = new ArrayList<>();
            if (site) l.add(new PtvList.App("yt", "yt.P", "YouTube"));
            if (site && smart) l.add(new PtvList.App("st", "st.P", "SmartTube"));
            return l;
        }
        @Override public String chosenSite(String s) { return siteChosen; }
        @Override public void chooseSite(String s, String v) { siteChosen = v; }
        @Override public String chosen() { return chosen; }
        @Override public void choose(String v) { chosen = v; }
        @Override public String blocker(String target) { return blocker; }
        @Override public boolean canShow() { return show; }
        @Override public boolean open(PtvDesk.Req r, Object from) { log += "open:" + r.app.pkg + ":" + r.type + " "; return opens; }
        @Override public void card(int id) { log += "card" + id + " "; }
        @Override public void offerStore(int id) { log += "store "; }
        @Override public void ended(PtvDesk.Req r) { log += r.state + " "; }
    }

    static PtvWire.Item item(String type, String player) {
        PtvWire.Item i = new PtvWire.Item();
        i.url = "http://example.com/a";
        i.type = type;
        i.player = player;
        return i;
    }

    private static PackRoutes.Reply send(PtvDesk d, String device, PtvWire.Item i, long now) { return d.submit(device, "A15", i, now); }

    static JSONObject json(String s) throws Exception { return new JSONObject(s); }

    private static void desk() throws Exception {
        section("2.63 play on TV: first time, remembering, and the answers");
        Tv tv = new Tv(PtvList.VLC, PtvList.NOVA);
        PtvDesk d = new PtvDesk(tv);
        PackRoutes.Reply r = send(d, "a", item("video/mp4", ""), 0);
        check(r.status == 202 && json(r.json).getString("state").equals("choosing") && tv.log.equals("card1 "), "first time: the list");
        check(send(d, "b", item("video/mp4", ""), 10).status == 503, "another phone while the card is up: busy");
        JSONObject s = json(d.status("a", tv.all, 20));
        check(s.getJSONObject("last").getString("state").equals("choosing") && s.getString("player").isEmpty() && !s.getBoolean("ask")
                && s.getJSONArray("players").getJSONObject(0).getString("package").equals(PtvList.VLC), "GET /play while choosing");
        check(!json(d.status("b", tv.all, 20)).has("last"), "a phone only sees its own request");
        d.pick(1, "not.there", this_, 30);
        check(tv.chosen.isEmpty() && d.card(1, 30) != null, "only a listed player can be picked");
        d.pick(1, PtvList.NOVA, this_, 30);
        s = json(d.status("a", tv.all, 40));
        check(tv.chosen.equals(PtvList.NOVA) && s.getJSONObject("last").getString("state").equals("opened")
                && s.getJSONObject("last").getString("player").equals("NOVA") && s.getString("player").equals(PtvList.NOVA), "picked and remembered");
        r = send(d, "a", item("video/mp4", ""), 50);
        check(r.status == 200 && json(r.json).getString("player").equals("NOVA") && json(r.json).getString("package").equals(PtvList.NOVA),
                "next time it just opens");
        r = send(d, "a", item("video/mp4", PtvList.VLC), 60);
        check(r.status == 200 && tv.chosen.equals(PtvList.VLC), "a player named by the phone is used and remembered");
        check(send(d, "a", item("video/mp4", "other.app"), 70).status == 400 && tv.chosen.equals(PtvList.VLC), "not one of the found: 400");
        tv.chosen = PtvDesk.ASK_EVERY;
        check(send(d, "a", item("video/mp4", ""), 80).status == 202, "ask every time");
        r = send(d, "a", item("video/mp4", PtvList.VLC), 90);
        check(r.status == 200 && tv.chosen.equals(PtvDesk.ASK_EVERY) && tv.log.contains("cancelled "), "a named player leaves ask every time, and ends the card before");
        tv.chosen = "gone.app";
        check(send(d, "a", item("video/mp4", ""), 100).status == 202, "the chosen player is gone: ask again");

        section("2.63 play on TV: what goes wrong");
        tv = new Tv(PtvList.VLC);
        d = new PtvDesk(tv);
        tv.show = false;
        r = send(d, "a", item("video/mp4", ""), 0);
        check(r.status == 503 && json(r.json).getString("error").equals("overlay") && tv.log.isEmpty(), "Android would refuse: say so");
        tv.show = true;
        tv.chosen = PtvList.VLC;
        tv.opens = false;
        r = send(d, "a", item("video/mp4", ""), 0);
        check(r.status == 500 && json(d.status("a", tv.all, 1)).getJSONObject("last").getString("error").equals("open"), "did not open");
        r = send(d, "a", item(PtvWire.DASH, ""), 2);
        check(r.status == 500 && tv.log.contains("open:" + PtvList.VLC + ":video/*"), "a type nobody names goes as video/*");
        tv = new Tv();
        d = new PtvDesk(tv);
        r = send(d, "a", item("video/mp4", ""), 0);
        check(r.status == 404 && json(r.json).getString("error").equals("noplayer") && json(r.json).getString("hint").equals("VLC")
                && tv.log.equals("store "), "no player: 404 and the store");
        PtvWire.Item yt = item("", "");
        yt.site = PtvWire.site(PtvWire.url("https://youtu.be/dQw4w9WgXcQ"), 0);
        r = send(d, "a", yt, 1);
        check(r.status == 200 && json(r.json).getString("player").equals("YouTube"), "a site link needs no player");
        tv.site = false;
        r = send(d, "a", yt, 2);
        check(r.status == 404 && json(r.json).getString("error").equals("noapp") && json(r.json).getString("hint").equals("YouTube"), "no app for it");

        section("2.63 play on TV: something is in front");
        tv = new Tv(PtvList.VLC);
        d = new PtvDesk(tv);
        tv.blocker = "game";
        r = send(d, "a", item("video/mp4", ""), 0);
        check(r.status == 409 && json(r.json).getString("state").equals("asking") && json(r.json).getString("why").equals("game")
                && !tv.log.contains("open"), "asks, opens nothing");
        check(d.agree(1, this_, 100) && d.card(1, 100).state.equals(PtvDesk.CHOOSING), "agreed with no player yet: the list on the same card");
        d.pick(1, PtvList.VLC, this_, 200);
        check(tv.log.contains("open:" + PtvList.VLC) && tv.log.split("card", -1).length == 2, "one card only");
        r = send(d, "a", item("video/mp4", ""), 300);
        check(r.status == 409 && !d.agree(2, this_, 400) && json(d.status("a", tv.all, 401)).getJSONObject("last").getString("state").equals("opened"),
                "agreed with a player: opens");
        send(d, "a", item("video/mp4", ""), 500);
        d.cancel(3, 600);
        check(json(d.status("a", tv.all, 601)).getJSONObject("last").getString("state").equals("cancelled"), "refused");
        send(d, "a", item("video/mp4", ""), 700);
        check(d.card(4, 700 + PtvDesk.CARD_MS) == null
                && json(d.status("a", tv.all, 701 + PtvDesk.CARD_MS)).getJSONObject("last").getString("state").equals("expired"), "runs out");
        send(d, "a", item("video/mp4", ""), 100_000);
        d.unseen(5, 100_000 + PtvDesk.SEEN_MS);
        check(json(d.status("a", tv.all, 120_000)).getJSONObject("last").getString("error").equals("card"), "a card Android never showed");
        send(d, "a", item("video/mp4", ""), 200_000);
        d.seen(6);
        d.unseen(6, 208_000);
        check(d.card(6, 208_000) != null, "a seen card stays");

        section("2.63 play on TV: PLAY TEST");
        tv = new Tv(PtvList.VLC);
        d = new PtvDesk(tv);
        tv.chosen = PtvList.VLC;
        tv.blocker = "game";
        int id = d.test(item("video/mp4", ""), 0);
        check(id > 0 && d.card(id, 1).state.equals(PtvDesk.CHOOSING), "always the list, never the question");
        tv.chosen = "keep.me";
        d.pick(id, PtvList.VLC, this_, 2);
        check(tv.chosen.equals("keep.me") && tv.log.contains("opened"), "and remembers nothing");
        check(new PtvDesk(new Tv()).test(item("video/mp4", ""), 0) == 0, "no player, no test");
    }

    private static final Object this_ = new Object();

    private static String get(PtvClipServer s, String request) throws Exception {
        int port = Integer.parseInt(s.url().split(":")[2].split("/")[0]);
        try (Socket x = new Socket("127.0.0.1", port)) {
            x.setSoTimeout(3000);
            x.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            InputStream in = x.getInputStream();
            byte[] b = new byte[4096];
            for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
            return o.toString("ISO-8859-1");
        }
    }

    private static void clip() throws Exception {
        section("2.63 play on TV: the test clip and its server");
        File f = new File(System.getProperty("deck.src"), "../../../../assets/castcheck/1080p30.h264");
        byte[] mp4 = PtvMp4.wrap(Files.readAllBytes(f.toPath()), 1920, 1080, 30, 10);
        String head = new String(mp4, 0, 2000, StandardCharsets.ISO_8859_1);
        check(head.startsWith("\0\0\0\u0018ftypisom") && head.contains("moov") && head.contains("avcC") && head.indexOf("moov") < 100,
                "an MP4 with its index in front");
        String copy = System.getProperty("deck.clipOut");
        if (copy != null) Files.write(new File(copy).toPath(), mp4);
        byte[] file = new byte[20000];
        for (int i = 0; i < file.length; i++) file[i] = (byte) ('a' + i % 26);
        try (PtvClipServer s = new PtvClipServer(file)) {
            String path = s.url().substring(s.url().indexOf('/', 7));
            check(s.url().startsWith("http://127.0.0.1:") && path.matches("/[0-9a-f]{24}/deck-test.mp4"), "loopback, random path");
            check(get(s, "GET /deck-test.mp4 HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 404") && s.asked() == 0, "another path: 404");
            check(get(s, "POST " + path + " HTTP/1.1\r\n\r\n").startsWith("HTTP/1.1 404"), "only GET and HEAD");
            String h = get(s, "HEAD " + path + " HTTP/1.1\r\n\r\n");
            check(h.startsWith("HTTP/1.1 200") && h.contains("Content-Length: 20000") && h.contains("Accept-Ranges: bytes") && h.endsWith("\r\n\r\n")
                    && s.percent() == 0, "HEAD: the size, no body");
            String p = get(s, "GET " + path + " HTTP/1.1\r\nRange: bytes=10-13\r\n\r\n");
            check(p.startsWith("HTTP/1.1 206") && p.contains("Content-Range: bytes 10-13/20000") && p.endsWith("\r\n\r\nklmn"), "a range");
            check(get(s, "GET " + path + " HTTP/1.1\r\nrange: bytes=-3\r\n\r\n").contains("bytes 19997-19999/20000"), "the end");
            check(get(s, "GET " + path + " HTTP/1.1\r\nRange: bytes=20000-\r\n\r\n").startsWith("HTTP/1.1 416"), "past the end");
            get(s, "GET " + path + " HTTP/1.1\r\n\r\n");
            Thread.sleep(100);
            check(s.percent() == 100 && s.asked() >= 5, "all of it was read");
        }
        check(PtvClipServer.range("bytes=0-", 10)[1] == 9 && PtvClipServer.range("bytes=5-99", 10)[1] == 9
                && PtvClipServer.range("junk", 10)[2] == 0 && PtvClipServer.range("bytes=-0", 10) == null, "ranges");
        check(PtvClipServer.line("VLC", false, 0, 0).equals("VLC: ANDROID DID NOT OPEN IT")
                && PtvClipServer.line("VLC", true, 0, 0).contains("NEVER ASKED")
                && PtvClipServer.line("VLC", true, 2, 100).equals("VLC: READ THE WHOLE CLIP. DID YOU SEE A PICTURE?")
                && PtvClipServer.line("VLC", true, 2, 40).startsWith("VLC: READ 40%"), "the test line");
    }

    private static String text(String name) throws Exception {
        return new String(Files.readAllBytes(new File(System.getProperty("deck.src"), name).toPath()), StandardCharsets.UTF_8);
    }

    private static void guards() throws Exception {
        section("2.63 play on TV: wiring");
        String build = text("../../../../tools/build.sh"), mf = text("../../../../AndroidManifest.xml");
        check(build.contains("! -name 'Ptv*.java'") && build.contains("assets/castcheck"), "the public build leaves it out");
        int a = mf.indexOf(".PtvActivity"), from = mf.lastIndexOf("VISOR_NET:BEGIN", a), to = mf.lastIndexOf("VISOR_NET:END", a);
        check(a > 0 && from > to, "the card is in the private block");
        check(text("../../../../proguard-rules.pro").contains("com.nokoding.deck.PtvServe"), "kept by name");
        boolean named = true;
        for (File f : new File(System.getProperty("deck.src")).listFiles()) {
            if (f.getName().startsWith("Ptv")) continue;
            for (String line : text(f.getName()).split("\n")) {
                String code = line.trim();
                if (!code.startsWith("*") && !code.startsWith("/") && code.matches(".*(?<![\"\\w.])Ptv[A-Za-z0-9]*\\b.*")) named = false;
            }
        }
        check(named, "no file of the public build names a Ptv class in code");
        String card = text("PtvActivity.java");
        check(card.contains("TvAdbKeyRule.trusted(") && card.indexOf("\"NOT NOW\"") < card.indexOf("\"PLAY IT\""), "the question: real remote, NOT NOW first");
        for (String n : new String[]{"PtvServe.java", "PtvActivity.java", "PtvDesk.java", "PtvWire.java"}) {
            for (String line : text(n).split("\n")) {
                if (line.contains("log(") || line.contains("Log.")) check(!line.contains(".url") && !line.contains(".title") && !line.contains("getMessage"),
                        n + " logs no address and no title");
            }
        }
    }
}
