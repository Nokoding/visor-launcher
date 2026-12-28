package com.nokoding.visorlink.adb;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HashSet;
import java.util.Set;
import javax.net.ssl.SSLException;

/**
 * One connection to an adb daemon: the CNXN handshake (with the TLS upgrade that Wireless debugging asks for, or the
 * old RSA AUTH for adb over TCP on port 5555), then one service at a time: a shell command, or any service with
 * bytes sent to it, such as an APK for `cmd package install`. Blocking, so call it from a worker thread.
 * close() from another thread stops whatever runs. Pure Java apart from the socket. Not run against a real TV.
 */
public final class AdbSession implements Closeable {
    /** Turns the plain socket into a TLS one after the daemon sends STLS. */
    public interface TlsUpgrade {
        Socket upgrade(Socket plain) throws IOException;
    }

    /** Receives the output of a service as it arrives. Called on the thread that runs the service. */
    public interface Sink {
        void onData(byte[] buf, int off, int len);
    }

    static final int VERSION = 0x01000001;
    static final int STLS_VERSION = 0x01000000;
    static final int OUR_MAX_DATA = 256 * 1024;
    static final byte[] HOST_BANNER = "host::\u0000".getBytes(StandardCharsets.US_ASCII);
    /** The TV may wait for a person to tap Allow on the first connection, so the handshake reads wait this long. */
    static final int AUTH_WAIT_MS = 60000;

    private final Socket plain;
    private Socket active;
    private InputStream in;
    private OutputStream out;
    private int maxData = 4096;
    private String banner = "";
    private final Set<String> features = new HashSet<>();
    private int nextLocalId = 1;
    private volatile boolean closed;
    private volatile boolean tls;
    /** Writes come from the worker thread and from stopCurrent(), so they take turns. */
    private final Object writeLock = new Object();
    private volatile int currentLocal;
    private volatile int currentRemote;

    private AdbSession(Socket plain) {
        this.plain = plain;
        this.active = plain;
    }

    /**
     * Opens the session on a connected socket. keys is needed for TLS (through the upgrade) and for the old AUTH.
     * tlsUpgrade may be null: a daemon that asks for TLS then fails with an IOException.
     * The name is what the TV lists for an AUTH key.
     */
    public static AdbSession open(Socket socket, AdbKeys keys, String name, TlsUpgrade tlsUpgrade) throws IOException {
        return open(socket, keys, name, tlsUpgrade, AUTH_WAIT_MS);
    }

    /** 1.17 waitMs: how long each read of the hello may take, on the plain socket and on the TLS one. */
    public static AdbSession open(Socket socket, AdbKeys keys, String name, TlsUpgrade tlsUpgrade, int waitMs) throws IOException {
        AdbSession s = new AdbSession(socket);
        try {
            s.handshake(keys, name, tlsUpgrade, waitMs);
        } catch (IOException | RuntimeException e) {
            s.close();
            throw e;
        }
        return s;
    }

