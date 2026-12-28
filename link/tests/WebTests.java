package com.nokoding.visorlink;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** 1.16 the browser: finding, choosing, HLS rewriting, the address guard, the ad block, and the relay over real sockets. */
public final class WebTests {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static void same(Object got, Object want, String what) {
        check(want == null ? got == null : want.equals(got), what + ": " + got + " != " + want);
    }

    public static void main(String[] args) throws Exception {
        classify();
        finds();
        report();
        rewrite();
        guard();
        ads();
        address();
        relay();
        sources();
        System.out.println("WebTests: " + checks + " checks passed");
    }

    private static void classify() {
        same(WebFind.classify("https://a.com/x/master.m3u8?token=1", ""), WebFind.HLS, "m3u8");
        same(WebFind.classify("https://a.com/get?file=a.m3u8&s=2", ""), WebFind.HLS, "m3u8 in the query");
        same(WebFind.classify("https://a.com/playlist", "application/vnd.apple.mpegurl; charset=utf-8"), WebFind.HLS, "by type");
        same(WebFind.classify("https://a.com/movie.MP4?x=.ts", ""), WebFind.MP4, "mp4, the query does not count");
        same(WebFind.classify("https://a.com/movie.webm", ""), WebFind.WEBM, "webm");
        same(WebFind.classify("https://a.com/manifest.mpd", ""), WebFind.DASH, "dash");
        same(WebFind.classify("https://a.com/x/seg-12.ts", ""), WebFind.SEGMENT, "ts");
        same(WebFind.classify("https://a.com/x/12.m4s", ""), WebFind.SEGMENT, "m4s");
        same(WebFind.classify("https://a.com/x/init.mp4", ""), WebFind.SEGMENT, "init piece");
        same(WebFind.classify("https://a.com/x/film-segment_3.mp4", ""), WebFind.SEGMENT, "segment in the name");
        same(WebFind.classify("https://a.com/v.mp4?bytestart=0&byteend=9", ""), WebFind.SEGMENT, "byte piece");
        same(WebFind.classify("https://a.com/initially.mp4", ""), WebFind.MP4, "a name that only starts like init");
        same(WebFind.classify("https://a.com/app.js", ""), WebFind.NONE, "script");
        same(WebFind.classify("https://a.com/m3u8-player.js", ""), WebFind.NONE, "a player's own script");
        same(WebFind.classify("https://a.com/poster.jpg?from=x.m3u8", ""), WebFind.NONE, "a picture");
        same(WebFind.classify("blob:https://a.com/1234", ""), WebFind.NONE, "blob");
        same(WebFind.classify("file:///data/x.mp4", ""), WebFind.NONE, "file");
        same(WebFind.classify("content://x/y.mp4", ""), WebFind.NONE, "content");
    }

    private static WebFind.Video video(WebFind f, String url) {
        f.add(url, "", "https://site.com/", "", "UA");
        WebFind.Video v = f.get(url);
        v.probed = true;
        return v;
    }

    private static void finds() {
        WebFind f = new WebFind();
        WebFind.Video mp4 = video(f, "https://cdn.com/film.mp4");
        mp4.bytes = 900_000_000L;
        WebFind.Video small = video(f, "https://cdn.com/trailer.mp4");
        small.bytes = 40_000_000L;
        WebFind.Video dot = video(f, "https://cdn.com/blank.mp4");
        dot.bytes = 20_000;
        WebFind.Video adClip = video(f, "https://cdn.com/preroll.m3u8");
        adClip.seconds = 15;
        WebFind.Video variant = video(f, "https://cdn.com/1080.m3u8");
        variant.seconds = 3600;
        WebFind.Video master = video(f, "https://cdn.com/master.m3u8");
        master.master = true;
        master.seconds = 3600;
        master.children.add(variant.url);
        List<WebFind.Video> best = f.best();
        same(best.get(0), master, "the main playlist first");
        check(!best.contains(variant), "a variant of the main playlist is not offered on its own");
        check(!best.contains(adClip), "a 15 second playlist is an ad");
        check(!best.contains(dot), "a tiny file is not a video");
        same(best.get(1), mp4, "then the biggest file");
        same(best.get(2), small, "then the smaller one");
        small.playing = true;
        same(f.best().get(1), small, "the one playing now beats the biggest");
        master.dead = true;
        same(f.best().get(0), variant, "without its main playlist the variant counts");
        check(f.add("https://cdn.com/film.mp4", "", "", "", "") == null, "not twice");
        check(f.add("https://cdn.com/a.ts", "", "", "", "") == null, "segments are never kept");
        for (int i = 0; i < 200; i++) f.add("https://cdn.com/n" + i + ".mp4", "", "", "", "");
        same(f.all().size(), WebFind.KEEP, "a page cannot fill memory");
        check(!f.locked(), "not locked");
        master.locked = true;
        check(f.locked(), "a locked playlist locks the page");
        f.clear();
        check(!f.locked() && f.best().isEmpty() && !f.onlyDash(), "cleared");
        f.askedForKey();
        check(f.locked(), "asked for a key and nothing in the clear");
        video(f, "https://cdn.com/clear.mp4");
        check(!f.locked(), "asked, but there is a video in the clear");
        f.clear();
        f.add("https://cdn.com/x.mpd", "", "", "", "");
        check(f.onlyDash(), "only dash");
        f.add("https://cdn.com/x.mp4", "", "", "", "");
        check(!f.onlyDash(), "a plain file beside it counts");
        WebFind.Video l = new WebFind.Video("u", WebFind.HLS, "", "", "", 0);
        l.live = true;
        same(WebFind.label(l), "STREAM, LIVE", "label");
        l.live = false;
        l.seconds = 2520;
        l.height = 1080;
        same(WebFind.label(l), "STREAM, 42 MIN, 1080P", "label");
    }

