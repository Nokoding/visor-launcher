package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** 2.58 PLAY ON THIS TV and INSTALL SPOTIFY, against a stand in TV and a stand in server for the download sources. */
final class Tests258 {
    private Tests258() {}

    private static final byte[] KEY = "a stand in certificate".getBytes(StandardCharsets.UTF_8);
    private static final String CERT = SpotGet.hex(SpotGet.digest("SHA-256").digest(KEY));
    private static final SpotGet.Box BOX64 = new SpotGet.Box(new String[]{"arm64-v8a", "armeabi-v7a"}, 320, "en"),
            BOX32 = new SpotGet.Box(new String[]{"armeabi-v7a", "armeabi"}, 213, "de");

    static void run() throws IOException {
        signature();
        splits();
        sources();
        downloads();
        stores();
        playing();
        turnedOff();
        installing();
        list();
        core();
        guards();
    }

    // ------------------------------------------------------------------ fake APKs

    private static void le(ByteArrayOutputStream o, long v, int n) {
        for (int i = 0; i < n; i++) o.write((int) (v >> (8 * i)) & 255);
    }

    /** Android's binary XML with one manifest element. */
    private static byte[] axml(String pkg, String split) {
        List<String> s = new ArrayList<>(Arrays.asList("manifest", "package", "split", pkg, split == null ? "" : split));
        ByteArrayOutputStream data = new ByteArrayOutputStream(), offs = new ByteArrayOutputStream();
        for (String x : s) {
            le(offs, data.size(), 4);
            le(data, x.length(), 2);
            for (char c : x.toCharArray()) le(data, c, 2);
            le(data, 0, 2);
        }
        while (data.size() % 4 != 0) data.write(0);
        ByteArrayOutputStream pool = new ByteArrayOutputStream();
        int start = 28 + 4 * s.size();
        le(pool, 0x0001, 2); le(pool, 28, 2); le(pool, start + data.size(), 4);
        le(pool, s.size(), 4); le(pool, 0, 4); le(pool, 0, 4); le(pool, start, 4); le(pool, 0, 4);
        pool.write(offs.toByteArray(), 0, offs.size());
        pool.write(data.toByteArray(), 0, data.size());
        int attrs = split == null ? 1 : 2;
        ByteArrayOutputStream el = new ByteArrayOutputStream();
        le(el, 0x0102, 2); le(el, 16, 2); le(el, 16 + 20 + 20 * attrs, 4); le(el, 1, 4); le(el, -1, 4);
        le(el, -1, 4); le(el, 0, 4); le(el, 20, 2); le(el, 20, 2); le(el, attrs, 2); le(el, 0, 6);
        for (int i = 0; i < attrs; i++) { le(el, -1, 4); le(el, 1 + i, 4); le(el, 3 + i, 4); le(el, 8, 2); le(el, 0, 1); le(el, 3, 1); le(el, 3 + i, 4); }
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        le(all, 0x0003, 2); le(all, 8, 2); le(all, 8 + pool.size() + el.size(), 4);
        all.write(pool.toByteArray(), 0, pool.size());
        all.write(el.toByteArray(), 0, el.size());
        return all.toByteArray();
    }