    private void handshake(AdbKeys keys, String name, TlsUpgrade tlsUpgrade, int waitMs) throws IOException {
        in = plain.getInputStream();
        out = plain.getOutputStream();
        plain.setTcpNoDelay(true);
        plain.setSoTimeout(waitMs);
        new AdbMessage(AdbMessage.A_CNXN, VERSION, OUR_MAX_DATA, HOST_BANNER).writeTo(out);
        boolean signed = false;
        for (int step = 0; step < 12; step++) {
            AdbMessage m;
            try {
                m = AdbMessage.read(in, OUR_MAX_DATA);
            } catch (SocketTimeoutException | SSLException e) {
                throw e;
            } catch (IOException e) {
                // TLS 1.3 is up on our side before the TV has looked at our key, so a refusal can be a plain close
                if (tls) throw new SSLException("THE TV DID NOT TAKE THIS KEY");
                throw e;
            }
            if (m.command == AdbMessage.A_STLS) {
                if (tlsUpgrade == null) throw new IOException("THE TV WANTS TLS BUT NO TLS WAS SET UP");
                new AdbMessage(AdbMessage.A_STLS, STLS_VERSION, 0, null).writeTo(out);
                Socket t = tlsUpgrade.upgrade(plain);
                active = t;
                t.setSoTimeout(waitMs);
                in = t.getInputStream();
                out = t.getOutputStream();
                tls = true;
            } else if (m.command == AdbMessage.A_AUTH && m.arg0 == AdbMessage.AUTH_TOKEN) {
                if (keys == null) throw new IOException("THE TV WANTS A KEY BUT THERE IS NONE");
                try {
                    if (!signed) {
                        new AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_SIGNATURE, 0, keys.signAuthToken(m.payload)).writeTo(out);
                        signed = true;
                    } else {
                        new AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_RSAPUBLICKEY, 0, keys.publicKeyForAdb(name)).writeTo(out);
                    }
                } catch (GeneralSecurityException e) {
                    throw new IOException("COULD NOT SIGN THE TV'S TOKEN");
                }
            } else if (m.command == AdbMessage.A_CNXN) {
                maxData = Math.max(256, Math.min(m.arg1, OUR_MAX_DATA));
                banner = new String(m.payload, StandardCharsets.UTF_8).replace("\u0000", "");
                parseFeatures(banner);
                return;
            } else {
                throw new IOException("UNEXPECTED " + AdbMessage.name(m.command) + " WHILE CONNECTING");
            }
        }
        throw new IOException("THE TV DID NOT FINISH CONNECTING");
    }

    private void parseFeatures(String b) {
        int i = b.indexOf("features=");
        if (i < 0) return;
        String list = b.substring(i + "features=".length());
        int semi = list.indexOf(';');
        if (semi >= 0) list = list.substring(0, semi);
        for (String f : list.split(",")) {
            if (!f.isEmpty()) features.add(f);
        }
    }

    private void send(AdbMessage m) throws IOException {
        synchronized (writeLock) {
            m.writeTo(out);
        }
    }

    /**
     * Asks the TV to end the service that is running (sends CLSE for it). The running call then returns normally
     * when the TV answers. Does nothing when nothing runs. Safe from any thread. The session stays open.
     */
    public void stopCurrent() {
        int l = currentLocal;
        int r = currentRemote;
        if (l == 0 || r == 0 || closed) return;
        try {
            send(new AdbMessage(AdbMessage.A_CLSE, l, r, null));
        } catch (IOException ignored) {
            // the connection is gone, the running call fails by itself
        }
    }

    /** The CNXN banner, like device::ro.product.model=...;features=... */
    public String banner() { return banner; }

    public boolean hasFeature(String f) { return features.contains(f); }

    public boolean isTls() { return tls; }

    public boolean isClosed() { return closed; }

    int maxData() { return maxData; }

    /** Runs `shell:command`. Output goes to the sink. Returns when the command ends. A PTY is used, so lines end with CR LF. */
    public synchronized void shell(String command, Sink sink, int idleTimeoutMs) throws IOException {
        runService("shell:" + command, null, sink, idleTimeoutMs);
    }

    /**
     * Installs an APK the way `adb install` does for one file: `cmd package install -r -S size`, with the file sent as
     * the stream. Falls back to `pm install` when the TV does not list the cmd feature.
     */
    public synchronized void install(InputStream apk, long size, Sink sink, int idleTimeoutMs) throws IOException {
        if (size <= 0) throw new IOException("THE FILE IS EMPTY");
        String service = (features.isEmpty() || features.contains("cmd") ? "exec:cmd package install -r -S " : "exec:pm install -r -S ") + size;
        runService(service, apk, sink, idleTimeoutMs);
    }

    /** Opens a service, optionally sends the input stream's bytes to it, reads output until the daemon closes it. */
    synchronized void runService(String service, InputStream input, Sink sink, int idleTimeoutMs) throws IOException {
        if (closed) throw new IOException("NOT CONNECTED");
        int local = nextLocalId++;
        int remote = 0;
        currentLocal = local;
        currentRemote = 0;
        active.setSoTimeout(idleTimeoutMs);
        try {
            byte[] svc = (service + "\u0000").getBytes(StandardCharsets.UTF_8);
            send(new AdbMessage(AdbMessage.A_OPEN, local, 0, svc));
            boolean opened = false;
            boolean acked = false;
            // wait for OKAY (accepted) or CLSE (refused)
            while (!opened) {
                AdbMessage m = AdbMessage.read(in, OUR_MAX_DATA);
                if (m.arg1 != local) continue;
                if (m.command == AdbMessage.A_OKAY) {
                    remote = m.arg0;
                    currentRemote = remote;
                    opened = true;
                } else if (m.command == AdbMessage.A_CLSE) {
                    throw new IOException("THE TV REFUSED " + service.split(" ")[0].toUpperCase(java.util.Locale.ROOT));
                } else if (m.command == AdbMessage.A_WRTE) {
                    remote = m.arg0;
                    currentRemote = remote;
                    sink.onData(m.payload, 0, m.payload.length);
                    send(new AdbMessage(AdbMessage.A_OKAY, local, remote, null));
                    opened = true;
                }
            }
            if (input != null) {
                byte[] buf = new byte[Math.min(maxData, 64 * 1024)];
                int n;
                while ((n = input.read(buf)) > 0) {
                    byte[] chunk = new byte[n];
                    System.arraycopy(buf, 0, chunk, 0, n);
                    send(new AdbMessage(AdbMessage.A_WRTE, local, remote, chunk));
                    acked = false;
                    while (!acked) {
                        AdbMessage m = AdbMessage.read(in, OUR_MAX_DATA);
                        if (m.arg1 != local) continue;
                        if (m.command == AdbMessage.A_OKAY) {
                            acked = true;
                        } else if (m.command == AdbMessage.A_WRTE) {
                            sink.onData(m.payload, 0, m.payload.length);
                            send(new AdbMessage(AdbMessage.A_OKAY, local, remote, null));
                        } else if (m.command == AdbMessage.A_CLSE) {
                            return; // the TV ended it early, its output says why
                        }
                    }
                }
            }
            while (true) {
                AdbMessage m = AdbMessage.read(in, OUR_MAX_DATA);
                if (m.arg1 != local) continue;
                if (m.command == AdbMessage.A_WRTE) {
                    sink.onData(m.payload, 0, m.payload.length);
                    send(new AdbMessage(AdbMessage.A_OKAY, local, remote, null));
                } else if (m.command == AdbMessage.A_CLSE) {
                    return;
                }
            }
        } catch (SocketTimeoutException e) {
            throw new IOException(closed ? "STOPPED" : "THE TV STOPPED ANSWERING");
        } catch (IOException e) {
            if (closed) throw new IOException("STOPPED");
            throw e;
        } finally {
            currentLocal = 0;
            currentRemote = 0;
        }
    }

    /** Closes the sockets. Safe from any thread, and it ends a running service with an IOException. */
    @Override
    public void close() {
        closed = true;
        try { active.close(); } catch (IOException ignored) { /* already closed */ }
        try { plain.close(); } catch (IOException ignored) { /* already closed */ }
    }
}