    private static void report() {
        WebFind f = new WebFind();
        String page = "https://site.com/watch/5?x=1#t";
        List<WebFind.Video> got = f.report("{\"m\":[{\"u\":\"blob:https://site.com/9\",\"d\":100,\"p\":true},"
                + "{\"u\":\"https://cdn.com/a.mp4\",\"t\":\"video/mp4\",\"d\":61.5,\"w\":1920,\"h\":1080,\"p\":true},"
                + "{\"u\":\"javascript:alert(1)\"}],\"f\":[{\"u\":\"https://cdn.com/list\",\"t\":\"application/x-mpegurl\"}],\"x\":false}", page, "UA");
        same(got.size(), 2, "a playlist and a file");
        WebFind.Video v = f.get("https://cdn.com/a.mp4");
        check(v.playing && v.seconds == 61.5 && v.height == 1080, "what the element says");
        same(v.referer, "https://site.com/", "another site gets the origin only");
        same(f.get("https://cdn.com/list").kind, WebFind.HLS, "a playlist by its type");
        same(WebFind.refererFor(page, "https://site.com/v.mp4"), "https://site.com/watch/5?x=1", "the same site gets the page");
        same(WebFind.refererFor("https://site.com/a", "http://cdn.com/v.mp4"), "", "never from https to http");
        check(f.report("{\"x\":true}", page, "UA").isEmpty() && f.locked(), "the page asked to decrypt");
        for (String junk : new String[] {null, "null", "[1]", "{\"m\":5}", "{\"m\":[5]}", "\"x\"", ""}) f.report(junk, page, "UA");
        StringBuilder huge = new StringBuilder("{\"m\":[{\"u\":\"https://cdn.com/big.mp4");
        while (huge.length() < WebFind.REPORT_MAX) huge.append("aaaaaaaaaaaaaaaa");
        check(f.report(huge.append("\"}]}").toString(), page, "UA").isEmpty(), "too big is dropped");
    }

    private static final Hls.Names NAMES = new Hls.Names() {
        @Override public String of(String absolute, int kind) { return "R" + kind + "[" + absolute + "]"; }
    };

