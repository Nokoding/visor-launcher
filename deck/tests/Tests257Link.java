package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import com.nokoding.visorlink.Tap257;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

/** 2.57: Deck's knock and Visor Link 1.9's listener, over real UDP on 127.0.0.1. */
final class Tests257Link {
    private Tests257Link() {}

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int freePort() throws IOException {
        try (DatagramSocket s = new DatagramSocket(0)) { return s.getLocalPort(); }
    }

    static void run() throws IOException {
        section("2.57 knock, ask, answer, over real UDP");
        int port = freePort();
        InetAddress here = InetAddress.getByName("127.0.0.1");
        KnockServe tv = new KnockServe(port, a -> true);
        List<Boolean> saw = new ArrayList<>();
        check(Tap257.listen(port, () -> saw.add(Tap257.round(path -> {
            NoteHttp.Head h = NoteHttp.parseHead("GET " + path + " HTTP/1.1");
            check(h.path.equals("/replies") && h.query.equals("asks=1"), "old Decks see the same path, the query says the phone can read asks");
            String body = new ReplyOutbox().json("a", 0);
            return tv.asks("a", "asks=1".equals(h.query)) ? body.substring(0, body.length() - 1) + ",\"asks\":[\"spotify\"]}" : body;
        }, new ArrayList<>()))), "the phone listens");
        tv.heard("a", here, "1.9");
        tv.press(true, "a", "Pixel");
        for (int i = 0; i < 100 && saw.isEmpty(); i++) pause(20);
        check(saw.size() == 1 && saw.get(0) && tv.state("a") == Knock.FINISH, "knocked, asked, got the ask");
        pause(1800);
        check(Tap257.knocked() == 1, "no more knocks once it asked: " + Tap257.knocked());

        section("2.57 forged and flooded knocks, port in use");
        check(!Tap257.listenStrict(port), "a port in use is told, not thrown");
        pause(1100);
        try (DatagramSocket s = new DatagramSocket()) {
            byte[][] forged = {{}, {'V', 'L', 'K', 'N'}, {'V', 'L', 'K', 'N', 2}, {'V', 'L', 'K', 'N', 1, 0}, new byte[600], "spotify".getBytes()};
            for (byte[] b : forged) s.send(new DatagramPacket(b, b.length, here, port));
            pause(200);
        }
        // the first listener is still the one bound
        check(saw.size() == 1, "forged packets do nothing");
        try (DatagramSocket s = new DatagramSocket()) {
            for (int i = 0; i < 300; i++) s.send(new DatagramPacket(Knock.PACKET, Knock.PACKET.length, here, port));
            pause(400);
        }
        check(saw.size() == 2 && !saw.get(1), "300 knocks in a moment make one request, and it gets no ask");
        tv.stop();
    }

    static void after() throws IOException {
        section("2.57 closing, the address rule, asks once, old with new");
        int port = freePort();
        check(Tap257.listenStrict(port), "listens");
        try (DatagramSocket s = new DatagramSocket()) {
            s.send(new DatagramPacket(Knock.PACKET, Knock.PACKET.length, InetAddress.getByName("127.0.0.1"), port));
        }
        pause(200);
        check(Tap257.knocked() == 0, "a sender that is not on the home network is ignored");
        Tap257.close();
        pause(100);
        check(Tap257.listenStrict(port), "closed cleanly: the port is free again");
        Tap257.close();
        check(!Tap257.asks().contains(false), "an ask is handled once and expires");
        check(!Tap257.reads("{\"replies\":[]}") && !Tap257.reads("{\"replies\":[],\"asks\":[\"other\",7,null]}") && !Tap257.reads("junk"), "an old Visor's answer and unknown asks do nothing");
        check(Tap257.reads("{\"replies\":[],\"asks\":[\"new thing\",\"spotify\"]}"), "spotify is found");
        check(ReplyOutbox.class != null && !new ReplyOutbox().json("a", 0).contains("asks"), "without an ask the answer is as before");
    }
}
