package com.nokoding.visorlink;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** 2.57: drives Visor Link 1.9's own classes for Deck's Tests257Link (they are package private over there). */
public final class Tap257 {
    private Tap257() {}

    private static Knocks listener;
    private static volatile int knocked;

    /** Listens on 127.0.0.1 with the address rule let open. */
    public static boolean listen(int port, Runnable more) {
        knocked = 0;
        listener = new Knocks(port, InetAddress::isLoopbackAddress, () -> System.nanoTime() / 1_000_000L, () -> {
            knocked++;
            more.run();
        });
        return listener.start();
    }

    /** The phone's own rule, which 127.0.0.1 does not pass. */
    public static boolean listenStrict(int port) {
        knocked = 0;
        listener = new Knocks(port, a -> Address.isPrivateHost(a.getHostAddress()) && !a.isLoopbackAddress(), () -> 0, () -> knocked++);
        return listener.start();
    }

    public static int knocked() { return knocked; }

    public static void close() { listener.close(); }

    /** One round of the phone's relay against a TV that answers with what get gives. Returns whether it saw the ask. */
    public static boolean round(Function<String, String> get, List<String> acks) {
        ReplyRelay.Round r = new ReplyRelay(new ReplyBook()).round(new ReplyRelay.Tv() {
            @Override public Http.Reply get() { return new Http.Reply(200, get.apply("/replies?asks=1")); }
            @Override public Http.Reply ack(String json) {
                acks.add(json);
                return new Http.Reply(200, "{}");
            }
        }, (handle, text) -> true, 0);
        return r.status == 200 && r.spotify;
    }

    /** The asks a phone keeps: handled once, gone after two minutes. */
    public static List<Boolean> asks() {
        List<Boolean> out = new ArrayList<>();
        SpotAsk a = new SpotAsk();
        out.add(!a.take(0));
        a.arrived(1000);
        out.add(a.pending(1000) && a.take(2000));
        out.add(!a.take(2001));
        a.arrived(5000);
        out.add(a.pending(5000 + SpotAsk.KEEP_MS - 1) && !a.take(5000 + SpotAsk.KEEP_MS));
        return out;
    }

    public static boolean reads(String body) { return ReplyModel.asksSpotify(body); }
}
