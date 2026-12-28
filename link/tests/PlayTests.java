package com.nokoding.visorlink;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** JVM tests for PLAY ON TV (1.13): the rules, the file server over real sockets, and the asking. Run with link/tools/test.sh. */
public final class PlayTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void same(Object got, Object want, String what) {
        check(want == null ? got == null : want.equals(got), what + " (got " + got + ")");
    }

    public static void main(String[] args) throws Exception {
        files();
        links();
        ranges();
        server();
        asking();
        overTheWire();
        takingBack();
        System.out.println(pass + " passed, " + fail + " failed (play tests)");
        if (fail > 0) System.exit(1);
    }

    private static void files() {
        System.out.println("[play: names, types, picture]");
        check(PlayFile.isVideo("video/mp4", null), "video type");
        check(PlayFile.isVideo("application/octet-stream", "a.MKV"), "mkv by name");
        check(PlayFile.isVideo(null, "a.webm"), "no type, video name");
        check(!PlayFile.isVideo("image/png", "a.mp4"), "a picture is not a video");
        check(!PlayFile.isVideo(null, "secret.xml"), "xml is not");
        same(PlayFile.ending("Film.MKV", "video/mp4"), "mkv", "the name's ending wins");
        same(PlayFile.ending("1000012345", "video/quicktime"), "mov", "ending from type");
        same(PlayFile.ending(null, null), "mp4", "ending fallback");
        same(PlayFile.type("video/*", "mkv"), "video/x-matroska", "a wildcard type is replaced");
        same(PlayFile.type("video/mp4; codecs=x", "mov"), "video/mp4", "parameters dropped");
        same(PlayFile.title("/sdcard/x/My Film.mp4"), "My Film", "title without folders and ending");
        same(PlayFile.title("a\u202Eb\nc.mp4"), "ab c", "direction and control marks");
        same(PlayFile.title(""), "Video", "empty title");
        check(PlayFile.title(new String(new char[500]).replace('\0', 'x')).length() == 200, "long title");
        same(PlayFile.urlName("My Film (2024) \u00fc.mp4", "mp4"), "My_Film_2024.mp4", "clean address name");
        same(PlayFile.urlName("../..", "mp4"), "video.mp4", "dots only");
        same(PlayFile.urlName("\u65e5\u672c.mkv", "mkv"), "video.mkv", "no letters left");
        check(PlayFile.urlName("x y?z#w%20&.mp4", "mp4").matches("[A-Za-z0-9._-]+"), "nothing that needs encoding");
        same(PlayFile.warning(1920, 1080, "video/avc", 8, 3), "", "1080p is fine");
        same(PlayFile.warning(1080, 1920, "video/hevc", 1, -1), "", "portrait 1080p is fine");
        check(PlayFile.warning(3840, 2160, "video/hevc", 1, 3).contains("3840 BY 2160"), "4K warns");
        check(PlayFile.warning(2560, 1440, "video/avc", -1, -1).contains("ABOVE FULL HD"), "1440p warns");
        check(PlayFile.warning(1920, 1080, "video/dolby-vision", -1, -1).startsWith("DOLBY"), "Dolby Vision warns");
        check(PlayFile.warning(1920, 1080, "video/hevc", 2, -1).contains("10 BIT"), "HEVC Main10 warns");
        check(PlayFile.warning(1280, 720, "video/avc", 0x10, -1).contains("10 BIT"), "High10 warns");
        check(PlayFile.warning(1280, 720, "video/x-vnd.on2.vp9", 4, -1).contains("10 BIT"), "VP9 profile 2 warns");
        check(PlayFile.warning(1280, 720, "video/hevc", -1, PlayFile.TRANSFER_PQ).contains("10 BIT"), "HDR transfer warns");
        same(PlayFile.warning(0, 0, "", -1, -1), "", "unknown says nothing");
    }

    private static void links() {
        System.out.println("[play: shares and links]");
        String self = "com.nokoding.visorlink";
        same(PlayLink.video(Arrays.asList("content://media/external/video/5"), self), "content://media/external/video/5", "a content video");
        same(PlayLink.video(Arrays.asList("file:///data/data/com.nokoding.visorlink/shared_prefs/visorlink.xml"), self), null, "no file address");
        same(PlayLink.video(Arrays.asList("content://com.nokoding.visorlink.files/x"), self), null, "not our own");
        same(PlayLink.video(Arrays.asList("content://0@com.nokoding.visorlink/x"), self), null, "not our own with a user");
        same(PlayLink.video(Arrays.asList("content://com%2Enokoding.visorlink/x"), self), null, "no encoded authority");
        same(PlayLink.video(Arrays.asList("content://a/1", "content://a/2"), self), null, "one only");
        same(PlayLink.video(Collections.<String>emptyList(), self), null, "none");
        same(PlayLink.first("Look: https://youtu.be/dQw4w9WgXcQ?t=3."), "https://youtu.be/dQw4w9WgXcQ?t=3", "link in text, no final dot");
        same(PlayLink.first("(see http://a.example/x_(1).mp4) and https://b.example"), "http://a.example/x_(1).mp4", "first wins, brackets kept");
        same(PlayLink.first("HTTPS://A.EXAMPLE/V.MP4"), "HTTPS://A.EXAMPLE/V.MP4", "capitals");
        same(PlayLink.first("file:///etc/passwd content://x ftp://y javascript:alert(1)"), null, "only http and https");
        same(PlayLink.first("https://user:pw@example.com/a.mp4"), null, "no user name");
        same(PlayLink.first("no link"), null, "no link");
        same(PlayLink.first(null), null, "null");
        check(PlayLink.kind("https://www.youtube.com/shorts/abc") == PlayLink.SITE, "youtube");
        check(PlayLink.kind("https://m.youtube.com/watch?v=x") == PlayLink.SITE, "m.youtube");
        check(PlayLink.kind("https://clips.twitch.tv/x") == PlayLink.SITE, "twitch clips");
        check(PlayLink.kind("https://notyoutube.com/x") == PlayLink.UNKNOWN, "a look alike");
        check(PlayLink.kind("https://youtube.com.evil.example/x") == PlayLink.UNKNOWN, "a suffix trick");
        check(PlayLink.kind("https://www.netflix.com/watch/1") == PlayLink.PROTECTED, "netflix");
        check(PlayLink.kind("https://a.example/film.mkv?token=1") == PlayLink.DIRECT, "direct mkv");
        check(PlayLink.kind("https://a.example/live/index.m3u8") == PlayLink.DIRECT, "hls");
        check(PlayLink.kind("https://a.example/watch?f=a.mp4") == PlayLink.UNKNOWN, "ending in the query does not count");
        check(PlayLink.kind("https://a.mp4") == PlayLink.UNKNOWN, "a host ending in mp4");
        same(PlayLink.pathType("https://a.example/x.mpd"), PlayFile.DASH, "dash");
        same(PlayLink.served("text/html; charset=utf-8", "https://a.example/x"), null, "a page is no video");
        same(PlayLink.served("video/webm", "https://a.example/x"), "video/webm", "served video");
        same(PlayLink.served("application/vnd.apple.mpegurl", "https://a.example/x"), PlayFile.HLS, "served hls");
        same(PlayLink.served("application/octet-stream", "https://a.example/x.mp4"), "video/mp4", "octet stream with a video path");
        same(PlayLink.served("application/octet-stream", "https://a.example/x"), null, "octet stream alone");
        same(PlayLink.served("", "https://a.example/x"), null, "no type");
        same(PlayLink.nameOf("https://a.example/d/My%20Film.mp4?x=1"), "My Film", "name from the path");
        same(PlayLink.nameOf("https://a.example/"), "", "no name");
    }

    private static String r(String header, long size) {
        long[] r = PlayServer.range(header, size);
        return r == null ? "416" : r[0] + "-" + r[1] + (r[2] == 1 ? " part" : " whole");
    }

    private static void ranges() {
        System.out.println("[play: ranges]");
        same(r(null, 100), "0-99 whole", "none");
        same(r("bytes=0-", 100), "0-99 part", "open end");
        same(r("bytes=10-19", 100), "10-19 part", "middle");
        same(r("bytes=90-500", 100), "90-99 part", "end clamped");
        same(r("bytes=-5", 100), "95-99 part", "suffix");
        same(r("bytes=-500", 100), "0-99 part", "long suffix");
        same(r("bytes=100-", 100), "416", "past the end");
        same(r("bytes=-0", 100), "416", "empty suffix");
        same(r("bytes=5-4", 100), "0-99 whole", "backwards is ignored");
        same(r("bytes=0-1,5-6", 100), "0-99 whole", "several are ignored");
        same(r("bytes=99999999999999999999-", 100), "0-99 whole", "too long a number is ignored");
        same(r("bytes=4294967296-4294967297", 5_000_000_000L), "4294967296-4294967297 part", "past 4 GB");
    }

    /** What one request got. */
    private static final class Got {
        int status;
        String head = "";
        byte[] body = new byte[0];

        String header(String name) {
            for (String l : head.split("\r\n")) if (l.regionMatches(true, 0, name + ":", 0, name.length() + 1)) return l.substring(name.length() + 1).trim();
            return null;
        }
    }

    private static Got read(InputStream in, boolean headOnly) throws IOException {
        Got g = new Got();
        ByteArrayOutputStream h = new ByteArrayOutputStream();
        while (!h.toString("US-ASCII").endsWith("\r\n\r\n")) {
            int c = in.read();
            if (c < 0) return g;
            h.write(c);
        }
        g.head = h.toString("US-ASCII");
        g.status = Integer.parseInt(g.head.substring(9, 12));
        String n = g.header("Content-Length");
        if (!headOnly && n != null) {
            g.body = new byte[Integer.parseInt(n)];
            int at = 0;
            while (at < g.body.length) {
                int k = in.read(g.body, at, g.body.length - at);
                if (k < 0) break;
                at += k;
            }
        }
        return g;
    }

    private static Socket connect(PlayServer s) throws IOException {
        Socket c = new Socket("127.0.0.1", s.port());
        c.setSoTimeout(5000);
        return c;
    }

    private static void write(Socket c, String request) throws IOException {
        c.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
        c.getOutputStream().flush();
    }

    private static Got ask(PlayServer s, String method, String path, String headers) throws IOException {
        try (Socket c = connect(s)) {
            write(c, method + " " + path + " HTTP/1.1\r\nHost: x\r\n" + headers + "Connection: close\r\n\r\n");
            return read(c.getInputStream(), method.equals("HEAD"));
        }
    }

    private static PlayServer.Source source(final FileChannel ch, final long size) {
        return new PlayServer.Source() {
            @Override public long size() { return size; }
            @Override public int read(ByteBuffer into, long position) throws IOException { return ch.read(into, position); }
        };
    }

    private static void server() throws Exception {
        System.out.println("[play: the file server]");
        final byte[] data = new byte[700_000];
        new Random(7).nextBytes(data);
        File f = File.createTempFile("play", ".bin");
        f.deleteOnExit();
        try (RandomAccessFile w = new RandomAccessFile(f, "rw")) { w.write(data); }
        InetAddress me = InetAddress.getByName("127.0.0.1");
        try (RandomAccessFile file = new RandomAccessFile(f, "r")) {
            final PlayServer s = new PlayServer(source(file.getChannel(), data.length), "Film.mp4", "video/mp4", me, 60_000, null);
            check(s.path().matches("/[0-9a-f]{32}/Film\\.mp4"), "random path and name: " + s.path());
            same(s.url(InetAddress.getByName("192.168.1.20")), "http://192.168.1.20:" + s.port() + s.path(), "the address");
            check(s.url(InetAddress.getByName("fd00::1%1")).startsWith("http://[fd00:"), "IPv6 in brackets");
            check(!s.url(InetAddress.getByName("fd00::1%1")).contains("%"), "no zone");

            Got g = ask(s, "GET", s.path(), "");
            check(g.status == 200 && Arrays.equals(g.body, data), "the whole file");
            same(g.header("Content-Type"), "video/mp4", "type");
            same(g.header("Accept-Ranges"), "bytes", "ranges offered");
            g = ask(s, "HEAD", s.path(), "");
            check(g.status == 200 && g.body.length == 0, "HEAD has no body");
            same(g.header("Content-Length"), String.valueOf(data.length), "HEAD length");
            g = ask(s, "GET", s.path(), "Range: bytes=100000-199999\r\n");
            check(g.status == 206 && Arrays.equals(g.body, Arrays.copyOfRange(data, 100000, 200000)), "a range");
            same(g.header("Content-Range"), "bytes 100000-199999/700000", "content range");
            g = ask(s, "GET", s.path(), "range: bytes=-1000\r\n");
            check(g.status == 206 && Arrays.equals(g.body, Arrays.copyOfRange(data, data.length - 1000, data.length)), "a suffix range");
            g = ask(s, "GET", s.path(), "Range: bytes=700000-\r\n");
            check(g.status == 416, "416");
            same(g.header("Content-Range"), "bytes */700000", "416 range");

            check(ask(s, "GET", "/", "").status == 404, "no listing");
            check(ask(s, "GET", "/Film.mp4", "").status == 404, "no path without the secret");
            check(ask(s, "GET", s.path() + "/..", "").status == 404, "nothing beside it");
            check(ask(s, "GET", s.path().substring(0, 34), "").status == 404, "no directory");
            check(ask(s, "GET", s.path() + "?x=1", "").status == 404, "no query");
            check(ask(s, "PUT", s.path(), "").status == 405, "GET and HEAD only");

            // keep-alive: two requests on one connection
            try (Socket c = connect(s)) {
                write(c, "GET " + s.path() + " HTTP/1.1\r\nRange: bytes=0-9\r\n\r\n");
                Got a = read(c.getInputStream(), false);
                write(c, "GET " + s.path() + " HTTP/1.1\r\nRange: bytes=10-19\r\n\r\n");
                Got b = read(c.getInputStream(), false);
                check(a.status == 206 && b.status == 206 && Arrays.equals(b.body, Arrays.copyOfRange(data, 10, 20)), "keep-alive");
                same(a.header("Connection"), "keep-alive", "says so");
            }

            // several at once, each reading its own part
            List<Thread> threads = new ArrayList<>();
            final boolean[] ok = new boolean[6];
            for (int i = 0; i < ok.length; i++) {
                final int n = i;
                Thread t = new Thread(() -> {
                    try {
                        Got p = ask(s, "GET", s.path(), "Range: bytes=" + n * 1000 + "-\r\n");
                        ok[n] = Arrays.equals(p.body, Arrays.copyOfRange(data, n * 1000, data.length));
                    } catch (IOException ignored) {
                        // stays false
                    }
                });
                t.start();
                threads.add(t);
            }
            for (Thread t : threads) t.join(10_000);
            for (int i = 0; i < ok.length; i++) check(ok[i], "connection " + i + " got its own part");

            // more idle connections than the limit: a new one still gets through
            List<Socket> idle = new ArrayList<>();
            for (int i = 0; i < PlayServer.AT_ONCE + 3; i++) idle.add(connect(s));
            check(ask(s, "GET", s.path(), "Range: bytes=0-0\r\n").status == 206, "old connections make room");
            for (Socket c : idle) c.close();

            Socket held = connect(s);
            s.close();
            int after;
            try {
                after = held.getInputStream().read();
            } catch (IOException e) {
                after = -1;
            }
            check(after == -1, "close hangs up");
            held.close();
            boolean refused = false;
            try (Socket c = new Socket("127.0.0.1", s.port())) {
                c.setSoTimeout(2000);
                refused = c.getInputStream().read() == -1;
            } catch (IOException e) {
                refused = true;
            }
            check(refused, "nothing listens after close");

            // another address than the TV's gets nothing
            PlayServer other = new PlayServer(source(file.getChannel(), data.length), "a.mp4", "video/mp4", InetAddress.getByName("10.9.9.9"), 60_000, null);
            Got n;
            try {
                n = ask(other, "GET", other.path(), "");
            } catch (IOException e) {
                n = new Got();
            }
            check(n.status == 0, "only the TV's address");
            other.close();

            // ten quiet minutes, shortened
            final boolean[] ran = {false};
            PlayServer quiet = new PlayServer(source(file.getChannel(), data.length), "a.mp4", "video/mp4", me, 400, () -> ran[0] = true);
            Thread.sleep(250);
            check(ask(quiet, "GET", quiet.path(), "Range: bytes=0-0\r\n").status == 206 && !quiet.closed(), "a request keeps it up");
            Thread.sleep(250);
            check(!quiet.closed(), "still up after the first request");
            Thread.sleep(700);
            check(quiet.closed() && ran[0], "it ends when nothing asks");

            // a file that got shorter ends the connection, no made up bytes
            PlayServer shorter = new PlayServer(source(file.getChannel(), data.length + 100), "a.mp4", "video/mp4", me, 60_000, null);
            Got cut = ask(shorter, "GET", shorter.path(), "");
            check(cut.status == 200 && cut.body[cut.body.length - 1] == 0 && cut.body.length == data.length + 100, "short file is cut off");
            shorter.close();
        }
    }

    private static PlayHttp.Reply reply(int status, String body) { return new PlayHttp.Reply(status, body, status >= 0); }

    /** A TV that gives these answers in turn. */
    private static final class FakeTv implements PlayAsk.Tv {
        final ArrayDeque<PlayHttp.Reply> posts = new ArrayDeque<>(), gets = new ArrayDeque<>();
        final List<String> shown = new ArrayList<>();
        int seconds, stopAt = 1000;

        @Override public PlayHttp.Reply post() { return posts.size() > 1 ? posts.poll() : posts.peek(); }
        @Override public PlayHttp.Reply get() { return gets.size() > 1 ? gets.poll() : gets.peek(); }
        @Override public boolean second() { return ++seconds < stopAt; }
        @Override public void waiting(PlayAsk.Answer a) { shown.add(a.title); }
    }

    private static String last(int id, String state) { return "{\"v\":1,\"players\":[],\"last\":{\"id\":" + id + ",\"state\":\"" + state + "\",\"player\":\"VLC\"}}"; }

    private static int what(int status, String body) { return PlayAsk.read(status, body).what; }

    private static void asking() {
        System.out.println("[play: asking]");
        PlayAsk.Answer a = PlayAsk.read(200, "{\"state\":\"opened\",\"id\":7,\"player\":\"VLC\",\"package\":\"org.videolan.vlc\"}");
        check(a.what == PlayAsk.OPENED && a.title.equals("PLAYING IN VLC"), "opened");
        check(what(202, "{\"state\":\"choosing\",\"id\":7}") == PlayAsk.CHOOSING, "choosing");
        same(PlayAsk.read(409, "{\"state\":\"asking\",\"id\":7,\"why\":\"game\"}").title, "A GAME IS ON THE TV", "game");
        same(PlayAsk.read(409, "{\"why\":\"call\",\"id\":7}").title, "A CALL IS ON THE TV", "call");
        same(PlayAsk.read(409, "{\"why\":\"cast\",\"id\":7}").title, "A CAST IS ON THE TV", "cast");
        check(what(404, "{\"error\":\"noplayer\",\"hint\":\"VLC\"}") == PlayAsk.NO_PLAYER, "no player");
        same(PlayAsk.read(404, "{\"error\":\"noapp\",\"hint\":\"YouTube\"}").title, "NO YOUTUBE APP ON THE TV", "no app");
        check(what(404, "{\"error\":\"not found\"}") == PlayAsk.OLD, "old Visor");
        check(what(404, "") == PlayAsk.OLD, "old Visor, empty");
        check(what(400, "{\"error\":\"player\"}") == PlayAsk.BAD_PLAYER, "bad player");
        check(what(400, "{\"error\":\"host\"}") == PlayAsk.REFUSED && what(400, "{\"error\":\"url\"}") == PlayAsk.REFUSED
                && what(400, "{\"error\":\"type\"}") == PlayAsk.REFUSED, "refused links");
        check(what(400, "{\"error\":\"version\"}") == PlayAsk.ERROR, "version");
        check(what(503, "{\"error\":\"busy\"}") == PlayAsk.BUSY && what(503, "{\"error\":\"overlay\"}") == PlayAsk.OVERLAY, "503");
        check(what(500, "{\"error\":\"open\"}") == PlayAsk.FAILED, "500");
        check(what(401, "") == PlayAsk.UNPAIRED, "401");
        check(what(-1, "") == PlayAsk.NOT_FOUND, "no answer");
        check(what(418, "nonsense") == PlayAsk.ERROR, "other");

        String body = PlayAsk.body("http://192.168.1.20:4/ab/film.mp4", "A \"b\"", "video/mp4", "");
        check(body.contains("\"v\":1") && body.contains("http://192.168.1.20:4/ab/film.mp4") && !body.contains("player"), "body: " + body);
        check(PlayAsk.body("u", "", "", "org.videolan.vlc").equals("{\"v\":1,\"url\":\"u\",\"player\":\"org.videolan.vlc\"}")
                || PlayAsk.body("u", "", "", "org.videolan.vlc").contains("\"player\":\"org.videolan.vlc\""), "player in the body");

        FakeTv tv = new FakeTv();
        tv.posts.add(reply(409, "{\"state\":\"asking\",\"id\":7,\"why\":\"game\"}"));
        tv.gets.add(reply(200, last(7, "asking")));
        tv.gets.add(reply(200, last(7, "choosing")));
        tv.gets.add(reply(200, last(7, "choosing")));
        tv.gets.add(reply(200, last(7, "opened")));
        a = PlayAsk.run(tv);
        check(a.what == PlayAsk.OPENED && a.player.equals("VLC"), "asked, picked, opened");
        same(tv.shown, Arrays.asList("A GAME IS ON THE TV", "PICK A PLAYER ON THE TV"), "both questions shown once");

        for (String[] c : new String[][] {{"cancelled", "" + PlayAsk.CANCELLED}, {"expired", "" + PlayAsk.EXPIRED}, {"failed", "" + PlayAsk.FAILED}}) {
            tv = new FakeTv();
            tv.posts.add(reply(202, "{\"id\":3}"));
            tv.gets.add(reply(200, last(3, c[0])));
            check(PlayAsk.run(tv).what == Integer.parseInt(c[1]), c[0]);
        }
        tv = new FakeTv();
        tv.posts.add(reply(202, "{\"id\":3}"));
        tv.gets.add(reply(200, "{\"v\":1,\"players\":[]}"));
        check(PlayAsk.run(tv).what == PlayAsk.EXPIRED, "Visor restarted");
        tv = new FakeTv();
        tv.posts.add(reply(202, "{\"id\":3}"));
        tv.gets.add(reply(-1, ""));
        check(PlayAsk.run(tv).what == PlayAsk.NOT_FOUND && tv.seconds == 5, "five silent asks");
        tv = new FakeTv();
        tv.posts.add(reply(202, "{\"id\":3}"));
        tv.gets.add(reply(200, last(3, "choosing")));
        check(PlayAsk.run(tv).what == PlayAsk.EXPIRED && tv.seconds == PlayAsk.MOST_ASKS, "it gives up");
        tv = new FakeTv();
        tv.stopAt = 2;
        tv.posts.add(reply(202, "{\"id\":3}"));
        tv.gets.add(reply(200, last(3, "choosing")));
        check(PlayAsk.run(tv).what == PlayAsk.STOPPED, "cancelled on the phone");
        tv = new FakeTv();
        tv.posts.add(reply(429, "{}"));
        tv.posts.add(reply(200, "{\"id\":1,\"player\":\"NOVA\"}"));
        check(PlayAsk.run(tv).what == PlayAsk.OPENED, "too many requests: wait and send again");

        PlayAsk.Menu m = PlayAsk.menu(200, "{\"v\":1,\"players\":[{\"name\":\"VLC\",\"package\":\"org.videolan.vlc\"},{\"name\":\"\",\"package\":\"x\"},"
                + "{\"name\":\"Bad\",\"package\":\"a b\"}],\"player\":\"org.videolan.vlc\",\"ask\":true}");
        check(m != null && m.players.size() == 1 && m.players.get(0).name.equals("VLC") && m.chosen.equals("org.videolan.vlc") && m.ask, "players");
        check(PlayAsk.menu(404, "{}") == null && PlayAsk.menu(200, "x") == null && PlayAsk.menu(-1, "") == null, "no players answer");
    }

    /** The request on a real socket: the body is built with the address of that connection. */
    private static void overTheWire() throws Exception {
        System.out.println("[play: the request]");
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            final StringBuilder got = new StringBuilder();
            Thread t = new Thread(() -> {
                try (Socket c = server.accept()) {
                    InputStream in = c.getInputStream();
                    while (got.indexOf("\r\n\r\n") < 0) got.append((char) in.read());
                    int n = Integer.parseInt(got.substring(got.indexOf("Content-Length: ") + 16).split("\r\n")[0]);
                    for (int i = 0; i < n; i++) got.append((char) in.read());
                    OutputStream out = c.getOutputStream();
                    out.write("HTTP/1.1 202 Accepted\r\nContent-Length: 8\r\nConnection: close\r\n\r\n{\"id\":9}".getBytes(StandardCharsets.US_ASCII));
                } catch (IOException ignored) {
                    // the checks below fail
                }
            });
            t.start();
            PlayHttp.Reply r = PlayHttp.call("127.0.0.1", server.getLocalPort(), PlayAsk.PATH, "tok", local -> "{\"from\":\"" + local.getHostAddress() + "\"}");
            t.join(5000);
            check(r.status == 202 && r.body.equals("{\"id\":9}") && r.reached, "answer read");
            String s = got.toString();
            check(s.startsWith("POST /play HTTP/1.1\r\n") && s.contains("X-Visor-Token: tok\r\n") && s.contains("X-Visor-App: " + Http.APP_VERSION + "\r\n"), "head");
            check(s.endsWith("{\"from\":\"127.0.0.1\"}"), "the connection's own address");
        }
        int closed;
        try (ServerSocket s = new ServerSocket(0)) { closed = s.getLocalPort(); }
        PlayHttp.Reply r = PlayHttp.call("127.0.0.1", closed, PlayAsk.PATH, "tok", null);
        check(r.status == -1 && !r.reached, "nothing there, nothing sent");
    }

    /** 1.17 STOP and CANCEL: the words for every answer, the order of the requests, and both on a real socket. */
    private static void takingBack() throws Exception {
        System.out.println("[play: stop and cancel on the TV]");
        same(PlayAsk.stopped(200, "{\"state\":\"stopped\",\"how\":\"session\"}").title, "STOPPED ON THE TV", "stopped");
        same(PlayAsk.stopped(200, "{\"state\":\"withdrawn\"}").title, "STOPPED ON THE TV", "nothing was playing yet");
        check(PlayAsk.stopped(200, "{\"state\":\"nothing\"}").what == PlayAsk.NOTHING_THERE, "nothing of ours");
        same(PlayAsk.stopped(200, "{\"state\":\"still\"}").help, "STOP IT WITH THE TV REMOTE.", "still playing");
        for (int old : new int[] {404, 405}) {
            check(PlayAsk.stopped(old, "").help.contains("NEEDS VISOR 2.67"), "stop, older Visor " + old);
            check(PlayAsk.takenBack(old, "").help.contains("NEEDS VISOR 2.67"), "cancel, older Visor " + old);
        }
        check(PlayAsk.stopped(401, "").what == PlayAsk.UNPAIRED && PlayAsk.stopped(-1, "").what == PlayAsk.NOT_FOUND
                && PlayAsk.stopped(200, "x").what == PlayAsk.ERROR, "stop, other answers");
        same(PlayAsk.takenBack(200, "{\"state\":\"cancelled\",\"id\":0}").help, "THE CARD ON THE TV IS CLOSED.", "the store hint too");
        check(PlayAsk.takenBack(200, "{\"state\":\"none\"}").what == PlayAsk.TAKEN_BACK, "there was no card");
        check(PlayAsk.read(409, "{\"error\":\"cancelled\"}").what == PlayAsk.CANCELLED, "a POST that was taken back is not a question");

        final List<String> asked = new java.util.ArrayList<String>();
        PlayAsk.Back tv = new PlayAsk.Back() {
            @Override public PlayHttp.Reply delete() {
                asked.add("delete");
                return new PlayHttp.Reply(200, "{\"state\":\"cancelled\"}", true);
            }

            @Override public PlayHttp.Reply stop() {
                asked.add("stop");
                return new PlayHttp.Reply(200, "{\"state\":\"stopped\"}", true);
            }
        };
        PlayAsk.again(tv, false, new PlayHttp.Reply(202, "{\"id\":3}", true));
        same(asked, Arrays.asList("delete"), "cancel, then the card came: taken back again");
        asked.clear();
        check(PlayAsk.again(tv, false, new PlayHttp.Reply(200, "{}", true)).what == PlayAsk.ON_TV, "cancel, but it had started: stopped");
        same(asked, Arrays.asList("stop"), "with STOP");
        asked.clear();
        PlayAsk.again(tv, true, new PlayHttp.Reply(202, "{\"id\":3}", true));
        same(asked, Arrays.asList("stop"), "STOP stays STOP");

        try (ServerSocket server = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))) {
            final StringBuilder got = new StringBuilder();
            Thread t = new Thread(() -> {
                for (int k = 0; k < 2; k++) {
                    try (Socket c = server.accept()) {
                        InputStream in = c.getInputStream();
                        int from = got.length();
                        while (got.indexOf("\r\n\r\n", from) < 0) got.append((char) in.read());
                        int at = got.indexOf("Content-Length: ", from);
                        if (at >= 0) {
                            int n = Integer.parseInt(got.substring(at + 16).split("\r\n")[0]);
                            for (int i = 0; i < n; i++) got.append((char) in.read());
                        }
                        String b = "{\"state\":\"none\"}";
                        c.getOutputStream().write(("HTTP/1.1 200 OK\r\nContent-Length: " + b.length() + "\r\n\r\n" + b).getBytes(StandardCharsets.US_ASCII));
                    } catch (IOException ignored) {
                        // the checks below fail
                    }
                }
            });
            t.start();
            PlayHttp.Reply d = PlayHttp.call("DELETE", "127.0.0.1", server.getLocalPort(), PlayAsk.PATH, "tok", null, PlayHttp.ANSWER_MS);
            PlayHttp.Reply p = PlayHttp.call("POST", "127.0.0.1", server.getLocalPort(), PlayAsk.STOP_PATH, "tok", local -> PlayAsk.STOP_BODY, PlayAsk.STOP_MS);
            t.join(5000);
            String s = got.toString();
            check(d.status == 200 && p.status == 200, "both answered");
            check(s.startsWith("DELETE /play HTTP/1.1\r\n"), "DELETE /play");
            check(s.contains("POST /play/stop HTTP/1.1\r\n") && s.endsWith("{\"v\":1}"), "POST /play/stop with its body");
        }
    }
}
