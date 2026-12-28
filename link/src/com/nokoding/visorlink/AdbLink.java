package com.nokoding.visorlink;

import com.nokoding.visorlink.adb.AdbKeys;
import com.nokoding.visorlink.adb.AdbSession;
import com.nokoding.visorlink.adb.AdbTlsContext;
import com.nokoding.visorlink.adb.PairingClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;

/**
 * 1.17 the network steps of pairing and connecting, each with its own limit (AdbRun). Every socket gets a read timeout of its
 * own, the TLS one too: a timeout set only on the socket under it does not reach Android's TLS socket. Pure Java.
 */
final class AdbLink {
    /** The one Android only step of pairing comes in from outside. */
    interface Exporter {
        byte[] export(SSLSocket s) throws IOException;
    }

    /** The limits in milliseconds. Tests shorten them. */
    static final class Limits {
        int connect = 5000;
        /** The TLS handshake. */
        int tls = 10000;
        /** One read of the pairing talk. */
        int read = 10000;
        /** The whole pairing talk, both answers. */
        int talk = 20000;
        /** The adb hello on a TV that knows this phone. */
        int hello = 15000;
        /** By hand on port 5555 the TV waits for a person to tap Allow. */
        int allow = 65000;
    }

    private AdbLink() {}

    private static Socket dial(final AdbRun run, final String host, final int port, final Limits l) throws Exception {
        final Socket plain = run.hold(new Socket(Proxy.NO_PROXY));
        run.step(l.connect + 1000, new AdbRun.Work<Void>() {
            @Override public Void run() throws IOException {
                plain.connect(new InetSocketAddress(host, port), l.connect);
                return null;
            }
        });
        return plain;
    }

    private static SSLSocket secure(final AdbRun run, SSLContext ctx, Socket plain, String host, int port, final Limits l) throws Exception {
        final SSLSocket ssl = run.hold(AdbTlsContext.layer(ctx, plain, host, port));
        ssl.setSoTimeout(l.tls);
        run.step(l.tls, new AdbRun.Work<Void>() {
            @Override public Void run() throws IOException {
                ssl.startHandshake();
                return null;
            }
        });
        return ssl;
    }

    /** Pairs on the pairing port. secret is the typed code or the one tap's password. */
    static void pair(AdbRun run, String host, int port, final String secret, final AdbKeys keys, final String name, Exporter exporter,
                     final Limits l) throws Exception {
        try {
            Socket plain = dial(run, host, port, l);
            plain.setSoTimeout(l.read);
            plain.setTcpNoDelay(true);
            final SSLSocket ssl = secure(run, AdbTlsContext.create(keys), plain, host, port, l);
            ssl.setSoTimeout(l.read);
            final byte[] material = exporter.export(ssl);
            run.step(l.talk, new AdbRun.Work<Void>() {
                @Override public Void run() throws Exception {
                    PairingClient.pair(ssl.getInputStream(), ssl.getOutputStream(), secret, material, keys.publicKeyForAdb(name));
                    return null;
                }
            });
        } finally {
            run.drop();
        }
    }

    /**
     * Opens the adb session. waitMs is how long the TV may take for each part of the hello. tls false is a phone without TLS
     * 1.3 (Android 9).
     */
    static AdbSession connect(final AdbRun run, final String host, final int port, final AdbKeys keys, final String name, boolean tls,
                              final int waitMs, final Limits l) throws Exception {
        boolean opened = false;
        try {
            final Socket plain = dial(run, host, port, l);
            final SSLContext ctx = tls ? AdbTlsContext.create(keys) : null;
            final AdbSession.TlsUpgrade up = ctx == null ? null : new AdbSession.TlsUpgrade() {
                @Override public Socket upgrade(Socket p) throws IOException {
                    try {
                        return secure(run, ctx, p, host, port, l);
                    } catch (IOException e) {
                        throw e;
                    } catch (Exception e) {
                        throw new IOException("STOPPED");
                    }
                }
            };
            AdbSession s = run.step(waitMs + l.tls, new AdbRun.Work<AdbSession>() {
                @Override public AdbSession run() throws IOException {
                    AdbSession made = AdbSession.open(plain, keys, name, up, waitMs);
                    if (run.stopped()) {
                        made.close();
                        throw new AdbRun.Stopped();
                    }
                    return made;
                }
            });
            // the session owns its sockets from here
            run.forget();
            opened = true;
            return s;
        } finally {
            if (!opened) run.drop();
        }
    }
}