    private static byte[] zip(Object... nameThenBytes) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (int i = 0; i < nameThenBytes.length; i += 2) {
                z.putNextEntry(new ZipEntry((String) nameThenBytes[i]));
                z.write((byte[]) nameThenBytes[i + 1]);
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    /** signers: "good", "bad", "two", or "none" for a file Android cannot read. */
    private static byte[] apk(String pkg, String split, String signers) throws IOException {
        return zip("AndroidManifest.xml", axml(pkg, split), "signers", signers.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] good() throws IOException { return apk(SpotGet.PKG, null, "good"); }

    private static final SpotGet.Inspector INSPECT = f -> {
        try (ZipFile z = new ZipFile(f)) {
            ZipEntry e = z.getEntry("signers");
            if (e == null) return null;
            String kind;
            try (InputStream in = z.getInputStream(e)) { kind = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
            SpotGet.Manifest m = SpotGet.manifest(f);
            if (m == null || !m.split.isEmpty() || kind.equals("none")) return null;
            List<byte[]> l = new ArrayList<>();
            l.add(kind.equals("bad") ? new byte[]{1, 2, 3} : KEY);
            if (kind.equals("two")) l.add(new byte[]{4});
            return new SpotGet.Info(m.pkg, "9.2.10", l, kind.equals("two"));
        } catch (IOException e) {
            return null;
        }
    };

    // ------------------------------------------------------------------ checks

    private static void signature() {
        section("2.58 only Spotify's one signature, and the package name");
        check(SpotGet.CERT.equals("fd450f5f94b9dba0ae7f6b19e0b512e041ea7fc2cc291b71737b319ba7f4b3d4"), "the certificate is the one named");
        List<byte[]> one = new ArrayList<>(), two = new ArrayList<>();
        one.add(KEY);
        two.add(KEY);
        two.add(KEY);
        check(SpotGet.spotify(new SpotGet.Info(SpotGet.PKG, "1", one, false), CERT), "the right one passes");
        check(!SpotGet.spotify(new SpotGet.Info(SpotGet.PKG, "1", one, false)), "another certificate fails the real rule");
        check(!SpotGet.spotify(new SpotGet.Info("com.spotify.music", "1", one, false), CERT), "wrong package");
        check(!SpotGet.spotify(new SpotGet.Info(SpotGet.PKG, "1", two, false), CERT), "two signers");
        check(!SpotGet.spotify(new SpotGet.Info(SpotGet.PKG, "1", one, true), CERT), "several signers flag");
        check(!SpotGet.spotify(new SpotGet.Info(SpotGet.PKG, "1", new ArrayList<byte[]>(), false), CERT), "no signer");
        check(!SpotGet.spotify(null, CERT), "unreadable");
        SpotGet.Manifest m = SpotGet.parse(axml(SpotGet.PKG, "config.en"));
        check(m != null && m.pkg.equals(SpotGet.PKG) && m.split.equals("config.en"), "package and split read from binary XML");
        check(SpotGet.parse("<manifest/>".getBytes(StandardCharsets.UTF_8)) == null && SpotGet.parse(new byte[3]) == null, "anything else is refused");
    }

    private static List<String> picked(SpotGet.Box box, String... names) {
        List<Integer> l = SpotGet.choose(Arrays.asList(names), box);
        if (l == null) return null;
        List<String> out = new ArrayList<>();
        for (int i : l) out.add(names[i]);
        return out;
    }

    private static void splits() {
        section("2.58 which splits this box gets");
        String[] all = {"config.arm64_v8a", "config.armeabi_v7a", "config.hdpi", "config.xhdpi", "config.de", "config.en", "extra"};
        check(picked(BOX64, all).equals(Arrays.asList("config.arm64_v8a", "config.xhdpi", "config.en", "extra")), "64 bit");
        check(picked(BOX32, all).equals(Arrays.asList("config.armeabi_v7a", "config.hdpi", "config.de", "extra")), "32 bit, nearest density");
        check(picked(BOX32, "config.arm64_v8a", "config.xhdpi") == null, "no ABI that fits: nothing");
        check(picked(BOX32, "config.armeabi_v7a", "config.xxxhdpi", "config.en").size() == 3, "density nearest even when far, English when no own language");
        check(picked(BOX32, "config.armeabi_v7a", "config.fr").equals(Arrays.asList("config.armeabi_v7a")), "a language is not needed");
    }

    private static String entry(String name, String type, String url, byte[] data) {
        return "{\"name\":\"" + name + "\",\"type\":\"" + type + "\",\"path\":\"" + url + "\",\"md5sum\":\"" + md5(data) + "\",\"filesize\":" + data.length + "}";
    }

    private static String md5(byte[] d) { return SpotGet.hex(SpotGet.digest("MD5").digest(d)); }

    private static final String POOL = "https://pool.apk.aptoide.com/s/";

    private static String meta(byte[] base, byte[] abi, byte[] dpi, byte[] lang, boolean withDpi, String baseMd5) {
        return "{\"info\":{},\"data\":{\"file\":{\"vername\":\"9.2.10\",\"path\":\"" + POOL + "base.apk\",\"md5sum\":\"" + baseMd5 + "\",\"filesize\":"
                + base.length + "},\"aab\":{\"required_split_types\":[\"ABI\",\"DENSITY\"],\"splits\":["
                + entry("config.arm64_v8a", "ABI", POOL + "abi.apk", abi) + (withDpi ? "," + entry("config.xhdpi", "DENSITY", POOL + "dpi.apk", dpi) : "")
                + "," + entry("config.en", "LANGUAGE", POOL + "en.apk", lang) + "]}}}";
    }

    private static void sources() throws IOException {
        section("2.58 the three sources: answers and hosts");
        byte[] b = good(), a = apk(SpotGet.PKG, "config.arm64_v8a", "good");
        List<SpotGet.Plan> p = SpotSourceAptoide.read(meta(b, a, a, a, true, md5(b)), BOX64);
        check(p.size() == 1 && p.get(0).parts.size() == 4 && p.get(0).version.equals("9.2.10"), "Aptoide on 64 bit: base and three splits");
        check(SpotSourceAptoide.read(meta(b, a, a, a, true, md5(b)), BOX32).isEmpty(), "Aptoide on 32 bit: no fitting split, nothing");
        check(SpotSourceAptoide.read(meta(b, a, a, a, false, md5(b)), BOX64).isEmpty(), "a required density split is missing: nothing");
        String relay = "{\"data\":{\"file\":{\"version_name\":\"1\",\"download_url\":\"" + POOL + "x\",\"md5\":\"ab\",\"size_bytes\":7},\"aab\":[]}}";
        p = SpotSourceAptoide.read(relay, BOX32);
        check(p.size() == 1 && p.get(0).parts.get(0).size == 7 && p.get(0).parts.get(0).md5.equals("ab") && p.get(0).version.equals("1"), "the other field names");
        check(SpotSourceAptoide.read("<html>", BOX64).isEmpty() && SpotSourceAptoide.read("{}", BOX64).isEmpty(), "not the answer: nothing");

        String u = "https://download.pureapk.com/b/XAPK/abc?k=1&v=2";
        check(u.equals(SpotSourcePure.first(("junk\u0001XAPKJ\u0012" + (char) u.length() + u + "2more").getBytes(StandardCharsets.ISO_8859_1))), "XAPKJ and its length");
        check("https://d.winudf.com/a.apk".equals(SpotSourcePure.first(("..APKJ\u0012\u007f" + "https://d.winudf.com/a.apk\u0001x").getBytes(StandardCharsets.ISO_8859_1))), "APKJ, stops at a byte no address has");
        check(SpotSourcePure.first("APKJ..ftp://x APK https://y".getBytes(StandardCharsets.UTF_8)) == null, "nothing to find");

        SpotSource ap = new SpotSourceAptoide(), pu = new SpotSourcePure(), di = new SpotSourceDirect();
        check(ap.allows(url(SpotSourceAptoide.META)) && ap.allows(url(POOL)), "Aptoide hosts");
        check(!ap.allows(url("https://evilaptoide.com/x")) && !ap.allows(url("http://pool.apk.aptoide.com/x"))
                && !ap.allows(url("https://aptoide.com.evil.example/x")) && !ap.allows(url("https://u@pool.apk.aptoide.com/x"))
                && !ap.allows(url("https://pool.apk.aptoide.com:8443/x")), "nothing that only looks like it");
        check(pu.allows(url(SpotSourcePure.LIST)) && di.allows(url(SpotSourceDirect.APK)) && di.allows(url("https://a.b.winudf.com/x"))
                && !di.allows(url("https://apkmirror.com/x")) && !pu.allows(url("https://www.aptoide.com/x")), "APKPure hosts");
        String code = SpotGet.hex(new byte[]{0, 127, -1});
        check(code.equals("007fff") && Arrays.equals(SpotGet.bytes(code), new byte[]{0, 127, -1}), "hex both ways");
    }

    // ------------------------------------------------------------------ the download against a stand in server

    private static URL url(String s) {
        try {
            return java.net.URI.create(s).toURL();
        } catch (java.net.MalformedURLException e) {
            throw new IllegalArgumentException(e);
        }
    }

    /** What the stand in answers, by host and path. */
    private static final class Page {
        int status = 200;
        byte[] body = new byte[0];
        String type = "application/octet-stream", location;
    }

    private static final Map<String, Page> PAGES = new HashMap<>();
    private static final List<String> ASKED = new ArrayList<>();
    private static int port;
    private static boolean unplugged;

    private static final SpotGet.Net NET = (u, headers) -> {
        if (unplugged) throw new java.net.UnknownHostException("off");
        HttpURLConnection c = (HttpURLConnection) url("http://127.0.0.1:" + port + "/" + u.getHost() + u.getPath()).openConnection();
        c.setInstanceFollowRedirects(false);
        for (String[] h : headers) c.setRequestProperty(h[0], h[1]);
        int code = c.getResponseCode();
        return new SpotGet.Reply(code, c.getHeaderField("Location"), c.getContentType(), c.getContentLengthLong(), code == 200 ? c.getInputStream() : null);
    };

    private static Page page(String url, byte[] body) {
        Page p = new Page();
        p.body = body;
        PAGES.put(url.replace("https://", "/").replaceAll("\\?.*", ""), p);
        return p;
    }

    private static final List<String> STEPS = new ArrayList<>();
    private static long free = 1L << 40;
    private static AtomicBoolean cancel = new AtomicBoolean();
    private static boolean cancelAtFirstByte;
    private static File dir;

    private static SpotGet.Result get(SpotGet.Box box, long max) throws IOException {
        STEPS.clear();
        ASKED.clear();
        cancel = new AtomicBoolean();
        return SpotGet.run(SpotGet.SOURCES, NET, INSPECT, box, dir, () -> free, new SpotGet.Progress() {
            @Override public void at(long got, long total) { if (cancelAtFirstByte) cancel.set(true); }
            @Override public void another() { STEPS.add("another"); }
            @Override public void checking() { STEPS.add("checking"); }
        }, cancel, 10, max, CERT);
    }

    private static SpotGet.Result get(SpotGet.Box box) throws IOException { return get(box, SpotGet.MAX); }

    private static void clear() { PAGES.clear(); }

    private static void direct(byte[] file) { page(SpotSourceDirect.APK, file); }

    private static void downloads() throws IOException {
        section("2.58 downloading and checking, against a stand in server");
        dir = Files.createTempDirectory("spotget").toFile();
        HttpServer server = HttpServer.create(new InetSocketAddress(java.net.InetAddress.getByName("127.0.0.1"), 0), 0);
        server.createContext("/", x -> {
            String path = x.getRequestURI().getPath();
            ASKED.add(path);
            Page p = PAGES.get(path);
            if (p == null) p = new Page();
            if (!PAGES.containsKey(path)) p.status = 404;
            x.getResponseHeaders().add("Content-Type", p.type);
            if (p.location != null) x.getResponseHeaders().add("Location", p.location);
            x.sendResponseHeaders(p.status, p.body.length == 0 ? -1 : p.body.length);
            try (OutputStream o = x.getResponseBody()) { o.write(p.body); }
        });
        server.start();
        port = server.getAddress().getPort();
        try {
            byte[] base = good(), abi = apk(SpotGet.PKG, "config.arm64_v8a", "good"), dpi = apk(SpotGet.PKG, "config.xhdpi", "good"),
                    en = apk(SpotGet.PKG, "config.en", "good"), v7 = apk(SpotGet.PKG, "config.armeabi_v7a", "good");
            byte[] xapk = zip("manifest.json", "{}".getBytes(StandardCharsets.UTF_8), "com.spotify.tv.android.apk", base, "config.armeabi_v7a.apk", v7,
                    "Android/obb/x.obb", new byte[9]);
            Runnable aptoide = () -> {
                clear();
                page(SpotSourceAptoide.META, meta(base, abi, dpi, en, true, md5(base)).getBytes(StandardCharsets.UTF_8));
                page(POOL + "base.apk", base);
                page(POOL + "abi.apk", abi);
                page(POOL + "dpi.apk", dpi);
                page(POOL + "en.apk", en);
            };
            aptoide.run();
            SpotGet.Result r = get(BOX64);
            check(r.why == SpotGet.OK && r.apks.size() == 4 && r.source.equals("APTOIDE") && r.version.equals("9.2.10")
                    && SpotGet.manifest(r.apks.get(0)).split.isEmpty() && STEPS.equals(Arrays.asList("checking")), "Aptoide, four files, the base first");

            String pure = "https://d.apkpure.net/x.xapk";
            page(SpotSourcePure.LIST, ("XAPKJ\u0012" + (char) pure.length() + pure).getBytes(StandardCharsets.ISO_8859_1));
            page(pure, xapk);
            r = get(BOX32);
            check(r.why == SpotGet.OK && r.apks.size() == 2 && r.source.equals("APKPURE") && STEPS.get(0).equals("another"), "32 bit falls through to APKPure's XAPK");
            check(!ASKED.contains("/pool.apk.aptoide.com/s/base.apk"), "and nothing was downloaded from the first");

            aptoide.run();
            page(SpotSourceAptoide.META, meta(base, abi, dpi, en, true, "00000000000000000000000000000000").getBytes(StandardCharsets.UTF_8));
            direct(base);
            r = get(BOX64);
            check(r.why == SpotGet.OK && r.source.equals("APKPURE DIRECT") && r.apks.size() == 1, "a wrong md5 goes to the next source");

            clear();
            Page p = page(SpotSourceDirect.APK, new byte[0]);
            p.status = 302;
            p.location = "https://evil.example/x.apk";
            page("https://evil.example/x.apk", base);
            check(get(BOX64).why == SpotGet.NONE && !ASKED.contains("/evil.example/x.apk"), "a redirect to another host is not followed");
            p.location = "http://d.winudf.com/x.apk";
            check(get(BOX64).why == SpotGet.NONE, "nor one to plain http");
            p.location = "https://d.winudf.com/x.apk";
            page("https://d.winudf.com/x.apk", base);
            check(get(BOX64).why == SpotGet.OK, "one to APKPure's file host is");
            p.location = SpotSourceDirect.APK;
            ASKED.clear();
            check(get(BOX64).why == SpotGet.NONE && ASKED.size() <= 2 + 2 * (SpotGet.REDIRECTS + 1), "a loop ends after five");

            clear();
            direct("<html>sorry</html>".getBytes(StandardCharsets.UTF_8));
            page(SpotSourceDirect.XAPK, xapk);
            check(get(BOX32).why == SpotGet.OK, "a web page instead of an APK: the XAPK link is tried");
            direct(base);
            PAGES.values().forEach(x -> x.type = "text/html");
            check(get(BOX32).why == SpotGet.NONE, "text is never taken");
            clear();
            direct(base);
            PAGES.values().forEach(x -> x.status = 403);
            check(get(BOX32).why == SpotGet.NONE, "403");
            clear();
            check(get(BOX32).why == SpotGet.NONE, "404 everywhere: no source has it");
            direct("PK".getBytes(StandardCharsets.UTF_8));
            check(get(BOX32).why == SpotGet.NONE, "too small");
            direct(base);
            check(get(BOX32, 100).why == SpotGet.NONE && !new File(dir, "get0.apk").exists(), "too big is not written");
            direct(Arrays.copyOf(base, base.length - 40));
            check(get(BOX32).why == SpotGet.NONE, "a broken zip");

            direct(base);
            free = 1000;
            check(get(BOX32).why == SpotGet.NO_SPACE, "no space stops at once");
            free = 1L << 40;
            cancelAtFirstByte = true;
            check(get(BOX32).why == SpotGet.CANCELLED, "cancel");
            cancelAtFirstByte = false;
            unplugged = true;
            check(get(BOX32).why == SpotGet.OFFLINE, "no internet");
            unplugged = false;

            for (String[] bad : new String[][]{{"com.spotify.music", "good"}, {SpotGet.PKG, "bad"}, {SpotGet.PKG, "two"}, {SpotGet.PKG, "none"}}) {
                clear();
                direct(apk(bad[0], null, bad[1]));
                page(SpotSourceDirect.XAPK, base);
                r = get(BOX32);
                check(r.why == SpotGet.NOT_SPOTIFY && r.apks.isEmpty() && !ASKED.contains("/d.apkpure.com/b/XAPK/com.spotify.tv.android"),
                        "refused for good: " + bad[0] + " " + bad[1]);
            }
            clear();
            direct(zip("base.apk", base, "other.apk", apk("com.evil.app", "config.en", "good")));
            check(get(BOX32).why == SpotGet.NOT_SPOTIFY, "one foreign APK in the XAPK refuses all of it");
            direct(zip("base.apk", base, "s.apk", apk(SpotGet.PKG, "config.en", "bad"), "base2.apk", base));
            check(get(BOX32).why == SpotGet.NONE, "two bases are no app");
            direct(zip("base.apk", base, "../evil.apk", v7));
            check(get(BOX32).why == SpotGet.NONE && !new File(dir.getParentFile(), "evil.apk").exists(), "a path that climbs out");
            direct(zip("base.apk", base, "config.arm64_v8a.apk", abi));
            check(get(BOX32).why == SpotGet.NONE, "an XAPK without this box's ABI is never half installed");
        } finally {
            server.stop(0);
        }
        check(SpotGet.words(SpotGet.NONE).equals("NO SOURCE HAS IT FOR THIS TV RIGHT NOW. TRY A STORE BELOW"), "words: no source");
        check(SpotGet.words(SpotGet.NOT_SPOTIFY).equals("THIS FILE IS NOT SIGNED BY SPOTIFY. NOTHING WAS INSTALLED"), "words: not Spotify's");
        for (int why = SpotGet.NOT_THERE; why <= SpotGet.NONE; why++) {
            if (why != SpotGet.CANCELLED) check(!SpotGet.words(why).isEmpty(), "words for " + why);
        }
    }

    // ------------------------------------------------------------------ the store list

    private static void stores() {
        section("2.58 the store list of a TV");
        List<StoreList.Found> found = new ArrayList<>();
        found.add(new StoreList.Found("z.store", "z.A", "Zed Market", true));
        found.add(new StoreList.Found("com.aurora.store", "a.A", "Aurora Store", true));
        found.add(new StoreList.Found("com.aurora.store", "a.B", "Aurora Store", true));
        found.add(new StoreList.Found("com.android.vending", "v.A", "Google Play Store", true));
        found.add(new StoreList.Found("org.browser", "b.A", "A Browser", true));
        found.add(new StoreList.Found("off.store", "o.A", "Off", false));
        found.add(new StoreList.Found("org.fdroid.fdroid", "f.A", "F-Droid", true));
        found.add(new StoreList.Found("com.nokoding.deck", "d.A", "Visor", true));
        Map<String, String> installed = new HashMap<>();
        installed.put("com.uptodown", "Uptodown");
        installed.put("com.amazon.venezia", "Appstore");
        installed.put("com.aurora.store", "Aurora Store");
        installed.put(StoreList.DOWNLOADER, "Downloader");
        List<StoreList.Store> l = StoreList.order(found, installed, new HashSet<>(Arrays.asList("org.browser", "com.android.vending")),
                new HashSet<>(Arrays.asList("com.nokoding.deck", SpotGet.PKG)));
        StringBuilder names = new StringBuilder();
        for (StoreList.Store s : l) names.append(s.pkg).append(s.cls.isEmpty() ? " " : "* ");
        check(names.toString().equals("com.android.vending* com.aurora.store* z.store* com.amazon.venezia com.uptodown com.esaba.downloader "),
                "Play first, the link's answers by name, known ones at their front page, Downloader last, once each: " + names);
        check(SpotTv.tag(l.get(0)).equals("KEEPS SPOTIFY UPDATED BY ITSELF") && SpotTv.tag(l.get(5)).equals("LOOK FOR IT THERE YOURSELF")
                && SpotTv.tag(l.get(1)).isEmpty(), "the small words");
    }

    // ------------------------------------------------------------------ the state machine, on a stand in TV

    private static final class Tv implements SpotTv.Host {
        long now;
        final List<Object[]> timers = new ArrayList<>();
        int app = SpotTv.ON, turned = SpotTv.TURNED, turns, opens, asks, moves, backs, removes, installs, cancels;
        boolean opens_ok = true, playing = true, may = true, setting = true;
        List<SpotModel.Device> devices = new ArrayList<>();
        int listProblem, moveProblem;
        long retry;
        SpotTv.Install install;
        final List<String> said = new ArrayList<>(), opened = new ArrayList<>();
        List<StoreList.Store> found = new ArrayList<>();
        boolean watching;
        final SpotTv tv = new SpotTv(this);

        @Override public long now() { return now; }
        @Override public void later(Runnable r, long ms) { timers.add(new Object[]{now + ms, r}); }
        @Override public int app() { return app; }
        @Override public void turnOn(SpotTv.Answer a) { turns++; if (turned == SpotTv.TURNED) app = SpotTv.ON; a.said(turned); }
        @Override public boolean open() { opens++; return opens_ok; }
        @Override public void devices(SpotTv.Listed l) { asks++; l.got(listProblem == 0 ? devices : null, listProblem, retry); }
        @Override public void move(String id, SpotTv.Moved m) { moves++; opened.add("move " + id); m.done(moveProblem, retry); }
        @Override public boolean playing() { return playing; }
        @Override public String[] boxNames() { return new String[]{"Living Room TV", "onn Box"}; }
        @Override public void goBack() { backs++; }
        @Override public void stores(SpotTv.Found f) { f.stores(found); }
        @Override public boolean openStore(StoreList.Store s) { opened.add(s.pkg); return true; }
        @Override public boolean mayInstall() { return may; }
        @Override public boolean openAllow() { opened.add("setting"); return setting; }
        @Override public void install(SpotTv.Install w) { installs++; install = w; }
        @Override public void cancelInstall() { cancels++; }
        @Override public void remove() { removes++; }
        @Override public void watchInstall(boolean on) { watching = on; }
        @Override public void say(String words) { said.add(words); }
        @Override public void changed() { }

        /** Runs the timers in order until that much time has passed. */
        void pass(long ms) {
            long end = now + ms;
            while (true) {
                Object[] next = null;
                for (Object[] t : timers) if ((Long) t[0] <= end && (next == null || (Long) t[0] < (Long) next[0])) next = t;
                if (next == null) break;
                timers.remove(next);
                now = (Long) next[0];
                ((Runnable) next[1]).run();
            }
            now = end;
        }
    }

    private static SpotModel.Device device(String id, String name, String type) { return new SpotModel.Device(id, name, type, false, false); }

    private static boolean says(SpotTv t, int state, String head, String under) {
        return t.state() == state && t.head().equals(head) && t.under().equals(under);
    }

    private static void playing() {
        section("2.58 PLAY ON THIS TV: opening, waiting, playing");
        Tv h = new Tv();
        h.devices.add(device("pc", "Study", "Computer"));
        h.tv.press();
        check(says(h.tv, SpotTv.WAITING, "WAITING FOR SPOTIFY", "") && h.opens == 1 && h.asks == 1, "opened after a first look at the list");
        h.pass(1999);
        check(h.asks == 1, "not before 2 seconds");
        h.pass(1);
        check(h.asks == 2 && h.tv.state() == SpotTv.WAITING, "asked again");
        h.devices.add(device("new", "Chromecast", "TV"));
        h.pass(2000);
        check(says(h.tv, SpotTv.PLAYING, "PLAYING ON THIS TV", "") && h.opened.contains("move new") && h.said.contains("PLAYING ON THIS TV"), "the new TV gets it");
        check(h.backs == 0, "not back at once");
        h.pass(2500);
        check(h.backs == 1, "then back to what was in front");
        h.pass(4000);
        check(h.tv.state() == SpotTv.IDLE && h.tv.head().isEmpty(), "and the words go");

        h = new Tv();
        h.playing = false;
        h.devices.add(device("me", "living-room tv", "TV"));
        h.tv.press();
        check(says(h.tv, SpotTv.PLAYING, "MOVED TO THIS TV. PRESS PLAY", "") && h.opens == 0, "already listed: moved without opening, and paused says so");
        h.pass(10_000);
        check(h.backs == 0, "nothing was opened, nothing to go back from");

        h = new Tv();
        h.devices.add(device("me", "onn Box", "TV"));
        h.moveProblem = SpotCore.NO_DEVICE;
        h.tv.press();
        check(h.opens == 1 && h.tv.state() == SpotTv.WAITING, "listed but asleep: opened, and looked for again");
        h.moveProblem = 0;
        h.pass(2000);
        check(h.tv.state() == SpotTv.PLAYING, "then it plays");

        h = new Tv();
        h.tv.press();
        h.devices.add(device("a", "Other TV", "TV"));
        h.devices.add(device("b", "Bedroom TV", "TV"));
        h.devices.add(device("c", "Phone", "Smartphone"));
        h.pass(29_999);
        check(h.tv.state() == SpotTv.WAITING && h.moves == 0, "two new TVs: no guess");
        h.pass(1);
        check(says(h.tv, SpotTv.NOT_SEEN, "OPEN SPOTIFY ON THE TV AND SIGN IN ONCE, THEN TRY AGAIN", "OK TRIES AGAIN")
                && h.said.contains("OPEN SPOTIFY ON THE TV AND SIGN IN ONCE, THEN TRY AGAIN") && h.asks <= 16, "given up after 30 seconds");
        h.tv.ok(0);
        check(h.tv.state() == SpotTv.WAITING, "OK starts over");

        h = new Tv();
        h.tv.press();
        h.listProblem = SpotCore.WAIT;
        h.retry = 12_000;
        h.pass(2000);
        int asked = h.asks;
        h.pass(9000);
        check(h.asks == asked, "429: nothing is asked while Spotify says wait");
        h.listProblem = 0;
        h.devices.add(device("me", "onn Box", "TV"));
        h.pass(1000);
        check(h.tv.state() == SpotTv.PLAYING, "and afterwards it goes on");
        h = new Tv();
        h.listProblem = SpotCore.WAIT;
        h.retry = 90_000;
        h.tv.press();
        check(h.tv.state() == SpotTv.FAILED && h.tv.head().equals("SPOTIFY ASKED TO WAIT 90 SECONDS") && h.opens == 0, "a wait past the 30 seconds ends it");
        h = new Tv();
        h.listProblem = SpotCore.FORBIDDEN;
        h.tv.press();
        check(h.tv.state() == SpotTv.FAILED && h.tv.head().startsWith("SPOTIFY SAID NO") && h.opens == 0, "a refusal ends it");
        h = new Tv();
        h.listProblem = SpotCore.OFFLINE;
        h.tv.press();
        h.pass(31_000);
        check(h.tv.state() == SpotTv.FAILED && h.tv.head().equals("NO INTERNET"), "offline");
        h = new Tv();
        h.opens_ok = false;
        h.tv.press();
        check(says(h.tv, SpotTv.FAILED, "ANDROID DID NOT OPEN SPOTIFY", "OK TRIES AGAIN"), "Android did not open it");
        check(h.tv.cancel() && h.tv.state() == SpotTv.IDLE, "Back puts it away");
        h = new Tv();
        h.tv.press();
        check(!h.tv.cancel() && h.tv.state() == SpotTv.WAITING, "a wait carries on when Back closes the list");
        h.tv.press();
        check(h.opens == 1, "a second OK opens nothing twice");

        check(SpotTv.backTo("com.google.youtube", false, false, "d").equals("com.google.youtube"), "back to the app");
        check(SpotTv.backTo("com.google.youtube", false, true, "d").equals("d"), "it was playing sound: Visor's home instead");
        check(SpotTv.backTo("x", true, false, "d").equals("d") && SpotTv.backTo(null, false, false, "d").equals("d"), "Visor");
        check(SpotTv.backTo(SpotGet.PKG, false, false, "d").isEmpty(), "Spotify was in front: stay");
        check(SpotTv.mine(Arrays.asList(device("1", "onn Box", "TV"), device("2", "Onn box", "TV")), h.boxNames()) == null, "two with the name: neither");
        check(SpotTv.mine(Arrays.asList(device("1", "onn Box", "Speaker")), h.boxNames()) == null, "the name alone is not enough");
    }

    private static void turnedOff() {
        section("2.58 Spotify turned off on the TV");
        Tv h = new Tv();
        h.app = SpotTv.OFF;
        h.tv.press();
        check(says(h.tv, SpotTv.ASK_ON, "SPOTIFY IS TURNED OFF ON THIS TV", "OK TURNS IT ON") && h.turns == 0, "asks first");
        h.tv.ok(0);
        check(h.turns == 1 && h.tv.state() == SpotTv.WAITING && h.opens == 1, "turned on, then opened");
        h = new Tv();
        h.app = SpotTv.OFF;
        h.turned = SpotTv.NO_LINK;
        h.tv.press();
        h.tv.ok(0);
        check(says(h.tv, SpotTv.NO_ADB, "VISOR HAS NO ADB LINK. IN THE PHONE'S ADB TERMINAL RUN:", "pm enable com.spotify.tv.android")
                && h.tv.then().equals("THEN PRESS OK"), "without adb: the exact command");
        h.app = SpotTv.ON;
        h.tv.ok(0);
        check(h.tv.state() == SpotTv.WAITING && h.turns == 1, "run on the phone, OK goes on");
        h = new Tv();
        h.app = SpotTv.OFF;
        h.turned = SpotTv.REFUSED;
        h.tv.press();
        h.tv.ok(0);
        check(h.tv.state() == SpotTv.NO_ADB && h.tv.head().startsWith("THE TV DID NOT TURN SPOTIFY ON"), "refused");
        check(SpotTv.ENABLE.equals("pm enable com.spotify.tv.android") && AdbShellGuard.check(SpotTv.ENABLE) == null, "one fixed command");
    }

    private static void installing() {
        section("2.58 INSTALL SPOTIFY");
        Tv h = new Tv();
        h.app = SpotTv.MISSING;
        h.found.add(new StoreList.Store(StoreList.VENDING, "v.A", "Google Play Store"));
        h.tv.press();
        check(says(h.tv, SpotTv.INSTALL, "INSTALL SPOTIFY", "") && h.tv.stores().size() == 2 && h.tv.stores().get(0).label.equals("INSTALL IT FOR ME")
                && h.tv.then().isEmpty() && h.watching, "Visor's own row first, then the stores");
        h.tv.ok(1);
        check(h.opened.contains(StoreList.VENDING) && h.tv.state() == SpotTv.INSTALL, "a store opens");
        h.tv.arrived();
        check(h.tv.state() == SpotTv.INSTALL, "nothing there yet");
        h.app = SpotTv.ON;
        h.tv.arrived();
        check(says(h.tv, SpotTv.ARRIVED, "SPOTIFY IS HERE", "OK PLAYS ON THIS TV") && !h.watching, "the app arrived");
        h.tv.ok(0);
        check(h.tv.state() == SpotTv.WAITING, "OK goes on to playing");

        h = new Tv();
        h.app = SpotTv.MISSING;
        h.tv.press();
        check(h.tv.stores().size() == 1 && h.tv.then().equals("NO STORE HERE. ON A PHONE: SPOTIFY IN THE PLAY STORE, INSTALL ON MORE DEVICES"), "no store");
        h.may = false;
        h.tv.ok(0);
        check(says(h.tv, SpotTv.NEED_ALLOW, "VISOR MAY NOT INSTALL APPS YET", SpotTv.W_ALLOW_OK) && h.installs == 0, "asks for the setting first");
        h.tv.ok(0);
        check(h.opened.contains("setting"), "and opens it");
        h.setting = false;
        h.tv.ok(0);
        check(h.tv.under().equals(SpotTv.W_ALLOW_ADB) && h.tv.then().equals("THEN PRESS OK"), "no such screen: the command");
        h.may = true;
        h.tv.ok(0);
        check(says(h.tv, SpotTv.DOWNLOADING, "DOWNLOADING SPOTIFY", "BACK CANCELS") && h.installs == 1, "downloading");
        h.install.downloading(37, 0);
        check(h.tv.head().equals("DOWNLOADING SPOTIFY  37%"), "percent");
        h.install.downloading(-1, 12);
        check(h.tv.head().equals("DOWNLOADING SPOTIFY  12 MB"), "or megabytes");
        h.install.another();
        check(h.tv.head().equals("DOWNLOADING SPOTIFY  TRYING ANOTHER SOURCE"), "another source");
        h.install.checking();
        check(says(h.tv, SpotTv.CHECKING, "CHECKING SPOTIFY'S SIGNATURE", "BACK CANCELS"), "checking");
        h.install.installing();
        check(says(h.tv, SpotTv.INSTALLING, "INSTALLING SPOTIFY", "ANSWER ANDROID IF IT ASKS") && !h.tv.cancel(), "installing cannot be cancelled here");
        h.app = SpotTv.ON;
        h.install.done(SpotGet.OK);
        check(h.tv.state() == SpotTv.ARRIVED, "installed");

        h = new Tv();
        h.app = SpotTv.MISSING;
        h.tv.press();
        h.tv.ok(0);
        check(h.tv.cancel() && h.cancels == 1 && h.tv.state() == SpotTv.IDLE, "Back cancels the download");
        h.install.done(SpotGet.OK);
        check(h.tv.state() == SpotTv.IDLE, "its late answer is dropped");
        h.tv.press();
        h.tv.ok(0);
        h.install.done(SpotGet.NONE);
        check(h.tv.state() == SpotTv.INSTALL && h.tv.head().equals("NO SOURCE HAS IT FOR THIS TV RIGHT NOW. TRY A STORE BELOW") && !h.tv.notice().isEmpty(),
                "no source: the list again, saying so");
        h.tv.ok(0);
        h.install.done(SpotGet.NOT_SPOTIFY);
        check(says(h.tv, SpotTv.FAILED, "THIS FILE IS NOT SIGNED BY SPOTIFY. NOTHING WAS INSTALLED", "OK TRIES AGAIN"), "a wrong signature, no way round");
        h.tv.ok(0);
        check(h.tv.state() == SpotTv.INSTALL && h.installs == 3, "OK only shows the list again");
        h.tv.ok(0);
        h.install.installing();
        h.pass(SpotTv.INSTALL_MS);
        check(h.tv.state() == SpotTv.FAILED && h.tv.head().equals("ANDROID DID NOT INSTALL IT"), "no answer from Android ends it");
        h.tv.ok(0);
        h.tv.ok(0);
        h.app = SpotTv.ON;
        h.install.done(SpotGet.WRONG_INSTALLED);
        check(says(h.tv, SpotTv.WRONG, SpotGet.words(SpotGet.WRONG_INSTALLED), "OK REMOVES IT") && !h.tv.cancel(), "installed but not Spotify's");
        h.tv.press();
        h.tv.ok(0);
        check(h.removes == 1 && h.opens == 0, "never opened, OK offers to remove it");
        h.app = SpotTv.MISSING;
        h.tv.arrived();
        check(h.tv.state() == SpotTv.IDLE, "removed");
    }

    private static void list() {
        section("2.58 one row for this TV, and the device icons");
        SpotCore.View v = new SpotCore.View();
        v.signedIn = true;
        v.asked = true;
        v.devices = Arrays.asList(device("1", "Study", "Computer"), device("2", "onn Box", "TV"));
        Tv h = new Tv();
        SpotFace f = SpotFace.of(v, 0).tv(h.tv, h.boxNames(), true);
        check(f.mine != null && f.others.size() == 1 && f.rows() == 2, "the TV's own Spotify is the first row, not a second one");
        f = SpotFace.of(v, 0).tv(h.tv, new String[]{"Den"}, true);
        check(f.mine == null && f.others.size() == 2 && f.rows() == 3, "another name: both rows stay");
        f = SpotFace.of(v, 0).tv(h.tv, h.boxNames(), false);
        check(f.mine == null && f.rows() == 3, "Spotify off here: that TV is not this one");
        v.devices = new ArrayList<>();
        f = SpotFace.of(v, 0).tv(h.tv, h.boxNames(), true);
        check(f.rows() == 1 && f.listNote.equals("NO OTHER DEVICE. OPEN SPOTIFY ON ONE OF THEM"), "an empty list still has the row");
        v.devices = null;
        f = SpotFace.of(v, 0).tv(h.tv, h.boxNames(), true);
        check(f.rows() == 1 && f.listNote.equals("LOOKING FOR DEVICES"), "so does a list still on its way");
        h.app = SpotTv.OFF;
        h.tv.press();
        f = SpotFace.of(v, 0).tv(h.tv, h.boxNames(), false);
        check(f.rows() == 0 && f.line.equals(SpotTv.W_OFF) && f.message.equals(SpotTv.W_OFF), "the closed tile says it too");
        check(MsIcon.forDevice("TV") == MsIcon.TV && MsIcon.forDevice("Computer") == MsIcon.COMPUTER && MsIcon.forDevice("smartphone") == MsIcon.SMARTPHONE
                && MsIcon.forDevice("Speaker") == MsIcon.SPEAKER && MsIcon.forDevice("CarThing") == MsIcon.SPEAKER && MsIcon.forDevice("") == MsIcon.SPEAKER, "icons by type");
        check(MsIcon.PATHS.length == 14, "four more icons");
    }

    // ------------------------------------------------------------------ SpotCore off screen

    private static void core() throws IOException {
        section("2.58 the list and the move work with the tile off screen");
        File d = Files.createTempDirectory("spottv").toFile();
        SpotStore store = new SpotStore(new File(d, "spot.sign"));
        List<String> calls = new ArrayList<>();
        int[] status = {200};
        final long[] now = {5000};
        SpotWire.Net net = (method, url, bearer, type, body, max) -> {
            calls.add(method + " " + url.replaceFirst("https://[^/]+", "") + (body == null || body.length == 0 || url.contains("token") ? "" : " " + new String(body, StandardCharsets.UTF_8)));
            if (url.contains("token")) return new SpotWire.Answer(200, "{\"access_token\":\"abc\",\"expires_in\":3600}".getBytes(StandardCharsets.UTF_8), 0);
            if (method.equals("PUT")) return new SpotWire.Answer(status[0] == 200 ? 204 : status[0], null, 30);
            return new SpotWire.Answer(status[0], "{\"devices\":[{\"id\":\"tv1\",\"name\":\"x\",\"type\":\"TV\"}]}".getBytes(StandardCharsets.UTF_8), 30);
        };
        SpotCore c = new SpotCore(store, net, Runnable::run, () -> now[0], new SpotCore.Host() {
            @Override public void changed() { }
            @Override public void later(Runnable r, long ms) { r.run(); }
            @Override public Object decode(byte[] p) { return null; }
        });
        int[] got = {-1};
        c.listOnce((l, problem, until) -> got[0] = problem);
        check(got[0] == SpotCore.SIGNED_OUT && calls.isEmpty(), "signed out: nothing asked");
        c.signIn(Tests255.CLIENT, Tests255.REFRESH);
        List<SpotModel.Device> seen = new ArrayList<>();
        c.listOnce((l, problem, until) -> { got[0] = problem; seen.addAll(l); });
        check(got[0] == SpotCore.OK && seen.size() == 1 && calls.contains("GET /v1/me/player/devices"), "the list, off screen");
        c.moveOnce("tv1", (problem, until) -> got[0] = problem);
        check(got[0] == SpotCore.OK && calls.contains("PUT /v1/me/player {\"device_ids\":[\"tv1\"]}"), "moved as SWITCH DEVICE does");
        status[0] = 404;
        c.moveOnce("tv1", (problem, until) -> got[0] = problem);
        check(got[0] == SpotCore.NO_DEVICE, "gone");
        status[0] = 429;
        long[] until = {0};
        c.listOnce((l, problem, u) -> { got[0] = problem; until[0] = u; });
        check(got[0] == SpotCore.WAIT && until[0] == now[0] + 30_000, "429 says how long");
        int before = calls.size();
        c.moveOnce("tv1", (problem, u) -> got[0] = problem);
        check(got[0] == SpotCore.WAIT && calls.size() == before, "and nothing is sent meanwhile");
        store.clear();
    }

    // ------------------------------------------------------------------ guards

    private static void guards() throws IOException {
        section("2.58 guards");
        File src = new File("src/com/nokoding/deck").isDirectory() ? new File("src/com/nokoding/deck") : new File("deck/src/com/nokoding/deck");
        if (!src.isDirectory()) return;
        for (String name : new String[]{"SpotTv", "SpotTvHost", "SpotGet", "SpotSource", "SpotSourceAptoide", "SpotSourcePure", "SpotSourceDirect", "StoreList", "StoreFinder"}) {
            String s = new String(Files.readAllBytes(new File(src, name + ".java").toPath()), StandardCharsets.UTF_8);
            check(!s.contains("android.util.Log") && !s.contains("System.out"), name + " writes no log of its own");
            if (name.equals("SpotTvHost")) check(s.split("AdbBridges.shell\\(", -1).length == 2 && s.contains("AdbBridges.shell(SpotTv.ENABLE)"), "one shell call, the fixed one");
            else check(!s.contains("AdbBridges"), name + " runs no shell");
            check(s.indexOf('\u2014') < 0 && s.indexOf('\u2013') < 0, name + " has no dashes of the long kind");
        }
    }
}