    private static void rewrite() throws Exception {
        String base = "https://cdn.com/a/b/master.m3u8?sig=1";
        String master = "\uFEFF#EXTM3U\r\n#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Deutsch, 5.1\",URI=\"audio/de.m3u8\"\r\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=800000,RESOLUTION=640x360,CODECS=\"avc1.4d401e,mp4a.40.2\",AUDIO=\"a\"\r\n360/index.m3u8\r\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080\r\n/abs/1080.m3u8?t=9&u=,x\r\n"
                + "#EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720\r\n//other.net/720.m3u8\r\n"
                + "#EXT-X-I-FRAME-STREAM-INF:BANDWIDTH=1,URI=\"iframes.m3u8\"\r\n";
        String out = Hls.rewrite(master, base, NAMES);
        check(out.contains("#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Deutsch, 5.1\",URI=\"R0[https://cdn.com/a/b/audio/de.m3u8]\"\n"), "media: " + out);
        check(out.contains("\nR0[https://cdn.com/a/b/360/index.m3u8]\n"), "relative");
        check(out.contains("\nR0[https://cdn.com/abs/1080.m3u8?t=9&u=,x]\n"), "from the root");
        check(out.contains("\nR0[https://other.net/720.m3u8]\n"), "another host");
        check(out.contains("URI=\"R0[https://cdn.com/a/b/iframes.m3u8]\""), "iframes");
        check(out.contains("CODECS=\"avc1.4d401e,mp4a.40.2\""), "other attributes untouched");
        Hls.Info i = Hls.read(master, base);
        check(i.master && !i.live, "master");
        same(i.height, 1080, "height");
        same(i.children.get(0), "https://cdn.com/abs/1080.m3u8?t=9&u=,x", "the best picture first");

        String media = "#EXTM3U\n#EXT-X-TARGETDURATION:6\n#EXT-X-KEY:METHOD=AES-128,URI=\"../key?k=1\",IV=0x1\n"
                + "#EXT-X-MAP:URI=\"init.mp4\",BYTERANGE=\"720@0\"\n#EXTINF:6.0,title, with comma\n#EXT-X-BYTERANGE:1000@720\nbig.mp4\n"
                + "#EXTINF:5.5,\n#EXT-X-BYTERANGE:1000\nbig.mp4\n#EXT-X-PART:DURATION=1,URI=\"p.mp4\"\n#EXT-X-PRELOAD-HINT:TYPE=PART,URI=\"n.mp4\"\n"
                + "#EXT-X-DATERANGE:ID=\"ad\",X-ASSET-URI=\"https://ads.com/a.m3u8\"\n#EXT-X-SOMETHING:HREF=\"http://192.168.1.1/\"\n# http://192.168.1.1/\n";
        out = Hls.rewrite(media, base, NAMES);
        check(out.contains("#EXT-X-KEY:METHOD=AES-128,URI=\"R2[https://cdn.com/a/key?k=1]\",IV=0x1\n"), "key: " + out);
        check(out.contains("#EXT-X-MAP:URI=\"R3[https://cdn.com/a/b/init.mp4]\",BYTERANGE=\"720@0\"\n"), "map");
        check(out.contains("#EXT-X-BYTERANGE:1000@720\nR1[https://cdn.com/a/b/big.mp4]\n"), "byte ranges stay");
        check(!out.contains("192.168") && !out.contains("ads.com") && !out.contains("p.mp4") && !out.contains("n.mp4"), "nothing unknown goes through: " + out);
        i = Hls.read(media, base);
        check(i.live && !i.master && i.seconds == 11.5, "live, " + i.seconds);
        same(i.segment, "https://cdn.com/a/b/big.mp4", "first segment");
        same(i.key, "https://cdn.com/a/key?k=1", "key");
        check(!Hls.read(media + "#EXT-X-ENDLIST\n", base).live, "ended");
        check(Hls.read("#EXTM3U\n#EXTINF:4,\na.vtt\n#EXT-X-ENDLIST\n", base).subtitlesOnly, "subtitles only");
        out = Hls.rewrite("#EXTM3U\n#EXT-X-DEFINE:NAME=\"h\",VALUE=\"https://x.net/p\"\n#EXTINF:4,\n{$h}/1.ts\n", base, NAMES);
        check(out.contains("R1[https://x.net/p/1.ts]") && !out.contains("DEFINE"), "variables: " + out);
        out = Hls.rewrite("#EXTM3U\n#EXT-X-KEY:METHOD=AES-128,URI=\"data:text/plain;base64,AAAA\"\n#EXTINF:4,\na b.ts\n", base, NAMES);
        check(out.contains("data:text/plain;base64,AAAA") && out.contains("R1[https://cdn.com/a/b/a b.ts]"), "inline key, spaces");

        for (String key : new String[] {"METHOD=SAMPLE-AES,URI=\"skd://x\",KEYFORMAT=\"com.apple.streamingkeydelivery\"",
                "METHOD=SAMPLE-AES-CTR,URI=\"data:x\",KEYFORMAT=\"urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed\"",
                "METHOD=AES-128,URI=\"skd://abc\"", "METHOD=AES-128,URI=\"k\",KEYFORMAT=\"com.microsoft.playready\""}) {
            boolean locked = false;
            try {
                Hls.rewrite("#EXTM3U\n#EXT-X-KEY:" + key + "\n#EXTINF:4,\na.ts\n", base, NAMES);
            } catch (Hls.Locked e) {
                locked = true;
            }
            check(locked, "locked: " + key);
        }
        check(Hls.rewrite("#EXTM3U\n#EXT-X-KEY:METHOD=NONE\n#EXTINF:4,\na.ts\n", base, NAMES).contains("METHOD=NONE"), "no key");
        for (String bad : new String[] {"<html>Link expired</html>", "", "#EXTM3U\n", "#EXTM3U\n#EXTINF:4,\nfile:///etc/passwd\n",
                "#EXTM3U\n#EXTINF:4,\nhttp://user:pass@cdn.com/a.ts\n", "#EXTM3U\n#EXT-X-MAP:URI=\"content://x\"\n#EXTINF:4,\na.ts\n",
                "#EXTM3U\n#EXTINF:4,\n{$nope}.ts\n#EXT-X-DEFINE:IMPORT=\"nope\"\n"}) {
            boolean refused = false;
            try {
                Hls.rewrite(bad, base, NAMES);
            } catch (Hls.Bad e) {
                refused = true;
            }
            check(refused, "refused: " + bad);
        }
    }

