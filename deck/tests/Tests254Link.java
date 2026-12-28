package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import com.nokoding.visorlink.Tap254;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.function.BooleanSupplier;

/** 2.54: Visor Link's phone music code against Deck's routes over a real socket on this computer. */
final class Tests254Link {
    private Tests254Link() {}

    private static final String TOKEN = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";

    private static final class Tv implements PhoneMusicCore.Host {
        volatile boolean off, idle, deck253;
        volatile String title = "", name = "";
        volatile boolean playing;
        volatile int stamp, reports, keyRequests;
        volatile byte[] art;
        volatile boolean shown;
        final PhoneMusicCore core = new PhoneMusicCore(this);

        @Override public long now() { return System.nanoTime() / 1_000_000L; }
        @Override public boolean off() { return off; }
        @Override public boolean idle() { return idle; }
        @Override public boolean fits(byte[] b) { return true; }
        @Override public boolean paired(String id) { return true; }

        @Override public void show(PhoneMusicBook.Phone p, byte[] a, int s) {
            shown = p != null;
            title = p == null ? "" : p.title;
            name = p == null ? "" : p.name;
            playing = p != null && p.playing;
            art = a;
            stamp = s;
        }

        void serve(Socket c) {
            try {
                c.setSoTimeout(3000);
                InputStream in = new BufferedInputStream(c.getInputStream());
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                int m = 0;
                while (m < 4) {
                    int x = in.read();
                    if (x < 0) return;
                    b.write(x);
                    m = (m % 2 == 0 && x == '\r') || (m % 2 == 1 && x == '\n') ? m + 1 : x == '\r' ? 1 : 0;
                }
                byte[] a = b.toByteArray();
                NoteHttp.Head head = NoteHttp.parseHead(new String(a, 0, a.length - 4, StandardCharsets.ISO_8859_1));
                OutputStream out = c.getOutputStream();
                PackRoutes.Reply r;
                if (deck253) r = new PackRoutes.Reply(404, "{\"error\":\"no such route\"}");
                else if (!TOKEN.equals(head.header("X-Visor-Token"))) r = new PackRoutes.Reply(401, "{\"error\":\"unpaired\"}");
                else {
                    if ("/music".equals(head.path)) reports++;
                    if ("/music/keys".equals(head.path)) keyRequests++;
                    r = core.take(head, in, c, out, "d1", "Pixel");
                }
                if (r == null) return;   // held: the core answers and closes it
                out.write(NoteHttp.response(r.status, r.json).getBytes(StandardCharsets.UTF_8));
                out.flush();
                c.close();
            } catch (IOException ignored) {
                // the other end went away
            }
        }
    }

    private static boolean until(BooleanSupplier c) {
        for (int i = 0; i < 600; i++) {
            if (c.getAsBoolean()) return true;
            try { Thread.sleep(10); } catch (InterruptedException e) { return false; }
        }
        return false;
    }

    private static void pause(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }

    static void run() throws Exception {
        final Tv tv = new Tv();
        try (ServerSocket ss = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"))) {
            Thread accept = new Thread(() -> {
                while (!ss.isClosed()) {
                    try {
                        Socket c = ss.accept();
                        new Thread(() -> tv.serve(c)).start();
                    } catch (IOException e) {
                        return;
                    }
                }
            });
            accept.setDaemon(true);
            accept.start();
            roundTrip(tv, ss.getLocalPort());
            oversized(ss.getLocalPort());
            oldTvAndStranger(tv, ss.getLocalPort());
        }
    }

