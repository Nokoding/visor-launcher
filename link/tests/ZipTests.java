package com.nokoding.visorlink;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** JVM tests for SEND ZIP (1.5). The TV here is a local stand in. Run with link/tools/test.sh. */
public final class ZipTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    private static final String TOKEN = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    public static void main(String[] args) throws Exception {
        PackClient.perWindow = 0;
        kinds();
        shares();
        copies();
        sending();
        System.out.println(pass + " passed, " + fail + " failed (zip tests)");
        if (fail > 0) System.exit(1);
    }

    private static byte[] zip(String... names) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(b)) {
            for (String n : names) {
                z.putNextEntry(new ZipEntry(n));
                if (!n.endsWith("/")) z.write(n.getBytes(StandardCharsets.UTF_8));
                z.closeEntry();
            }
        }
        return b.toByteArray();
    }

    private static File file(byte[] b) throws IOException {
        File f = File.createTempFile("zip", ".zip");
        f.deleteOnExit();
        try (OutputStream o = new FileOutputStream(f)) { o.write(b); }
        return f;
    }

    private static ZipPeek.Look look(String... names) throws IOException { return ZipPeek.look(file(zip(names))); }

    private static void kinds() throws Exception {
        section("what is in a zip");
        check(look("p/pack.json", "p/a.wav").kind.equals("sound") && look("a.ogg", "b.mp3").kind.equals("sound"), "sounds");
        check(look("wallpaper.json", "a.png").kind.equals("wallpaper") && look("x/loop.mp4").kind.equals("wallpaper"), "wallpapers");
        check(look("com.netflix.ninja.png", "__MACOSX/._x", ".DS_Store").kind.equals("icon"), "icons");
        check(look("sky.png").kind.isEmpty() && look("sky.png").problem.isEmpty() && look("pack.json", "wallpaper.json").kind.isEmpty(), "unclear is asked");
        check(look("a.zip", "b.zip").problem.contains("UNPACK IT FIRST"), "zips inside");
        check(look().problem.equals("THE ZIP IS EMPTY") || look().problem.equals("THIS IS NOT A ZIP FILE"), "no entries");
        check(look("folder/").problem.equals("THE ZIP IS EMPTY"), "only folders");
        check(ZipPeek.look(file("hello".getBytes(StandardCharsets.UTF_8))).problem.equals("THIS IS NOT A ZIP FILE"), "not a zip");
        check(ZipPeek.look(file(new byte[0])).problem.equals("THE FILE IS EMPTY"), "an empty file");
        check(ZipPeek.look(file("PKjunkjunkjunkjunkjunkjunk".getBytes(StandardCharsets.UTF_8))).problem.equals("THIS ZIP CANNOT BE READ"), "a broken zip");
        byte[] locked = zip("a.wav");
        for (int i = 0; i + 10 < locked.length; i++) {
            if (locked[i] == 'P' && locked[i + 1] == 'K' && locked[i + 2] == 1 && locked[i + 3] == 2) locked[i + 8] |= 1;
        }
        check(ZipPeek.look(file(locked)).problem.equals("THE ZIP HAS A PASSWORD"), "a password");
        check(ZipPeek.cap("sound") == 32L << 20 && ZipPeek.cap("wallpaper") == 49L << 20 && ZipPeek.cap("icon") == 64L << 20 && ZipPeek.cap("") == ZipPeek.MAX_ANY, "Visor's caps");
    }

    private static void shares() {
        section("share and open intents");
        List<String> two = Arrays.asList("content://a/1", "content://a/2");
        check(ZipShare.wants(ZipShare.SEND, null) && ZipShare.wants(ZipShare.SEND_MULTIPLE, null) && ZipShare.wants(ZipShare.VIEW, "content://x/y"), "what is ours");
        check(!ZipShare.wants(ZipShare.VIEW, "visorlink://pair?h=1") && !ZipShare.wants("android.intent.action.MAIN", null) && !ZipShare.wants(ZipShare.VIEW, null) && !ZipShare.wants(null, null), "the pair link is left alone");
        check(ZipShare.pick(ZipShare.SEND, null, two).equals(two) && ZipShare.pick(ZipShare.VIEW, "content://a/3", null).equals(Arrays.asList("content://a/3")), "shares and open");
        check(ZipShare.pick(ZipShare.SEND, null, Arrays.asList("file:///data/data/com.nokoding.visorlink/shared_prefs/visorlink.xml", "http://x/a.zip", null, "")).isEmpty(), "only content addresses");
        check(ZipShare.pick(ZipShare.VIEW, "file:///sdcard/a.zip", null).isEmpty() && ZipShare.pick("other", "content://a/1", two).isEmpty(), "nothing else");
        List<String> many = new ArrayList<String>();
        for (int i = 0; i < 100; i++) many.add("content://a/" + i);
        many.add(0, "content://a/0");
        check(ZipShare.pick(ZipShare.SEND_MULTIPLE, null, many).size() == ZipShare.MAX, "no more than ten, none twice");
        check(ZipShare.name("a/b\\c.zip").equals("c.zip") && ZipShare.name("../../x").equals("x.zip") && ZipShare.name(null).equals("pack.zip") && ZipShare.name("...").equals("pack.zip"), "names lose their folders");
        check(ZipShare.name("a\u202Egnp.zip").equals("agnp.zip") && ZipShare.name("a\nb\u0000.zip").equals("ab.zip"), "no control or direction marks");
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 500; i++) longName.append('a');
        check(ZipShare.name(longName.toString()).length() <= ZipShare.MAX_NAME + 4, "a long name is cut");
    }

    private static File tmp() throws IOException { return Files.createTempDirectory("zipbox").toFile(); }

    private static ZipBox.Item put(ZipBox box, File dir, String name, byte[] body) {
        ZipBox.Item it = box.add(dir, name);
        box.copy(it, new ByteArrayInputStream(body), 1L << 40);
        return it;
    }

    private static int count(File dir) {
        String[] l = dir.list();
        return l == null ? 0 : l.length;
    }

    private static void copies() throws Exception {
        section("copies on the phone");
        ZipBox box = new ZipBox();
        File dir = new File(tmp(), "zipin");
        ZipBox.Item a = put(box, dir, "../../evil.zip", zip("a.wav"));
        check(a.state == ZipBox.READY && a.kind.equals("sound") && a.name.equals("evil.zip") && a.file.getParentFile().equals(dir) && a.use, "copied under a name of our own, use on");
        ZipBox.Item bad = put(box, dir, "x.zip", "nope".getBytes(StandardCharsets.UTF_8));
        check(bad.state == ZipBox.BAD && !bad.file.exists(), "a bad file leaves no copy");
        ZipBox.Item full = box.add(dir, "f.zip");
        box.copy(full, new ByteArrayInputStream(zip("a.wav")), ZipBox.SPARE);
        check(full.state == ZipBox.BAD && full.problem.contains("SPACE") && !full.file.exists(), "no room");
        ZipBox.Item gone = box.add(dir, "g.zip");
        box.copy(gone, null, 1L << 40);
        check(gone.state == ZipBox.BAD && gone.problem.equals("COULD NOT READ THE FILE"), "a file that cannot be opened");
        ZipBox.Item big = box.add(dir, "big.zip");
        box.copy(big, new InputStream() {
            @Override public int read() { return 0; }
            @Override public int read(byte[] b, int off, int len) { return len; }
        }, 1L << 40);
        check(big.state == ZipBox.BAD && big.problem.contains("OVER 64 MB") && !big.file.exists(), "an endless file stops at the cap");
        File left = new File(dir, "z1-old.zip");
        new FileOutputStream(left).close();
        box.sweep(dir);
        check(!left.exists() && a.file.exists(), "left overs go, waiting copies stay");
        box.clear();
        check(box.items().isEmpty() && count(dir) == 0, "leaving deletes the copies");
        ZipBox.Item unclear = put(box, dir, "u.zip", zip("sky.png"));
        check(unclear.state == ZipBox.READY && !box.canSend() && !box.start(), "nothing is sent until the kind is picked");
        box.choose(unclear, "wallpaper");
        check(box.canSend(), "picked");
        box.add(dir, "waiting.zip");
        check(!box.canSend(), "not while a file is still being read");
        box.clear();
    }

    /** Answers like Deck 2.50 (or an older one). */
    private static final class Tv implements HttpHandler {
        final HttpServer srv;
        volatile boolean zips = true;
        volatile int status = 200;
        volatile String answer = "{\"ok\":true,\"kind\":\"sound\",\"name\":\"Steam-Visor-UI\",\"files\":23,\"used\":true,\"review\":2}";
        final List<String> puts = Collections.synchronizedList(new ArrayList<String>());
        volatile byte[] got;
        volatile Runnable during;

        Tv() throws IOException {
            srv = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
            srv.createContext("/", this);
            srv.start();
        }

        @Override public void handle(HttpExchange x) throws IOException {
            String body;
            int code = 200;
            if (!TOKEN.equals(x.getRequestHeaders().getFirst(Token.HEADER))) {
                code = 401;
                body = "{\"error\":\"unauthorized\"}";
            } else if (x.getRequestURI().getPath().equals("/packs")) {
                body = "{\"v\":1,\"budget\":100,\"used\":0,\"presets\":[]" + (zips ? ",\"zip\":1" : "") + "}";
            } else {
                puts.add(x.getRequestMethod() + " " + x.getRequestURI().getPath() + " " + URLDecoder.decode(x.getRequestHeaders().getFirst("X-Zip-Name"), "UTF-8")
                        + " " + x.getRequestHeaders().getFirst("X-Zip-Kind") + " " + x.getRequestHeaders().getFirst("X-Zip-Use"));
                Runnable d = during;
                if (d != null) d.run();
                InputStream in = x.getRequestBody();
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                got = b.toByteArray();
                code = status;
                body = answer;
            }
            byte[] out = body.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(code, out.length);
            x.getResponseBody().write(out);
            x.close();
        }
    }

    private static PackClient client(Tv tv, String token) { return new PackClient("127.0.0.1", tv.srv.getAddress().getPort(), token); }

    private static void sending() throws Exception {
        section("sending to the TV");
        Tv tv = new Tv();
        try {
            ZipBox box = new ZipBox();
            File dir = tmp();
            byte[] body = zip("a.wav", "b.wav");
            ZipBox.Item a = put(box, dir, "My Pack+1.zip", body);
            check(tv.puts.isEmpty(), "nothing goes before the tap");
            check(box.start() && !box.start() && box.sending() && !box.canSend(), "a second tap does nothing");
            box.run(client(tv, TOKEN));
            check(tv.puts.equals(Arrays.asList("PUT /zip My Pack+1.zip sound 1")) && Arrays.equals(tv.got, body), "one PUT with the file: " + tv.puts);
            check(a.state == ZipBox.DONE && a.installed.equals("Steam-Visor-UI") && a.files == 23 && a.review == 2 && a.used && !a.file.exists() && !box.sending(), "installed, copy gone");
            check(!box.start() && tv.puts.size() == 1, "done is not sent again");

            box.clear();
            a = put(box, dir, "a.zip", body);
            tv.zips = false;
            box.start();
            box.run(client(tv, TOKEN));
            check(a.state == ZipBox.FAILED && a.problem.equals(ZipBox.UPDATE) && a.file.exists() && tv.puts.size() == 1, "an old Visor is not sent to");
            tv.zips = true;

            box.start();
            box.run(client(tv, TOKEN.replace('b', 'c')));
            check(a.state == ZipBox.FAILED && box.unpaired() && a.problem.contains("PAIR"), "wrong token: " + a.problem);

            box.start();
            box.run(new PackClient("127.0.0.1", 1, TOKEN));
            check(a.state == ZipBox.FAILED && a.problem.equals("TV NOT FOUND") && a.file.exists() && !box.unpaired() && box.canSend(), "TV not found, TRY AGAIN keeps the zip");

            tv.status = 409;
            tv.answer = "{\"error\":\"THE TV IS ALREADY TAKING A ZIP\",\"code\":\"busy\"}";
            box.start();
            box.run(client(tv, TOKEN));
            check(a.state == ZipBox.FAILED && a.problem.equals("THE TV IS ALREADY TAKING A ZIP"), "busy");
            tv.status = 422;
            tv.answer = "{\"error\":\"SOUNDS, ICONS OR WALLPAPER?\",\"code\":\"kind\"}";
            box.start();
            box.run(client(tv, TOKEN));
            check(a.state == ZipBox.FAILED && a.kind.isEmpty() && !box.canSend(), "the TV asks which kind");
            box.choose(a, "icon");
            tv.status = 200;
            tv.answer = "not json";
            box.start();
            box.run(client(tv, TOKEN));
            check(a.state == ZipBox.FAILED && a.problem.equals("BAD ANSWER FROM THE TV"), "a strange answer");

            box.clear();
            byte[] large = new byte[3 * 1024 * 1024];
            System.arraycopy(body, 0, large, 0, body.length);
            a = box.add(dir, "large.zip");
            try (OutputStream o = new FileOutputStream(a.file)) { o.write(large); }
            a.size = large.length;
            a.kind = "sound";
            a.state = ZipBox.READY;
            ZipBox.Item second = put(box, dir, "b.zip", body);
            final ZipBox shown = box;
            final ZipBox.Item first = a;
            box.changed = new Runnable() {
                @Override public void run() {
                    if (first.state == ZipBox.SENDING && first.percent > 0) shown.cancel();
                }
            };
            int before = tv.puts.size();
            box.start();
            box.run(client(tv, TOKEN));
            check(a.state == ZipBox.CANCELLED && second.state == ZipBox.CANCELLED && !a.file.exists() && !second.file.exists(), "CANCEL drops what is left: " + a.state + " " + second.state);
            check(tv.puts.size() <= before + 1 && !box.sending(), "the second one never started");

            check(ZipBox.say(PackReply.parse(404, "{}")).equals(ZipBox.UPDATE) && ZipBox.say(PackReply.parse(507, "{\"error\":\"not enough space on the tv\"}")).equals("NOT ENOUGH SPACE ON THE TV"), "answers become lines");
            check(TvState.parse("{\"budget\":1,\"presets\":[],\"zip\":1}").zips && !TvState.parse("{\"budget\":1,\"presets\":[]}").zips, "GET /packs says when the TV takes zips");
        } finally {
            tv.srv.stop(0);
        }
    }
}
