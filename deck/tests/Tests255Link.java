package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import com.nokoding.visorlink.Tap255;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 2.55: Visor Link 1.8's own sign in code against Deck's own SpotHand, over HTTP on this computer. */
final class Tests255Link {
    private Tests255Link() {}

    private static final class Tv implements SpotHand.Host {
        long now = 1000;
        String card, client, refresh;
        final List<String> lines = new ArrayList<>();
        final List<String> wire = new ArrayList<>();
        @Override public long now() { return now; }
        @Override public boolean showCard(String id) { card = id; return true; }
        @Override public boolean signedIn() { return refresh != null; }
        @Override public boolean save(String c, String r) { client = c; refresh = r; return true; }
        @Override public void log(String line) { lines.add(line); }
    }

    static void run() throws IOException {
        section("2.55 the sign in from phone to TV");
        Tv tv = new Tv();
        SpotHand hand = new SpotHand(tv);
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", x -> {
            byte[] in;
            try (InputStream i = x.getRequestBody()) { in = i.readAllBytes(); }
            String body = new String(in, StandardCharsets.UTF_8), path = x.getRequestURI().getPath();
            tv.wire.add(body);
            PackRoutes.Reply r;
            if (path.equals("/token")) r = new PackRoutes.Reply(200, "{\"refresh_token\":\"" + Tests255.REFRESH + "\"}");
            else r = hand.handle(x.getRequestMethod(), path, body, "phone1", "Pixel");
            byte[] b = r.json.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(r.status, b.length);
            try (OutputStream o = x.getResponseBody()) { o.write(b); }
        });
        s.start();
        try {
            String base = "http://127.0.0.1:" + s.getAddress().getPort();
            Tap255.run(base, tv.wire, id -> {
                String[] card = hand.card(id);
                return card == null ? "" : card[0];
            }, hand::accept, hand::refuse, () -> tv.now += 60_000);
            check(Tests255.CLIENT.equals(tv.client) && Tests255.REFRESH.equals(tv.refresh), "Visor stored what the phone sent");
            boolean clean = !tv.lines.isEmpty();
            for (String l : tv.lines) clean &= !l.contains("SECRET") && !l.contains(Tests255.CLIENT) && !l.contains("Pixel");
            check(clean, "the log lines carry no secret, id or name");
        } finally {
            s.stop(0);
        }
    }
}
