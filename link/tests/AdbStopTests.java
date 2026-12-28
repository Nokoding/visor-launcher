package com.nokoding.visorlink;

import com.nokoding.visorlink.adb.AdbKeys;
import com.nokoding.visorlink.adb.AdbSession;
import com.nokoding.visorlink.adb.Spake2;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * 1.17 pairing and connecting against TVs that go wrong: they never accept, stay silent, send half an answer or close early.
 * Every step ends by its own limit, STOP ends it at once, and the next try works.
 */
public final class AdbStopTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static final String CODE = "482915";
    private static final byte[] MATERIAL = new byte[64];
    private static AdbKeys keys;
    private static SSLContext server;

    /** How the fake TV goes wrong. */
    enum Tv { GOOD, SILENT, CLOSE, TLS_SILENT, TLS_CLOSE, HALF_FIRST, HALF_SECOND, NEVER_ACCEPT }

    private static final class Fake implements AutoCloseable {
        final ServerSocket ss;
        final CountDownLatch there = new CountDownLatch(1), gone = new CountDownLatch(1);
        private final List<Socket> fillers = new ArrayList<>();

        Fake(final boolean pairing, final Tv mode) throws Exception {
            ss = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            if (mode == Tv.NEVER_ACCEPT) {
                // a full queue: the next hello gets no answer at all
                for (int i = 0; i < 4; i++) {
                    Socket s = new Socket();
                    fillers.add(s);
                    try { s.connect(ss.getLocalSocketAddress(), 200); } catch (IOException full) { break; }
                }
                there.countDown();
                return;
            }
            AdbRun.daemon("fake-tv", new Runnable() {
                @Override public void run() {
                    try (Socket s = ss.accept()) {
                        if (pairing) pairingTv(s, mode); else adbTv(s, mode);
                    } catch (Exception expected) {
                        // the phone gave up
                    } finally {
                        there.countDown();
                        gone.countDown();
                    }
                }
            });
        }

        int port() { return ss.getLocalPort(); }

        @Override public void close() throws IOException {
            for (Socket s : fillers) s.close();
            ss.close();
        }

        private void stall(InputStream in) throws IOException {
            there.countDown();
            while (in.read() >= 0) { /* reads until the phone closes */ }
        }

        private SSLSocket tls(Socket s) throws IOException {
            SSLSocket t = (SSLSocket) server.getSocketFactory().createSocket(s, null, s.getPort(), true);
            t.setUseClientMode(false);
            t.setNeedClientAuth(true);
            t.setEnabledProtocols(new String[] {"TLSv1.3"});
            t.startHandshake();
            return t;
        }

        private void pairingTv(Socket s, Tv mode) throws IOException {
            if (mode == Tv.SILENT) { stall(s.getInputStream()); return; }
            if (mode == Tv.CLOSE) return;
            SSLSocket t = tls(s);
            InputStream in = t.getInputStream();
            OutputStream out = t.getOutputStream();
            if (mode == Tv.TLS_SILENT) { stall(in); return; }
            if (mode == Tv.TLS_CLOSE) return;
            byte[] password = new byte[CODE.length() + MATERIAL.length];
            System.arraycopy(CODE.getBytes(StandardCharsets.US_ASCII), 0, password, 0, CODE.length());
            System.arraycopy(MATERIAL, 0, password, CODE.length(), MATERIAL.length);
            Spake2 bob = new Spake2(Spake2.Role.BOB, "adb pair server\u0000".getBytes(StandardCharsets.US_ASCII),
                    "adb pair client\u0000".getBytes(StandardCharsets.US_ASCII));
            byte[] mine = bob.generateMessage(password);
            DataInputStream data = new DataInputStream(in);
            byte[] theirs = packet(data);
            if (mode == Tv.HALF_FIRST) {
                out.write(new byte[] {1, 0, 0, 0, 0, (byte) mine.length});
                out.write(mine, 0, mine.length / 2);
                out.flush();
                stall(in);
                return;
            }
            send(out, 0, mine);
            byte[] key = bob.processMessage(theirs);
            packet(data);
            if (mode == Tv.HALF_SECOND) {
                out.write(new byte[] {1, 1, 0, 0});
                out.flush();
                stall(in);
                return;
            }
            // the TV's own PeerInfo, sealed the way PairingClient seals: a fake is enough for the phone to finish
            send(out, 1, Seal.first(key, new byte[1 << 13]));
            stall(in);
        }

        private static byte[] packet(DataInputStream in) throws IOException {
            byte[] h = new byte[6];
            in.readFully(h);
            byte[] p = new byte[((h[2] & 255) << 24) | ((h[3] & 255) << 16) | ((h[4] & 255) << 8) | (h[5] & 255)];
            in.readFully(p);
            return p;
        }

        private static void send(OutputStream out, int type, byte[] p) throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            b.write(1);
            b.write(type);
            b.write(new byte[] {0, 0, (byte) (p.length >> 8), (byte) p.length});
            b.write(p);
            out.write(b.toByteArray());
            out.flush();
        }

        private void adbTv(Socket s, Tv mode) throws IOException {
            InputStream in = s.getInputStream();
            OutputStream out = s.getOutputStream();
            readMessage(in);
            if (mode == Tv.SILENT) { stall(in); return; }
            if (mode == Tv.CLOSE) return;
            if (mode == Tv.HALF_FIRST) {
                out.write(new byte[] {'C', 'N', 'X', 'N', 1, 0, 0});
                out.flush();
                stall(in);
                return;
            }
            writeMessage(out, "STLS", 0x01000000, 0, new byte[0]);
            readMessage(in);
            if (mode == Tv.TLS_SILENT) { stall(in); return; }   // never answers the TLS hello
            SSLSocket t = tls(s);
            in = t.getInputStream();
            out = t.getOutputStream();
            if (mode == Tv.TLS_CLOSE) return;
            if (mode == Tv.HALF_SECOND) { stall(in); return; }  // TLS is up, the hello never comes
            writeMessage(out, "CNXN", 0x01000001, 1 << 20, "device::features=cmd".getBytes(StandardCharsets.US_ASCII));
            stall(in);
        }
    }

    /** One adb message: six little endian words, then the payload. */
    private static void readMessage(InputStream raw) throws IOException {
        DataInputStream in = new DataInputStream(raw);
        byte[] h = new byte[24];
        in.readFully(h);
        in.readFully(new byte[java.nio.ByteBuffer.wrap(h).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt(12)]);
    }

    private static void writeMessage(OutputStream out, String command, int arg0, int arg1, byte[] payload) throws IOException {
        int c = java.nio.ByteBuffer.wrap(command.getBytes(StandardCharsets.US_ASCII)).order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt();
        int sum = 0;
        for (byte b : payload) sum += b & 255;
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(24 + payload.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.putInt(c).putInt(arg0).putInt(arg1).putInt(payload.length).putInt(sum).putInt(c ^ 0xFFFFFFFF).put(payload);
        out.write(h.array());
        out.flush();
    }

    /** AES-128-GCM with nonce 0, the first packet of a direction. */
    private static final class Seal {
        static byte[] first(byte[] spakeKey, byte[] plain) throws IOException {
            try {
                javax.crypto.Mac m = javax.crypto.Mac.getInstance("HmacSHA256");
                m.init(new javax.crypto.spec.SecretKeySpec(new byte[32], "HmacSHA256"));
                byte[] prk = m.doFinal(spakeKey);
                m.init(new javax.crypto.spec.SecretKeySpec(prk, "HmacSHA256"));
                m.update("adb pairing_auth aes-128-gcm key".getBytes(StandardCharsets.US_ASCII));
                m.update((byte) 1);
                byte[] okm = m.doFinal();
                javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding");
                c.init(javax.crypto.Cipher.ENCRYPT_MODE, new javax.crypto.spec.SecretKeySpec(okm, 0, 16, "AES"),
                        new javax.crypto.spec.GCMParameterSpec(128, new byte[12]));
                return c.doFinal(plain);
            } catch (java.security.GeneralSecurityException e) {
                throw new IOException(e);
            }
        }
    }

    private static AdbLink.Limits limits(int ms) {
        AdbLink.Limits l = new AdbLink.Limits();
        l.connect = l.tls = l.read = l.talk = l.hello = l.allow = ms;
        return l;
    }

    private static void pair(AdbRun run, int port, AdbLink.Limits l) throws Exception {
        AdbLink.pair(run, "127.0.0.1", port, CODE, keys, "Phone", new AdbLink.Exporter() {
            @Override public byte[] export(SSLSocket s) { return MATERIAL.clone(); }
        }, l);
    }

    private static void connect(AdbRun run, int port, AdbLink.Limits l) throws Exception {
        AdbSession s = AdbLink.connect(run, "127.0.0.1", port, keys, "Phone", true, l.hello, l);
        check(s.isTls() && !s.isClosed(), "a good TV: the session is open and TLS");
        s.close();
    }

    private static Exception attempt(boolean pairing, AdbRun run, int port, AdbLink.Limits l) {
        try {
            if (pairing) pair(run, port, l); else connect(run, port, l);
            return null;
        } catch (Exception e) {
            return e;
        }
    }

    private static long ms(long since) { return (System.nanoTime() - since) / 1_000_000L; }

    private static void one(final boolean pairing, Tv mode) throws Exception {
        String name = (pairing ? "pairing, " : "connecting, ") + mode;
        boolean closes = mode == Tv.CLOSE || mode == Tv.TLS_CLOSE;
        // 1. the step's own limit ends it
        try (Fake tv = new Fake(pairing, mode)) {
            long from = System.nanoTime();
            Exception e = attempt(pairing, new AdbRun(), tv.port(), limits(700));
            check(e != null, name + ": fails");
            check(ms(from) < 5000, name + ": ends by its limit (" + ms(from) + " ms)");
            if (!closes) check(e instanceof SocketTimeoutException, name + ": says it was too slow (" + e + ")");
            check(!AdbTrouble.from(e, pairing).line().isEmpty(), name + ": has words");
            if (mode != Tv.NEVER_ACCEPT) check(tv.gone.await(3, TimeUnit.SECONDS), name + ": the socket is closed");
        }
        // 2. STOP ends it at once, long before any limit
        if (!closes) {
            try (Fake tv = new Fake(pairing, mode)) {
                final AdbRun run = new AdbRun();
                final Exception[] got = new Exception[1];
                final CountDownLatch done = new CountDownLatch(1);
                final int port = tv.port();
                AdbRun.daemon("job", new Runnable() {
                    @Override public void run() {
                        got[0] = attempt(pairing, run, port, limits(30000));
                        done.countDown();
                    }
                });
                tv.there.await(3, TimeUnit.SECONDS);
                Thread.sleep(200);
                long from = System.nanoTime();
                run.stop();
                check(done.await(2, TimeUnit.SECONDS) && ms(from) < 1000, name + ": STOP ends it at once (" + ms(from) + " ms)");
                check(got[0] instanceof AdbRun.Stopped, name + ": says stopped (" + got[0] + ")");
                if (mode != Tv.NEVER_ACCEPT) check(tv.gone.await(3, TimeUnit.SECONDS), name + ": STOP closes the socket");
                check(attempt(pairing, run, port, limits(30000)) instanceof AdbRun.Stopped, name + ": a stopped job does nothing more");
            }
        }
        // 3. the next try works
        try (Fake tv = new Fake(pairing, Tv.GOOD)) {
            Exception e = attempt(pairing, new AdbRun(), tv.port(), limits(5000));
            check(e == null, name + ": the next try works (" + e + ")");
        }
    }

    /** A step that ignores its socket and never comes back cannot hold the job either. */
    private static void deaf() throws Exception {
        final AdbRun run = new AdbRun();
        final CountDownLatch never = new CountDownLatch(1);
        AdbRun.Work<Void> hang = new AdbRun.Work<Void>() {
            @Override public Void run() throws Exception {
                never.await();
                return null;
            }
        };
        long from = System.nanoTime();
        boolean slow = false;
        try { run.step(300, hang); } catch (SocketTimeoutException e) { slow = true; }
        check(slow && ms(from) < 2000, "a step that never returns ends by its limit");
        AdbRun.daemon("stop", new Runnable() {
            @Override public void run() {
                try { Thread.sleep(200); } catch (InterruptedException ignored) { return; }
                run.stop();
            }
        });
        from = System.nanoTime();
        boolean stopped = false;
        try { run.step(60000, hang); } catch (AdbRun.Stopped e) { stopped = true; }
        check(stopped && ms(from) < 2000, "and STOP ends it");
        never.countDown();
        Socket s = new Socket();
        run.hold(s);
        Thread.sleep(200);
        check(s.isClosed(), "what is held after STOP is closed at once");
    }

    private static SSLContext serverContext(AdbKeys k) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("s", java.security.KeyFactory.getInstance("RSA")
                .generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(k.privateKeyBytes())), "pw".toCharArray(),
                new java.security.cert.Certificate[] {java.security.cert.CertificateFactory.getInstance("X.509")
                        .generateCertificate(new java.io.ByteArrayInputStream(k.certificateBytes()))});
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(ks, "pw".toCharArray());
        SSLContext c = SSLContext.getInstance("TLSv1.3");
        c.init(kmf.getKeyManagers(), new TrustManager[] {new X509ExtendedTrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String a, Socket s) { }
            @Override public void checkServerTrusted(X509Certificate[] chain, String a, Socket s) { }
            @Override public void checkClientTrusted(X509Certificate[] chain, String a, SSLEngine e) { }
            @Override public void checkServerTrusted(X509Certificate[] chain, String a, SSLEngine e) { }
            @Override public void checkClientTrusted(X509Certificate[] chain, String a) { }
            @Override public void checkServerTrusted(X509Certificate[] chain, String a) { }
            @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        }}, null);
        return c;
    }

    public static void main(String[] args) throws Exception {
        System.out.println("[adb time limits and STOP]");
        keys = AdbKeys.generate("Visor Link test");
        server = serverContext(AdbKeys.generate("fake TV"));
        for (Tv mode : Tv.values()) {
            if (mode == Tv.GOOD) continue;
            one(true, mode);
            one(false, mode);
        }
        deaf();
        System.out.println(pass + " passed, " + fail + " failed (adb stop tests)");
        if (fail > 0) System.exit(1);
    }
}
