package com.nokoding.visorlink;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * 1.9 the knock: Deck sends one tiny UDP packet when it wants this phone to ask it something. It is a hint and nothing
 * else: no secret, no text, trusted for nothing. All it does here is run onKnock, which asks this phone's own paired TV
 * over the token checked link. Pure Java. One daemon thread, blocked until a packet comes, no wake lock.
 */
final class Knocks {
    static final int PORT = 8766;
    private static final byte[] PACKET = {'V', 'L', 'K', 'N', 1};
    static final long GAP_MS = 1000;

    private final int port;
    private final Predicate<InetAddress> home;
    private final LongSupplier clock;
    private final Runnable onKnock;
    private DatagramSocket socket;

    Knocks(int port, Predicate<InetAddress> home, LongSupplier clock, Runnable onKnock) {
        this.port = port;
        this.home = home;
        this.clock = clock;
        this.onKnock = onKnock;
    }

    static boolean isKnock(byte[] data, int length) {
        if (length != PACKET.length) return false;
        for (int i = 0; i < length; i++) if (data[i] != PACKET[i]) return false;
        return true;
    }

    /** Listens, if it does not already. False when the port could not be taken. */
    synchronized boolean start() {
        if (socket != null) return true;
        final DatagramSocket s;
        try {
            s = new DatagramSocket(port);
        } catch (IOException | RuntimeException busy) {
            return false;
        }
        socket = s;
        Thread t = new Thread(new Runnable() {
            @Override public void run() { listen(s); }
        }, "visorlink-knock");
        t.setDaemon(true);
        t.start();
        return true;
    }

    synchronized void close() {
        if (socket != null) socket.close();
        socket = null;
    }

    private void listen(DatagramSocket s) {
        // longer than a knock, so a longer packet does not pass as one
        byte[] buf = new byte[16];
        long last = 0;
        boolean any = false;
        DatagramPacket p = new DatagramPacket(buf, buf.length);
        try {
            while (!s.isClosed()) {
                p.setLength(buf.length);
                s.receive(p);
                if (!isKnock(buf, p.getLength()) || !home.test(p.getAddress())) continue;
                long now = clock.getAsLong();
                if (any && now - last < GAP_MS) continue;
                any = true;
                last = now;
                try {
                    onKnock.run();
                } catch (RuntimeException ignored) {
                    // a knock never stops the listening
                }
            }
        } catch (IOException closed) {
            // closed, or the network went away
        } finally {
            synchronized (this) {
                if (socket == s) socket = null;
            }
            s.close();
        }
    }
}