    private static void guard() throws Exception {
        for (String a : new String[] {"127.0.0.1", "10.1.2.3", "172.16.0.1", "172.31.255.255", "192.168.1.1", "169.254.1.1", "100.64.0.1",
                "0.0.0.0", "224.0.0.251", "255.255.255.255", "192.0.0.8", "::1", "::", "fe80::1", "fc00::1", "fd12::1", "fec0::1", "ff02::1",
                "::ffff:192.168.1.1", "64:ff9b::192.168.1.1", "2002:c0a8:101::1"}) {
            check(!NetGuard.publicAddress(InetAddress.getByName(a)), "private: " + a);
        }
        for (String a : new String[] {"1.1.1.1", "8.8.8.8", "172.32.0.1", "100.128.0.1", "2606:4700:4700::1111", "64:ff9b::8.8.8.8"}) {
            check(NetGuard.publicAddress(InetAddress.getByName(a)), "public: " + a);
        }
        for (String n : new String[] {"localhost", "router", "nas.local", "printer.lan", "fritz.box", "x.home.arpa", "127.1", "2130706433",
                "0x7f.0.0.1", "0177.0.0.1", "192.168.1.1", "[::1]", "a%2e.com", "", "LOCALHOST."}) {
            check(!NetGuard.publicName(n), "home name: " + n);
        }
        for (String n : new String[] {"example.com", "cdn.video.co.uk", "8.8.8.8", "[2606:4700::1111]"}) check(NetGuard.publicName(n), "name: " + n);
        check(!NetGuard.sameNet(InetAddress.getByName("9.9.9.9"), Collections.<java.net.InterfaceAddress>emptyList()), "no networks");
        for (java.net.NetworkInterface n : Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
            for (java.net.InterfaceAddress i : n.getInterfaceAddresses()) {
                if (i.getAddress() instanceof java.net.Inet4Address && i.getNetworkPrefixLength() >= 8) {
                    check(NetGuard.sameNet(i.getAddress(), Arrays.asList(i)), "this phone's own network");
                }
            }
        }
    }

    private static void ads() {
        check(AdBlock.listed("doubleclick.net") && AdBlock.listed("a.b.DoubleClick.net.") && AdBlock.listed("pagead2.googlesyndication.com"), "listed, subdomains");
        check(!AdBlock.listed("notdoubleclick.net") && !AdBlock.listed("net") && !AdBlock.listed("example.com") && !AdBlock.listed(null), "not listed");
        Set<String> off = new HashSet<String>();
        check(AdBlock.blocks(true, off, "ad.doubleclick.net", "video.com", false), "blocked");
        check(!AdBlock.blocks(false, off, "ad.doubleclick.net", "video.com", false), "switch off");
        check(!AdBlock.blocks(true, off, "ad.doubleclick.net", "video.com", true), "never the page itself");
        check(!AdBlock.blocks(true, off, "static.criteo.com", "www.criteo.com", false), "a site's own things");
        off.add("video.com");
        check(!AdBlock.blocks(true, off, "ad.doubleclick.net", "www.video.com", false), "off for this site");
    }