    private static void roundTrip(Tv tv, int port) {
        section("2.54 phone to TV and back over HTTP");
        Tap254 phone = new Tap254(port, TOKEN);
        phone.jpeg = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 1, 2, 3, 4, 5, 6};
        phone.play("One", true, 5000, new Object());
        check(until(() -> tv.title.equals("One") && tv.playing), "the song arrives");
        check(tv.name.equals("Pixel"), "under the phone's name");
        check(until(() -> tv.art != null && tv.art.length == 9 && tv.stamp != 0), "the cover follows");
        check(until(() -> tv.keyRequests > 0), "a request waits for keys");
        pause(150);
        check(tv.core.press(MusicGate.ACT_TOGGLE), "a key on the TV");
        check(until(() -> phone.keys().contains("toggle 0")), "reaches the phone");
        pause(350);
        tv.core.press(MusicGate.ACT_NEXT);
        tv.core.press(MusicGate.ACT_VOL_UP);
        tv.core.press(MusicGate.ACT_VOL_UP);
        check(until(() -> phone.keys().contains("next 0") && phone.keys().contains("volume 2")), "keys that come together go together");
        pause(350);
        tv.core.press(MusicGate.ACT_BACK);
        check(until(() -> phone.keys().contains("seek -10000")), "seek");
        int reports = tv.reports;
        for (int i = 0; i < 20; i++) phone.play("One", true, 5000 + i, new Object());
        pause(700);
        check(tv.reports - reports <= 1, "a player that keeps saying the same is not passed on");
        phone.play("One", false, 6000, new Object());
        check(until(() -> !tv.playing), "a pause");
        pause(400);
        tv.core.press(MusicGate.ACT_TOGGLE);
        check(until(() -> phone.keys().lastIndexOf("toggle 0") > 0), "keys still work on a paused song, to start it again");
        check(!phone.log().toString().contains("One"), "no song name in the phone's log");
        phone.switchOff();
        check(until(() -> !tv.shown), "switched off: the TV drops it");
        phone.stop();
    }

    private static String send(int port, String request) throws IOException {
        try (Socket c = new Socket("127.0.0.1", port)) {
            c.setSoTimeout(3000);
            c.getOutputStream().write(request.getBytes(StandardCharsets.ISO_8859_1));
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            int x;
            while ((x = c.getInputStream().read()) >= 0) b.write(x);
            return new String(b.toByteArray(), StandardCharsets.ISO_8859_1);
        }
    }

    private static void oversized(int port) throws IOException {
        section("2.54 oversized and broken requests");
        String auth = " HTTP/1.1\r\nX-Visor-Token: " + TOKEN + "\r\n";
        check(send(port, "POST /music" + auth + "Content-Length: 999999\r\n\r\n").startsWith("HTTP/1.1 413"), "a huge report is refused before it is read");
        check(send(port, "POST /music" + auth + "\r\n").startsWith("HTTP/1.1 411"), "a length is needed");
        check(send(port, "POST /music" + auth + "Content-Length: 4\r\n\r\nnope").startsWith("HTTP/1.1 400"), "not a report");
        check(send(port, "PUT /music/cover" + auth + "Content-Length: 9999999\r\n\r\n").startsWith("HTTP/1.1 413"), "a huge cover");
        check(send(port, "PUT /music/cover" + auth + "X-Music-Session: 1\r\nX-Music-Song: 1\r\nContent-Length: 8\r\n\r\nGIF89a..").startsWith("HTTP/1.1 415"), "not a JPEG or PNG");
        check(send(port, "GET /music/other" + auth + "\r\n").startsWith("HTTP/1.1 404"), "no other route");
    }

    private static void oldTvAndStranger(Tv tv, int port) {
        section("2.54 an old Visor, a stranger and a TV with phone music off");
        tv.deck253 = true;
        Tap254 phone = new Tap254(port, TOKEN);
        phone.play("Two", true, 0, null);
        check(until(() -> phone.log().toString().matches("(?s).*NEEDS (DECK|VISOR) 2\\.[0-9]+, THE TV HAS AN OLDER ONE.*")), "an old Visor is named, once");
        pause(500);
        check(phone.log().size() == 1, "and left alone");
        phone.stop();
        tv.deck253 = false;
        Tap254 stranger = new Tap254(port, TOKEN.replace('b', 'c'));
        stranger.play("Three", true, 0, null);
        check(until(() -> stranger.wasUnpaired) && !tv.title.equals("Three"), "a wrong token gets nothing");
        stranger.stop();
        tv.off = true;
        int keys = tv.keyRequests;
        Tap254 quiet = new Tap254(port, TOKEN);
        quiet.play("Four", true, 0, null);
        check(until(() -> quiet.log().toString().contains("OFF ON THE TV")), "the TV says it is off");
        pause(300);
        check(tv.keyRequests == keys && !tv.shown, "no request is held and nothing shows");
        quiet.stop();
    }
}
