package com.nokoding.deck;

import com.nokoding.visorlink.Tap253;
import com.nokoding.visorlink.adb.AdbKeys;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

/** 2.53 and Visor Link 1.6 together: the phone's own code against Deck's routes. Needs the phone's sources (tools/test.sh). */
final class Tests253Link {
    private Tests253Link() {}

    private static final String TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

    static void run() throws Exception {
        keys(AdbKeys.generate("test"), AdbKeys.generate("other"));
        roundTrip();
    }

    private static void keys(AdbKeys keys, AdbKeys other) throws Exception {
        section("2.53 and 1.6: check code and OAEP between Visor's code and the phone's");
        TvAdbKey k = TvAdbKey.parse(keys.publicKeyBase64());
        check(k != null && k.code.equals(keys.checkCode()), "Visor and the phone show the same check code");
        byte[] secret = "a-password-1234567890".getBytes(StandardCharsets.US_ASCII);
        byte[] sealed = k.encrypt(secret);
        check(java.util.Arrays.equals(secret, keys.decrypt(sealed)), "OAEP: what Visor encrypts, the phone reads");
        boolean stranger;
        try { stranger = !java.util.Arrays.equals(secret, other.decrypt(sealed)); } catch (Exception e) { stranger = true; }
        check(stranger && !new String(sealed, StandardCharsets.ISO_8859_1).contains("password"), "another key cannot read it");
    }

    /** The receiver's head parser, token check and these routes behind a real socket. route false: an old Deck. */
    private static final class Server implements Runnable {
        final ServerSocket ss;
        final Tests253.Fake f = new Tests253.Fake();
        final TvAdbRoutes routes = new TvAdbRoutes(f.desk, f);
        volatile boolean old;

        Server() throws IOException {
            ss = new ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"));
            Thread t = new Thread(this);
            t.setDaemon(true);
            t.start();
        }

        @Override public void run() {
            while (!ss.isClosed()) {
                try (Socket s = ss.accept()) {
                    InputStream in = s.getInputStream();
                    ByteArrayOutputStream head = new ByteArrayOutputStream();
                    int c;
                    while ((c = in.read()) >= 0) {
                        head.write(c);
                        String h = head.toString("ISO-8859-1");
                        if (h.endsWith("\r\n\r\n")) break;
                    }
                    String text = head.toString("ISO-8859-1");
                    NoteHttp.Head h = NoteHttp.parseHead(text.substring(0, Math.max(0, text.length() - 4)));
                    if (h == null) continue;
                    byte[] body = new byte[(int) Math.max(0, h.contentLength)];
                    for (int n = 0; n < body.length; ) {
                        int k = in.read(body, n, body.length - n);
                        if (k < 0) break;
                        n += k;
                    }
                    PackRoutes.Reply r;
                    if (old) r = new PackRoutes.Reply(NoteHttp.route(h.method, h.path).status, "{\"error\":\"no such route\"}");
                    else if (!TOKEN.equals(h.header("X-Visor-Token"))) r = new PackRoutes.Reply(401, "{\"error\":\"unpaired\"}");
                    else r = routes.handle(h.method, h.path, new String(body, StandardCharsets.UTF_8), "d1", "My Phone");
                    OutputStream out = s.getOutputStream();
                    out.write(NoteHttp.response(r.status, r.json).getBytes(StandardCharsets.UTF_8));
                    out.flush();
                } catch (IOException e) {
                    // the test is over, or the phone hung up
                }
            }
        }
    }

    /** The TV's part of one request, as TvAdbServe does it: show the card, then answer it, then open. */
    private static Thread tv(Server s, int from, boolean allow, String password) {
        Thread t = new Thread(() -> {
            try {
                for (int i = 0; i < 400 && s.f.started.size() <= from; i++) Thread.sleep(5);
                TvAdbDesk.Request r = s.f.started.get(from);
                s.f.desk.asking(r.id, s.f.now);
                Thread.sleep(20);
                if (!allow) { s.f.desk.refuse(r.id, s.f.now); return; }
                s.f.desk.allow(r.id, s.f.now);
                String secret = Base64.getEncoder().encodeToString(r.key.encrypt(password.getBytes(StandardCharsets.US_ASCII)));
                s.f.desk.ready(r.id, 40000, 41000, "deck-abc", secret, s.f.now);
            } catch (Exception e) {
                System.out.println("  tv thread " + e);
            }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static void roundTrip() throws Exception {
        section("2.53 round trip on this machine: the phone's OneTap against Visor's routes");
        Server s = new Server();
        int port = s.ss.getLocalPort();
        Tap253 phone = new Tap253();
        String[] o = phone.run(port, "f" + TOKEN.substring(1), true);
        check("2".equals(o[0]) && s.f.started.isEmpty(), "a wrong token asks nothing: " + o[1]);
        o = phone.run(port, TOKEN, false);
        check("1".equals(o[0]) && s.f.started.isEmpty(), "opening the screen never puts a card on the TV: " + o[1]);
        String password = TvAdbWire.password(new SecureRandom());
        Thread t = tv(s, 0, true, password);
        o = phone.run(port, TOKEN, true);
        t.join(2000);
        check("0".equals(o[0]) && password.equals(phone.pairedWith) && phone.pairedPort == 40000 && phone.connects.contains("127.0.0.1:41000"), "allowed: paired with the password and connected: " + o[1]);
        check(s.f.book.knows("d1") && s.f.ended.size() == 1, "the TV remembers the phone and closes the window");
        check(phone.said.toString().contains(phone.keys.checkCode()) && !phone.said.toString().contains(password), "the phone shows the code, never the password");
        check(s.f.started.get(0).name.equals("GalaxyA15"), "the name arrives cleaned");
        int cards = s.f.started.size();
        o = phone.run(port, TOKEN, false);
        check("0".equals(o[0]) && s.f.started.size() == cards && phone.connects.contains("127.0.0.1:37000"), "next time: connected, no card");
        phone.connectWorks = false;
        t = tv(s, cards, false, "");
        o = phone.run(port, TOKEN, true);
        t.join(2000);
        check("5".equals(o[0]) && s.f.started.size() == cards + 1, "Android forgot the phone: it asks again, and No is No");
        phone.connectWorks = true;
        s.f.book.phones.clear();
        phone.pairWorks = false;
        t = tv(s, cards + 1, true, password);
        o = phone.run(port, TOKEN, true);
        t.join(2000);
        check("7".equals(o[0]) && !s.f.book.knows("d1") && s.f.desk.current(s.f.now).state == TvAdbDesk.FAILED, "a failed pairing closes the window and remembers nothing");
        s.old = true;
        o = phone.run(port, TOKEN, true);
        check("4".equals(o[0]) && o[1].matches("NEEDS (DECK|VISOR) 2\\.[0-9]+, THE TV HAS AN OLDER ONE"), "an old Visor: " + o[1]);
        s.ss.close();
        String log = String.join("\n", s.f.log);
        check(!log.isEmpty() && !log.contains(TOKEN) && !log.contains(password) && !log.contains(phone.keys.publicKeyBase64().substring(20, 60)), "the log lines hold no token, password or key");
    }
}