    private static void address() {
        same(WebAddress.go("  example.com/a?b=1 "), "https://example.com/a?b=1", "https first");
        same(WebAddress.go("http://example.com"), "http://example.com", "http when typed");
        same(WebAddress.go("cat videos"), WebAddress.SEARCH + "cat+videos", "search");
        same(WebAddress.go("hello"), WebAddress.SEARCH + "hello", "one word is a search");
        same(WebAddress.go("javascript:alert(1)"), WebAddress.SEARCH + "javascript%3Aalert%281%29", "no script addresses");
        check(WebAddress.go("file:///sdcard/x").startsWith(WebAddress.SEARCH), "no files");
        check(WebAddress.go("  ") == null, "empty");
        List<String> r = new ArrayList<String>();
        WebAddress.visited(r, "https://www.a.com/private/page?q=secret");
        same(r.get(0), "https://www.a.com/", "recent keeps the site only");
        WebAddress.visited(r, "https://b.com/x");
        WebAddress.visited(r, "https://a.com/y");
        same(r, Arrays.asList("https://a.com/", "https://b.com/"), "newest first, one per site");
        for (int i = 0; i < 30; i++) WebAddress.visited(r, "https://s" + i + ".com/");
        same(r.size(), WebAddress.RECENT_MAX, "recent is short");
        List<String> f = new ArrayList<String>();
        check(WebAddress.favorite(f, "https://a.com/show") && f.size() == 1, "added");
        check(!WebAddress.favorite(f, "https://a.com/show") && f.isEmpty(), "removed");
        same(WebAddress.load("[\"https://a.com/\",\"javascript:1\",5]"), Arrays.asList("https://a.com/"), "only web addresses come back");
        same(WebAddress.load("nonsense"), new ArrayList<String>(), "junk");
        same(WebAddress.load(WebAddress.save(r)), r, "round trip");
        for (String u : new String[] {"https://www.youtube.com/watch?v=abc", "https://youtu.be/abc", "https://m.youtube.com/shorts/x", "https://www.twitch.tv/somebody"}) {
            check(WebAddress.tvApp(u), "tv app: " + u);
        }
        for (String u : new String[] {"https://www.youtube.com/", "https://m.youtube.com/results?search_query=x", "https://www.twitch.tv/",
                "https://www.twitch.tv/directory", "https://vimeo.com/1"}) {
            check(!WebAddress.tvApp(u), "not yet a video: " + u);
        }
    }

    // ------------------------------------------------------------------ the relay over real sockets

    /** A small web server that wants a cookie and a Referer on /guarded, and notes what it was sent. */
    private static final class Origin {
        final ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
        final List<String> heads = new CopyOnWriteArrayList<String>();
        final byte[] file = new byte[200_000];
        volatile int live = 0;
        volatile boolean expired;
        final String base;

