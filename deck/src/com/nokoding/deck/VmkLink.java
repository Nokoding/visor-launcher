package com.nokoding.deck;

import java.io.BufferedInputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;

/**
 * 2.62 mouse and keyboard: the one TCP connection of one session. Pure Java, so a computer can test the real thing. Only the
 * address that asked may connect, the first 8 bytes are the session, the session works once, silence ends it, and however it
 * ends everything is let go. It logs nothing.
 */
final class VmkLink implements Closeable {
    static final int WINDOW_MS = 10_000, SILENCE_MS = 15_000;
    static final int BYE_DONE = 0, BYE_STOPPED = 1, BYE_HELPER = 2, BYE_TAKEN = 3;

    /** Where the helper commands go. */
    interface Sink {
        void send(byte[] command) throws IOException;
    }

    private final ServerSocket server;
    private final InetAddress expected;
    private final byte[] session;
    private final WireKeys keys;
    private final VmkInput input = new VmkInput();
    private final Object writing = new Object();
    private volatile Socket socket;
    private volatile OutputStream out;
    private volatile boolean stopped;
    /** How many messages came, for the log. */
    int messages;
    /** 2.67: run once, on the link's thread, as soon as the phone is there. */
    volatile Runnable joined;

    private static final class WireKeys {
        final VmkWire.Side in, out;
        WireKeys(byte[] key) {
            in = new VmkWire.Side(key, VmkWire.TO_TV);
            out = new VmkWire.Side(key, VmkWire.TO_PHONE);
        }
    }

    VmkLink(InetAddress expected, byte[] session, byte[] key) throws IOException {
        this.expected = expected;
        this.session = session.clone();
        this.keys = new WireKeys(key);
        server = new ServerSocket(0, 4);
    }

    int port() { return server.getLocalPort(); }

    /** Waits for the phone, then runs until the connection ends. True when the phone did connect. */
    boolean run(Sink sink, int windowMs, int silenceMs) {
        boolean connected = false;
        try {
            DataInputStream in = accept(windowMs);
            if (in == null) return false;
            connected = true;
            Runnable j = joined;
            if (j != null) j.run();
            sink.send(VmkInput.command(VmkInput.CMD_KEEP, new byte[0]));   // says the phone is there
            long last = System.nanoTime();
            while (!stopped) {
                socket.setSoTimeout((int) Math.max(1, silenceMs - (System.nanoTime() - last) / 1_000_000));
                byte[] m = keys.in.read(in);
                if (m == null) break;
                last = System.nanoTime();
                messages++;
                if (m[0] == VmkInput.BYE) break;
                if (m[0] == VmkInput.PING) {
                    if (m.length == 5) {
                        send(m);
                        sink.send(VmkInput.command(VmkInput.CMD_KEEP, new byte[0]));
                    }
                    continue;
                }
                for (byte[] c : input.apply(m)) sink.send(c);
            }
        } catch (IOException | GeneralSecurityException ended) {
            // silence, a frame that does not open, a lost connection or a lost helper: all end it
        } finally {
            close();
            try {
                for (byte[] c : input.releaseAll()) sink.send(c);
            } catch (IOException gone) {
                // the helper is gone, and its devices with it
            }
        }
        return connected;
    }

    private DataInputStream accept(int windowMs) throws IOException {
        long end = System.nanoTime() + windowMs * 1_000_000L;
        while (!stopped) {
            long left = (end - System.nanoTime()) / 1_000_000;
            if (left <= 0) return null;
            server.setSoTimeout((int) left);
            Socket s = server.accept();
            if (!s.getInetAddress().equals(expected)) {
                s.close();
                continue;
            }
            try {
                s.setSoTimeout((int) Math.max(1, Math.min(left, 3_000)));
                s.setTcpNoDelay(true);
                DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream(), 4096));
                byte[] said = new byte[session.length];
                in.readFully(said);
                if (!MessageDigest.isEqual(said, session)) {
                    s.close();
                    continue;
                }
                synchronized (writing) {
                    socket = s;
                    out = s.getOutputStream();
                }
                server.close();   // one client, once
                return in;
            } catch (IOException e) {
                s.close();
            }
        }
        return null;
    }

    private void send(byte[] plain) throws IOException, GeneralSecurityException {
        synchronized (writing) {
            if (out != null) keys.out.write(out, plain);
        }
    }

    /** 2.67: a message the TV sends on its own. From any thread but the main one. Nothing happens before the phone is there. */
    void push(byte[] plain) {
        try {
            if (!stopped) send(plain);
        } catch (IOException | GeneralSecurityException gone) {
            // the reading side sees the same and ends the connection
        }
    }

    /** From any thread: says why and closes. */
    void stop(int reason) {
        synchronized (writing) {
            if (stopped) return;
            try {
                send(new byte[]{VmkInput.BYE, (byte) reason});
                if (socket != null) socket.shutdownOutput();
            } catch (IOException | GeneralSecurityException ignored) {
                // the phone is gone already
            }
            stopped = true;   // only now: the reading thread closes the socket as soon as it sees this
        }
        close();
    }

    @Override public void close() {
        try { server.close(); } catch (IOException ignored) {}
        Socket s = socket;
        if (s != null) try { s.close(); } catch (IOException ignored) {}
    }
}
