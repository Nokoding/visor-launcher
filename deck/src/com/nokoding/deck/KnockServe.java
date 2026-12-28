package com.nokoding.deck;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.util.List;
import java.util.function.Predicate;

/**
 * 2.57: sends the knocks (Knock says when). One daemon thread that lives only while someone is being knocked. The public
 * build leaves it out. Not run on a TV.
 */
final class KnockServe implements PhoneKnockDoor {
    private static KnockServe one;

    static synchronized KnockServe get() {
        if (one == null) one = new KnockServe(Knock.PORT, NoteLink::privateAddress);
        return one;
    }

    private final int port;
    private final Knock book;
    private Thread thread;

    KnockServe(int port, Predicate<byte[]> home) {
        this.port = port;
        this.book = new Knock(home);
    }

    private static long now() { return System.nanoTime() / 1_000_000L; }

    @Override public synchronized void heard(String deviceId, InetAddress peer, String app) {
        book.seen(deviceId, peer);
        book.version(deviceId, app);
    }

    @Override public synchronized String version(String deviceId) { return book.versionOf(deviceId); }

    @Override public synchronized boolean asks(String deviceId, boolean understands) {
        boolean yes = book.take(deviceId, understands, now());
        notifyAll();
        return yes;
    }

    @Override public synchronized void waits(String deviceId) {
        book.waits(deviceId, now());
        ring();
    }

    @Override public synchronized void stop() {
        book.stop();
        notifyAll();
    }

    synchronized void press(boolean linkOn, String device, String name) {
        book.press(linkOn, device, name, now());
        ring();
    }

    /** target is the phone OK would knock at, null for none. */
    synchronized int state(String target) { return book.state(now(), target); }

    synchronized String phone() { return book.phone(); }

    synchronized boolean known(String device) { return book.known(device); }

    synchronized void done() {
        book.clear();
        notifyAll();
    }

    private synchronized void ring() {
        if (book.nextIn(now()) < 0) return;
        if (thread == null) {
            thread = new Thread(this::run, "deck-knock");
            thread.setDaemon(true);
            thread.start();
        } else {
            notifyAll();
        }
    }

    private void run() {
        try (DatagramSocket s = new DatagramSocket()) {
            while (true) {
                List<InetAddress> due;
                synchronized (this) { due = book.due(now()); }
                for (InetAddress to : due) {
                    try {
                        s.send(new DatagramPacket(Knock.PACKET, Knock.PACKET.length, to, port));
                    } catch (IOException gone) {
                        // the next round tries again
                    }
                }
                synchronized (this) {
                    long wait = book.nextIn(now());
                    if (wait < 0) {
                        thread = null;
                        return;
                    }
                    if (wait > 0) wait(wait);
                }
            }
        } catch (IOException | RuntimeException | InterruptedException noSocket) {
            synchronized (this) {
                thread = null;
                book.stop();
            }
        }
    }
}
