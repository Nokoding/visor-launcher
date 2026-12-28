package com.nokoding.visorlink;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.util.List;

/**
 * 1.12 mouse and keyboard: the one TCP connection, on its own threads. One writes (what CtlOutbox holds, and a ping every five
 * seconds), one reads. At the end it lets go of everything. Pure Java, it logs nothing.
 */
final class CtlClient {
    static final int CONNECT_MS = 3000, PING_MS = 5000, SILENCE_MS = 15000, END_MS = 1500;
    static final int BYE_DONE = 0, BYE_STOPPED = 1, BYE_HELPER = 2, BYE_TAKEN = 3, LOST = -1;

    /** Called from the connection's threads. Never after close(). */
    interface Listener {
        /** The TV answered the first ping. */
        void ready();
        /** 1.17 a text field on the TV got focus, or lost it. kind is the contract's. */
        void focus(boolean on, int kind);
        /** reason is a BYE reason or LOST. */
        void ended(int reason);
    }

    final CtlOutbox outbox = new CtlOutbox();
    private final String ip;
    private final int port;
    private final byte[] session, key;
    private final Listener listener;
    private volatile Socket socket;
    private volatile boolean closing, over;
    /** Package private so a test can shorten it. */
    int pingMs = PING_MS, silenceMs = SILENCE_MS;

    CtlClient(String ip, int port, String token, byte[] session, byte[] salt, Listener listener) throws GeneralSecurityException {
        this.ip = ip;
        this.port = port;
        this.session = session.clone();
        this.key = CtlWire.key(token, salt, session);
        this.listener = listener;
    }

    void start() {
        Thread t = new Thread(new Runnable() {
            @Override public void run() { write(); }
        }, "visorlink-control");
        t.setDaemon(true);
        t.start();
    }

    void send(byte[] m) { if (!closing) outbox.add(m); }

    void send(List<byte[]> all) { for (byte[] m : all) send(m); }

    void move(int dx, int dy) { if (!closing) outbox.move(dx, dy); }

    void scroll(int vertical, int horizontal) { if (!closing) outbox.scroll(vertical, horizontal); }

    /** From any thread, without waiting: lets go of everything, says goodbye and closes. */
    void close() {
        synchronized (outbox) {
            if (closing) return;
            outbox.releaseAll();
            outbox.add(CtlMsg.bye(BYE_DONE));
            closing = true;
            outbox.notifyAll();
        }
        // a dead network must not keep the threads alive
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try { Thread.sleep(END_MS); } catch (InterruptedException ignored) { return; }
                shut();
            }
        }, "visorlink-control-end");
        t.setDaemon(true);
        t.start();
    }

    private void shut() {
        Socket s = socket;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) { /* closed */ }
        }
    }

    private void end(int reason) {
        synchronized (this) {
            if (over) return;
            over = true;
        }
        boolean tell = !closing;
        closing = true;
        shut();
        synchronized (outbox) { outbox.notifyAll(); }
        if (tell) listener.ended(reason);
    }

    private void write() {
        try {
            Socket s = new Socket(Proxy.NO_PROXY);
            socket = s;
            if (closing) {
                end(BYE_DONE);
                return;
            }
            s.setTcpNoDelay(true);
            s.connect(new InetSocketAddress(ip, port), CONNECT_MS);
            s.setSoTimeout(silenceMs);
            OutputStream out = s.getOutputStream();
            out.write(session);
            final DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 2048));
            Thread reader = new Thread(new Runnable() {
                @Override public void run() { read(in); }
            }, "visorlink-control-read");
            reader.setDaemon(true);
            reader.start();
            CtlWire.Side side = new CtlWire.Side(key, CtlWire.TO_TV);
            int pings = 0;
            long pingAt = System.nanoTime();   // the first one at once: its answer says the TV took the session
            while (!over) {
                byte[] m;
                synchronized (outbox) {
                    long now = System.nanoTime();
                    if (!closing && now - pingAt >= 0) {
                        outbox.add(CtlMsg.ping(++pings));
                        pingAt = now + pingMs * 1_000_000L;
                    }
                    m = outbox.next(now);
                    if (m == null) {
                        if (closing) break;
                        long ns = outbox.waitNs(now, Math.max(1_000_000L, pingAt - now));
                        if (ns > 0) outbox.wait(ns / 1_000_000L, (int) (ns % 1_000_000L));
                        continue;
                    }
                }
                out.write(side.seal(m));
                out.flush();
            }
            // our own goodbye is out: the TV closes, the reader sees it
            if (closing && !over) {
                s.shutdownOutput();
                reader.join(END_MS);
            }
            end(BYE_DONE);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            end(LOST);
        } catch (InterruptedException e) {
            end(LOST);
        }
    }

    private void read(DataInputStream in) {
        CtlWire.Side side = new CtlWire.Side(key, CtlWire.TO_PHONE);
        boolean ready = false;
        try {
            while (!over) {
                byte[] m = side.read(in);
                if (m == null) break;
                if (m[0] == CtlMsg.PING && !ready) {
                    ready = true;
                    if (!closing) listener.ready();
                } else if (m[0] == CtlMsg.FOCUS && m.length == 3) {
                    if (!closing) listener.focus(m[1] == 1, m[2]);
                } else if (m[0] == CtlMsg.BYE && m.length == 2) {
                    end(m[1]);
                    return;
                }
            }
            end(LOST);
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            end(LOST);
        }
    }

    /** The words for a connection that ended: {title, help}. */
    static String[] words(int reason) {
        switch (reason) {
            case BYE_STOPPED: return new String[] {"STOPPED ON THE TV", "THE TV ENDED THE CONTROL."};
            case BYE_HELPER: return new String[] {"THE TV STOPPED IT", "THE HELPER ON THE TV ENDED. TRY AGAIN."};
            case BYE_TAKEN: return new String[] {"TAKEN OVER", "A NEWER CONNECTION TOOK ITS PLACE."};
            default: return new String[] {"CONNECTION LOST", "CHECK THE WIFI AND THE TV, THEN TRY AGAIN."};
        }
    }
}