        Origin() throws IOException {
            for (int i = 0; i < file.length; i++) file[i] = (byte) (i * 31 + i / 251);
            base = "http://127.0.0.1:" + server.getLocalPort();
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    while (!server.isClosed()) {
                        try (Socket s = server.accept()) {
                            answer(s);
                        } catch (IOException ignored) {
                            // closed
                        }
                    }
                }
            });
            t.setDaemon(true);
            t.start();
        }

        private void answer(Socket s) throws IOException {
            BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1));
            String first = in.readLine();
            if (first == null) return;
            Map<String, String> h = new HashMap<String, String>();
            StringBuilder all = new StringBuilder(first).append('\n');
            for (String l = in.readLine(); l != null && !l.isEmpty(); l = in.readLine()) {
                all.append(l).append('\n');
                int c = l.indexOf(':');
                h.put(l.substring(0, c).toLowerCase(Locale.ROOT), l.substring(c + 1).trim());
            }
            heads.add(all.toString());
            String path = first.split(" ")[1];
            if (path.startsWith("http://")) path = path.substring(path.indexOf('/', 7)); // asked as a proxy
            OutputStream out = s.getOutputStream();
            boolean guarded = path.startsWith("/guarded/");
            if (guarded && (expired || !"https://site.com/".equals(h.get("referer")) || !String.valueOf(h.get("cookie")).contains("sid=1"))) {
                send(out, "403 Forbidden", "text/html", "no".getBytes(), "");
                return;
            }
            String p = guarded ? path.substring(8) : path;
            if (p.equals("/master.m3u8")) {
                send(out, "200 OK", "application/x-mpegurl", "#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1,RESOLUTION=640x360\nv/list.m3u8\n".getBytes(), "Set-Cookie: hd=2; Path=/\r\n");
            } else if (p.equals("/v/list.m3u8")) {
                int n = live++;
                send(out, "200 OK", "application/x-mpegurl", ("#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXT-X-MEDIA-SEQUENCE:" + n
                        + "\n#EXT-X-KEY:METHOD=AES-128,URI=\"key\"\n#EXTINF:4,\ns" + n + ".ts\n#EXTINF:4,\ns" + (n + 1) + ".ts\n").getBytes(), "");
            } else if (p.equals("/file.mp4") || p.startsWith("/v/s") || p.equals("/v/key")) {
                String range = h.get("range");
                if (range == null) send(out, "200 OK", "video/mp4", file, "Accept-Ranges: bytes\r\n");
                else {
                    String[] ab = range.substring(6).split("-", -1);
                    int from = Integer.parseInt(ab[0]), to = ab[1].isEmpty() ? file.length - 1 : Integer.parseInt(ab[1]);
                    send(out, "206 Partial Content", "video/mp4", Arrays.copyOfRange(file, from, to + 1),
                            "Content-Range: bytes " + from + "-" + to + "/" + file.length + "\r\n");
                }
            } else if (p.equals("/chunked")) {
                out.write("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n2;x=1\r\nde\r\n0\r\n\r\n".getBytes());
            } else if (p.equals("/to-home")) {
                send(out, "302 Found", "text/plain", new byte[0], "Location: http://192.168.1.1/admin\r\n");
            } else if (p.equals("/to-other")) {
                send(out, "302 Found", "text/plain", new byte[0], "Location: http://localhost:" + server.getLocalPort() + "/file.mp4\r\n");
            } else if (p.equals("/evil.m3u8")) {
                send(out, "200 OK", "application/x-mpegurl", "#EXTM3U\n#EXTINF:4,\nhttp://192.168.1.1/a.ts\n".getBytes(), "");
            } else {
                send(out, "404 Not Found", "text/plain", new byte[0], "");
            }
        }

        private static void send(OutputStream out, String status, String type, byte[] body, String more) throws IOException {
            out.write(("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "\r\nContent-Length: " + body.length + "\r\n" + more + "\r\n").getBytes());
            out.write(body);
            out.flush();
        }
    }

    /** A cookie jar that scopes by host, as CookieManager does. */
    private static final class Jar implements Upstream.Jar {
        final Map<String, String> byHost = new HashMap<String, String>();

        @Override public synchronized String get(String url) {
            String c = byHost.get(URI.create(url).getHost());
            return c == null ? "" : c;
        }

        @Override public synchronized void set(String url, String cookie) {
            String host = URI.create(url).getHost(), one = cookie.split(";")[0];
            String have = byHost.get(host);
            if (have == null) byHost.put(host, one);
            else if (!have.contains(one)) byHost.put(host, have + "; " + one);
        }
    }

    /** The test's origin is on this machine, everything else is judged as on the phone. */
    private static final NetGuard.Rule TEST_RULE = new NetGuard.Rule() {
        @Override public boolean name(String host) { return host.equals("127.0.0.1") || host.equals("localhost") || NetGuard.publicName(host); }

        @Override public boolean address(InetAddress a) { return a.isLoopbackAddress() || NetGuard.publicAddress(a); }
    };

    private static final class Got {
        int status;
        final Map<String, String> h = new HashMap<String, String>();
        byte[] body = new byte[0];

        String text() { return new String(body, StandardCharsets.UTF_8); }
    }

    /** status 0: hung up on without an answer. */
    private static Got ask(PlayServer s, String path, String method, String range) throws IOException {
        Got g = new Got();
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        try (Socket c = new Socket("127.0.0.1", s.port())) {
            c.getOutputStream().write((method + " " + path + " HTTP/1.1\r\nHost: x\r\nConnection: close\r\n"
                    + (range == null ? "" : "Range: " + range + "\r\n") + "\r\n").getBytes(StandardCharsets.US_ASCII));
            InputStream in = c.getInputStream();
            byte[] buf = new byte[8192];
            for (int n = in.read(buf); n >= 0; n = in.read(buf)) all.write(buf, 0, n);
        } catch (java.net.SocketException reset) {
            if (all.size() == 0) return g;
        }
        byte[] raw = all.toByteArray();
        String whole = new String(raw, StandardCharsets.ISO_8859_1);
        int end = whole.indexOf("\r\n\r\n");
        if (end < 0) return g;
        g.status = Integer.parseInt(whole.substring(9, 12));
        for (String l : whole.substring(0, end).split("\r\n")) {
            int colon = l.indexOf(':');
            if (colon > 0) g.h.put(l.substring(0, colon).toLowerCase(Locale.ROOT), l.substring(colon + 1).trim());
        }
        g.body = Arrays.copyOfRange(raw, end + 4, raw.length);
        return g;
    }

    private static List<String> lines(String playlist) {
        List<String> out = new ArrayList<String>();
        for (String l : playlist.split("\n")) if (!l.isEmpty() && l.charAt(0) != '#') out.add(l);
        return out;
    }

    private static void relay() throws Exception {
        final Origin o = new Origin();
        Jar jar = new Jar();
        jar.byHost.put("127.0.0.1", "sid=1");
        jar.byHost.put("other.com", "secret=9");
        Upstream up = new Upstream(jar, TEST_RULE, null);
        Upstream.As as = new Upstream.As("PageAgent/1", "https://site.com/", "https://site.com");

        // the look and the choice
        WebFind.Video guarded = new WebFind.Video(o.base + "/guarded/master.m3u8", WebFind.HLS, "https://site.com/", "", "PageAgent/1", 0);
        WebProbe.look(guarded, up);
        check(guarded.master && !guarded.dead && guarded.live && guarded.height == 360, "looked at with cookie and Referer");
        same(guarded.children, new HashSet<String>(Arrays.asList(o.base + "/guarded/v/list.m3u8")), "its variants");
        check(!WebProbe.plain(guarded, up), "wants a cookie and a Referer: through the phone");
        WebFind.Video open = new WebFind.Video(o.base + "/master.m3u8", WebFind.HLS, "https://site.com/", "", "PageAgent/1", 0);
        int from = o.heads.size();
        check(WebProbe.plain(open, up), "open to anyone: the plain link");
        check(o.heads.size() > from, "asked");
        for (String head : o.heads.subList(from, o.heads.size())) {
            check(!head.contains("Cookie:") && !head.contains("Referer:") && !head.contains("PageAgent"), "the bare test is bare: " + head);
        }
        check(WebProbe.plain(new WebFind.Video(o.base + "/file.mp4", WebFind.MP4, "", "", "", 0), up), "a plain file");
        check(!WebProbe.plain(new WebFind.Video(o.base + "/guarded/file.mp4", WebFind.MP4, "", "", "", 0), up), "a guarded file");
        ProxySelector proxy = new ProxySelector() {
            @Override public List<Proxy> select(URI uri) {
                return Arrays.asList(new Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", o.server.getLocalPort())));
            }

            @Override public void connectFailed(URI uri, SocketAddress sa, IOException e) { }
        };
        Upstream proxied = new Upstream(jar, TEST_RULE, proxy);
        check(!WebProbe.plain(open, proxied), "behind a proxy: through the phone");
        proxied.proxyLogin = "Basic dTpw";
        try (Upstream.Reply r = proxied.get("http://video.example.invalid/file.mp4", null, as)) {
            same(r.status, 200, "through the proxy");
        }
        String last = o.heads.get(o.heads.size() - 1);
        check(last.startsWith("GET http://video.example.invalid/file.mp4 ") && last.contains("Proxy-Authorization: Basic dTpw"), last);
        WebFind.Video gone = new WebFind.Video(o.base + "/nope.mp4", WebFind.MP4, "", "", "", 0);
        WebProbe.look(gone, up);
        check(gone.dead && gone.expired, "a link that is gone");
        WebFind.Video size = new WebFind.Video(o.base + "/file.mp4", WebFind.MP4, "", "", "", 0);
        WebProbe.look(size, up);
        same(size.bytes, 200_000L, "the size");

        // Upstream itself
        try (Upstream.Reply r = up.get(o.base + "/chunked", null, as)) {
            same(WebRelay.text(r.body, 100), "abcde", "chunked");
        }
        check(jar.byHost.get("127.0.0.1").contains("hd=2"), "cookies a playlist sets are kept for its host");
        int before = o.heads.size();
        try (Upstream.Reply r = up.get(o.base + "/to-other", null, as)) {
            same(r.status, 200, "followed");
        }
        check(o.heads.get(before).contains("sid=1") && !o.heads.get(before + 1).contains("Cookie:"), "no cookie travels to another host");
        for (String bad : new String[] {o.base + "/to-home", "http://192.168.1.1/", "http://router/", "ftp://a.com/x", "file:///etc/passwd", "http://u:p@a.com/"}) {
            boolean refused = false;
            try {
                up.get(bad, null, as).close();
            } catch (IOException e) {
                refused = true;
            }
            check(refused, "refused: " + bad);
        }
        boolean refused = false;
        try {
            new Upstream(jar, NetGuard.PUBLIC, null).get(o.base + "/file.mp4", null, as).close();
        } catch (Upstream.Blocked e) {
            refused = true;
        }
        check(refused, "the real rule never goes to this machine");

        // the relay behind PlayServer
        final int[] expired = {0};
        WebRelay web = new WebRelay(up, as, o.base + "/guarded/master.m3u8", true);
        web.listener = new WebRelay.Listener() {
            @Override public void expired() { expired[0]++; }
        };
        InetAddress tv = InetAddress.getByName("127.0.0.1");
        try (PlayServer s = new PlayServer(web, tv, 60_000, null)) {
            String path = s.path(), root = path.substring(0, path.lastIndexOf('/') + 1);
            check(path.matches("/[0-9a-f]{32}/0\\.m3u8"), "a random path: " + path);
            Got master = ask(s, path, "GET", null);
            same(master.status, 200, "master");
            String variant = lines(master.text()).get(0);
            check(variant.matches("[0-9a-z]+\\.m3u8") && !master.text().contains("http"), "only our names: " + master.text());
            Got list = ask(s, root + variant, "GET", null);
            List<String> seg = lines(list.text());
            check(seg.size() == 2 && seg.get(0).endsWith(".ts") && list.text().contains("URI=\""), list.text());
            Got again = ask(s, root + variant, "GET", null);
            check(!again.text().equals(list.text()), "a live playlist is fetched again");
            same(lines(again.text()).get(0), seg.get(1), "the same segment keeps its name");
            Got bytes = ask(s, root + seg.get(0), "GET", null);
            check(bytes.status == 200 && Arrays.equals(bytes.body, o.file), "a segment, whole");
            same(bytes.h.get("content-type"), "video/mp4", "type");
            Got part = ask(s, root + seg.get(0), "GET", "bytes=100-199");
            check(part.status == 206 && Arrays.equals(part.body, Arrays.copyOfRange(o.file, 100, 200)), "a byte range");
            same(part.h.get("content-range"), "bytes 100-199/200000", "range header");
            Got head = ask(s, root + seg.get(0), "HEAD", null);
            check(head.status == 200 && head.body.length == 0 && "200000".equals(head.h.get("content-length")), "HEAD");
            same(ask(s, root + "zz.ts", "GET", null).status, 404, "a name never handed out");
            same(ask(s, root + "../file.mp4", "GET", null).status, 404, "no way around");
            same(ask(s, root + o.base + "/file.mp4", "GET", null).status, 404, "no open proxy");
            same(ask(s, "/file.mp4", "GET", null).status, 404, "nothing outside the random path");
            same(ask(s, path, "POST", null).status, 405, "only GET and HEAD");
            same(expired[0], 0, "still good");
            o.expired = true;
            same(ask(s, path, "GET", null).status, 403, "refused upstream");
            same(expired[0], 1, "and the phone hears it");
            o.expired = false;
        }
        try (PlayServer s = new PlayServer(web, InetAddress.getByName("10.9.9.9"), 60_000, null)) {
            same(ask(s, s.path(), "GET", null).status, 0, "only the TV gets answers");
        }
        WebRelay evil = new WebRelay(up, as, o.base + "/evil.m3u8", true);
        try (PlayServer s = new PlayServer(evil, tv, 60_000, null)) {
            String root = s.path().substring(0, s.path().lastIndexOf('/') + 1);
            String seg = lines(ask(s, s.path(), "GET", null).text()).get(0);
            same(ask(s, root + seg, "GET", null).status, 403, "a playlist cannot reach the router");
        }
        o.server.close();
    }

    /** What must stay true of the sources themselves. */
    private static void sources() throws IOException {
        File root = new File(System.getProperty("link.root", "link"));
        String manifest = read(new File(root, "AndroidManifest.xml"));
        check(manifest.contains("android:allowBackup=\"false\"") && manifest.contains("@xml/data_extraction_rules"), "no backup");
        String rules = read(new File(root, "res/xml/data_extraction_rules.xml"));
        check(rules.split("domain=\"root\"", -1).length == 3, "web data is under root: excluded from backup and transfer");
        int at = manifest.indexOf("android:name=\".BrowserActivity\"");
        check(at > 0 && manifest.substring(at, manifest.indexOf("/>", at)).contains("android:exported=\"false\""), "declared, not exported");
        for (String n : new String[] {"BrowserActivity", "WebFind", "WebProbe", "WebRelay", "Upstream", "Hls", "WebAddress", "AdBlock", "NetGuard"}) {
            String code = read(new File(root, "src/com/nokoding/visorlink/" + n + ".java"));
            check(!code.contains("Log.") && !code.contains("LinkLog") && !code.contains("printStackTrace") && !code.contains("System.out"),
                    n + " logs nothing");
            check(!code.contains("addJavascriptInterface(") && !code.contains("setWebContentsDebuggingEnabled") && !code.contains("handler.proceed()"),
                    n + " keeps the web view shut");
        }
        String browser = read(new File(root, "src/com/nokoding/visorlink/BrowserActivity.java"));
        check(browser.contains("handler.cancel(); // never on a bad certificate") && browser.contains("setAllowFileAccess(false)")
                && browser.contains("setSafeBrowsingEnabled(true)"), "settings");
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }
}
