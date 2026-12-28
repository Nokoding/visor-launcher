package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

/** 2.30 the ported client against fake TVs on 127.0.0.1: the pairing exchange, the adb session (plain, AUTH, TLS upgrade), shell, install, stop and timeouts. */
final class Tests230A {
    private Tests230A() {}

    static void run() throws Exception {
        pairing();
        session();
    }

    // ---- pairing against a fake TV

    /** The TV side of pairing, from the same notes. Returns the client's PeerInfo, or null when the code was wrong. */
    static byte[] fakePairingServer(InputStream rawIn, OutputStream out, String code, byte[] keyMaterial, byte[] myPeerData) throws IOException {
        byte[] codeBytes = code.getBytes(StandardCharsets.US_ASCII);
        byte[] password = new byte[codeBytes.length + keyMaterial.length];
        System.arraycopy(codeBytes, 0, password, 0, codeBytes.length);
        System.arraycopy(keyMaterial, 0, password, codeBytes.length, keyMaterial.length);
        DataInputStream in = new DataInputStream(rawIn);
        AdbCSpake bob = new AdbCSpake(AdbCSpake.Role.BOB, AdbCPair.SERVER_NAME, AdbCPair.CLIENT_NAME);
        AdbCPair.writePacket(out, AdbCPair.TYPE_SPAKE2, bob.generateMessage(password));
        AdbCPair.Packet theirs = AdbCPair.readPacket(in, AdbCPair.TYPE_SPAKE2);
        byte[] key = bob.processMessage(theirs.payload);
        AdbCPair.Seal seal = new AdbCPair.Seal(key);
        AdbCPair.Packet peer = AdbCPair.readPacket(in, AdbCPair.TYPE_PEER_INFO);
        byte[] plain = seal.decrypt(peer.payload);
        if (plain == null) return null; // adbd closes the socket
        byte[] mine = new byte[AdbCPair.PEER_INFO_SIZE];
        mine[0] = 1;
        System.arraycopy(myPeerData, 0, mine, 1, myPeerData.length);
        AdbCPair.writePacket(out, AdbCPair.TYPE_PEER_INFO, seal.encrypt(mine));
        return plain;
    }

    static void pairing() throws Exception {
        section("pairing against a fake TV");
        final byte[] material = new byte[64];
        for (int i = 0; i < 64; i++) material[i] = (byte) (i * 5 + 9);
        final AdbCKeys keys = Tests230.keysForTests();
        final byte[] line = keys.publicKeyForAdb("Pixel 8");
        for (final String serverCode : new String[] {"482915", "000000"}) {
            final ServerSocket ss = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            final AtomicReference<byte[]> serverGot = new AtomicReference<>();
            final AtomicReference<Throwable> serverErr = new AtomicReference<>();
            Thread t = new Thread(new Runnable() {
                @Override public void run() {
                    try (Socket s = ss.accept()) {
                        serverGot.set(fakePairingServer(s.getInputStream(), s.getOutputStream(), serverCode, material, "tv-guid-1234".getBytes(StandardCharsets.US_ASCII)));
                    } catch (Throwable e) {
                        serverErr.set(e);
                    }
                }
            });
            t.start();
            // right code first, then a wrong one for the second server
            String typed = serverCode.equals("482915") ? "482915" : "111111";
            try (Socket c = new Socket("127.0.0.1", ss.getLocalPort())) {
                c.setSoTimeout(5000);
                if (typed.equals(serverCode)) {
                    byte[] peer = AdbCPair.pair(c.getInputStream(), c.getOutputStream(), typed, material, line);
                    t.join(5000);
                    check(peer.length == AdbCPair.PEER_INFO_SIZE && peer[0] == 1 && new String(peer, 1, 12, StandardCharsets.US_ASCII).equals("tv-guid-1234"), "right code: the TV's peer info comes back");
                    byte[] got = serverGot.get();
                    check(got != null && got.length == AdbCPair.PEER_INFO_SIZE && got[0] == 0, "the TV got a type 0 (RSA key) peer info of 8192 bytes");
                    check(got != null && Arrays.equals(Arrays.copyOfRange(got, 1, 1 + line.length), line) && got[1 + line.length] == 0, "the TV got our key line, NUL terminated and zero padded");
                    check(serverErr.get() == null, "the fake TV saw no error");
                } else {
                    boolean threw = false;
                    String msg = "";
                    try {
                        AdbCPair.pair(c.getInputStream(), c.getOutputStream(), typed, material, line);
                    } catch (IOException e) {
                        threw = true;
                        msg = String.valueOf(e.getMessage());
                    }
                    t.join(5000);
                    check(threw && msg.startsWith("WRONG CODE"), "wrong code: WRONG CODE (" + msg + ")");
                    check(!msg.contains(typed), "the message never holds the code");
                    check(serverGot.get() == null && serverErr.get() == null, "the fake TV closed without answering");
                }
            }
            ss.close();
        }
        // bad inputs never touch the stream
        boolean threw = false;
        try { AdbCPair.pair(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream(), "123456", new byte[10], new byte[5]); } catch (IOException e) { threw = true; }
        check(threw, "short key material is refused");
        // a header with a huge size
        byte[] huge = {1, 0, 0x7f, 0, 0, 0};
        threw = false;
        try { AdbCPair.readPacket(new DataInputStream(new ByteArrayInputStream(huge)), 0); } catch (IOException e) { threw = true; }
        check(threw, "a huge packet size is refused");
        byte[] wrongVersion = {2, 0, 0, 0, 0, 5, 1, 2, 3, 4, 5};
        threw = false;
        try { AdbCPair.readPacket(new DataInputStream(new ByteArrayInputStream(wrongVersion)), 0); } catch (IOException e) { threw = true; }
        check(threw, "a wrong header version is refused");
        AdbCPair.Seal s1 = new AdbCPair.Seal(new byte[64]);
        AdbCPair.Seal s2 = new AdbCPair.Seal(new byte[64]);
        byte[] first = s1.encrypt(new byte[16]);
        byte[] second = s1.encrypt(new byte[16]);
        check(!Arrays.equals(first, second), "the nonce counter moves on every message");
        check(s2.decrypt(first) != null && s2.decrypt(second) != null, "the other side's counter follows");
        check(s2.decrypt(first) == null, "a replayed message fails");
    }

    // ---- sessions against a fake adbd

    /** A small adbd. mode: "plain", "auth", "tls". Handles shell, exec install and a refusal. */
    static final class FakeAdbd implements Runnable {
        final ServerSocket server;
        final String mode;
        final String features;
        final AtomicReference<String> seenService = new AtomicReference<>();
        final AtomicReference<byte[]> installed = new AtomicReference<>();
        final AtomicReference<byte[]> authSignature = new AtomicReference<>();
        final AtomicReference<byte[]> authKey = new AtomicReference<>();
        final AtomicReference<X509Certificate[]> clientChain = new AtomicReference<>();
        final AtomicReference<Throwable> error = new AtomicReference<>();
        final byte[] token = new byte[20];
        final SSLContext tlsContext;
        volatile int maxIn = 256 * 1024;
        volatile int wrongSigRounds; // how many signatures to refuse before asking for the key

        FakeAdbd(String mode, String features, SSLContext tlsContext) throws IOException {
            this.server = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
            this.mode = mode;
            this.features = features;
            this.tlsContext = tlsContext;
            for (int i = 0; i < 20; i++) token[i] = (byte) (200 - i);
        }

        int port() { return server.getLocalPort(); }

        @Override public void run() {
            try (Socket s = server.accept()) {
                InputStream in = s.getInputStream();
                OutputStream out = s.getOutputStream();
                AdbCMsg cn = AdbCMsg.read(in, 1 << 20);
                if (cn.command != AdbCMsg.A_CNXN) throw new IOException("expected CNXN");
                if (mode.equals("tls")) {
                    new AdbCMsg(AdbCMsg.A_STLS, AdbCConn.STLS_VERSION, 0, null).writeTo(out);
                    AdbCMsg reply = AdbCMsg.read(in, 1 << 20);
                    if (reply.command != AdbCMsg.A_STLS) throw new IOException("expected STLS");
                    SSLSocket t = (SSLSocket) tlsContext.getSocketFactory().createSocket(s, null, s.getPort(), true);
                    t.setUseClientMode(false);
                    t.setNeedClientAuth(true);
                    t.setEnabledProtocols(new String[] {"TLSv1.3"});
                    t.startHandshake();
                    clientChain.set((X509Certificate[]) t.getSession().getPeerCertificates());
                    in = t.getInputStream();
                    out = t.getOutputStream();
                    new AdbCMsg(AdbCMsg.A_CNXN, AdbCConn.VERSION, 1 << 20, ("device::ro.product.model=FakeTV;features=" + features).getBytes(StandardCharsets.US_ASCII)).writeTo(out);
                    serve(in, out);
                    return;
                }
                if (mode.equals("auth")) {
                    new AdbCMsg(AdbCMsg.A_AUTH, AdbCMsg.AUTH_TOKEN, 0, token).writeTo(out);
                    AdbCMsg sig = AdbCMsg.read(in, 1 << 20);
                    authSignature.set(sig.payload);
                    // pretend the key is unknown: ask again, the client must send its public key
                    new AdbCMsg(AdbCMsg.A_AUTH, AdbCMsg.AUTH_TOKEN, 0, token).writeTo(out);
                    AdbCMsg key = AdbCMsg.read(in, 1 << 20);
                    if (key.arg0 != AdbCMsg.AUTH_RSAPUBLICKEY) throw new IOException("expected the public key");
                    authKey.set(key.payload);
                }
                new AdbCMsg(AdbCMsg.A_CNXN, AdbCConn.VERSION, 1 << 20, ("device::ro.product.model=FakeTV;features=" + features).getBytes(StandardCharsets.US_ASCII)).writeTo(out);
                serve(in, out);
            } catch (Throwable e) {
                if (!(e instanceof IOException && String.valueOf(e.getMessage()).contains("CLOSED"))) error.set(e);
            }
        }

        private void serve(InputStream in, OutputStream out) throws IOException {
            while (true) {
                AdbCMsg m;
                try { m = AdbCMsg.read(in, 1 << 20); } catch (IOException e) { return; }
                if (m.command != AdbCMsg.A_OPEN) continue;
                String svc = new String(m.payload, 0, m.payload.length - 1, StandardCharsets.UTF_8);
                seenService.set(svc);
                int local = m.arg0;
                int remote = 77;
                if (svc.startsWith("refuse:")) {
                    new AdbCMsg(AdbCMsg.A_CLSE, 0, local, null).writeTo(out);
                    continue;
                }
                new AdbCMsg(AdbCMsg.A_OKAY, remote, local, null).writeTo(out);
                if (svc.startsWith("shell:echo ")) {
                    String text = svc.substring("shell:echo ".length());
                    write(out, remote, local, (text + "\r\n").getBytes(StandardCharsets.UTF_8), in);
                } else if (svc.equals("shell:big")) {
                    byte[] chunk = new byte[1000];
                    Arrays.fill(chunk, (byte) 'x');
                    for (int i = 0; i < 50; i++) write(out, remote, local, chunk, in);
                } else if (svc.equals("shell:forever")) {
                    byte[] line = "tick\r\n".getBytes(StandardCharsets.US_ASCII);
                    boolean going = true;
                    while (going) going = write(out, remote, local, line, in);
                    new AdbCMsg(AdbCMsg.A_CLSE, remote, local, null).writeTo(out);
                    continue;
                } else if (svc.equals("shell:hang")) {
                    try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
                } else if (svc.startsWith("exec:cmd package install -r -S ") || svc.startsWith("exec:pm install -r -S ")) {
                    long size = Long.parseLong(svc.substring(svc.lastIndexOf(' ') + 1));
                    ByteArrayOutputStream got = new ByteArrayOutputStream();
                    while (got.size() < size) {
                        AdbCMsg w = AdbCMsg.read(in, 1 << 20);
                        if (w.command != AdbCMsg.A_WRTE) continue;
                        got.write(w.payload);
                        new AdbCMsg(AdbCMsg.A_OKAY, remote, local, null).writeTo(out);
                    }
                    installed.set(got.toByteArray());
                    write(out, remote, local, "Success\r\n".getBytes(StandardCharsets.US_ASCII), in);
                }
                new AdbCMsg(AdbCMsg.A_CLSE, remote, local, null).writeTo(out);
            }
        }

        /** Sends one WRTE and waits for the client's OKAY, as adbd does. */
        private boolean write(OutputStream out, int remote, int local, byte[] data, InputStream in) throws IOException {
            new AdbCMsg(AdbCMsg.A_WRTE, remote, local, data).writeTo(out);
            while (true) {
                AdbCMsg m = AdbCMsg.read(in, 1 << 20);
                if (m.command == AdbCMsg.A_OKAY) return true;
                if (m.command == AdbCMsg.A_CLSE) return false;
            }
        }
    }

    private static final class Collect implements AdbCConn.Sink {
        final ByteArrayOutputStream buf = new ByteArrayOutputStream();
        @Override public void onData(byte[] b, int off, int len) { buf.write(b, off, len); }
        String text() { return new String(buf.toByteArray(), StandardCharsets.UTF_8); }
    }

    static void session() throws Exception {
        final AdbCKeys keys = Tests230.keysForTests();

        section("session: plain adb over TCP");
        FakeAdbd d = new FakeAdbd("plain", "shell_v2,cmd,stat_v2", null);
        Thread t = new Thread(d);
        t.start();
        AdbCConn s = AdbCConn.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
        check(s.banner().contains("ro.product.model=FakeTV") && s.hasFeature("cmd") && !s.hasFeature("nope") && !s.isTls(), "banner and features");
        Collect c = new Collect();
        s.shell("echo hello world", c, 5000);
        check("hello world\r\n".equals(c.text()) && "shell:echo hello world".equals(d.seenService.get()), "a shell command runs and its output comes back");
        c = new Collect();
        s.shell("big", c, 5000);
        check(c.text().length() == 50000, "50 KB of output over many packets");
        boolean threw = false;
        try { s.runService("refuse:x", null, new Collect(), 5000); } catch (IOException e) { threw = e.getMessage().startsWith("THE TV REFUSED"); }
        check(threw, "a refused service is an IOException");
        c = new Collect();
        s.shell("echo again", c, 5000);
        check("again\r\n".equals(c.text()), "the session is still usable after a refusal");
        byte[] apk = new byte[300000];
        for (int i = 0; i < apk.length; i++) apk[i] = (byte) (i * 31 + 7);
        c = new Collect();
        s.install(new ByteArrayInputStream(apk), apk.length, c, 5000);
        check(Arrays.equals(apk, d.installed.get()) && "exec:cmd package install -r -S 300000".equals(d.seenService.get()), "install sends the exact bytes through `cmd package install -S size`");
        check(c.text().startsWith("Success"), "install output comes back");
        threw = false;
        try { s.install(new ByteArrayInputStream(new byte[0]), 0, c, 5000); } catch (IOException e) { threw = true; }
        check(threw, "an empty APK is refused before anything is sent");
        s.close();
        threw = false;
        try { s.shell("echo x", new Collect(), 1000); } catch (IOException e) { threw = true; }
        check(threw && s.isClosed(), "a closed session refuses commands");
        t.join(3000);
        check(d.error.get() == null, "the fake TV saw no protocol error: " + d.error.get());

        section("session: install falls back to pm");
        d = new FakeAdbd("plain", "shell_v2", null);
        t = new Thread(d);
        t.start();
        s = AdbCConn.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
        s.install(new ByteArrayInputStream(new byte[100]), 100, new Collect(), 5000);
        check("exec:pm install -r -S 100".equals(d.seenService.get()), "pm install when the cmd feature is missing");
        s.close();
        t.join(3000);

        section("session: stop and timeout");
        d = new FakeAdbd("plain", "cmd", null);
        t = new Thread(d);
        t.start();
        final AdbCConn hung = AdbCConn.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
        long t0 = System.currentTimeMillis();
        threw = false;
        String msg = "";
        try { hung.shell("hang", new Collect(), 400); } catch (IOException e) { threw = true; msg = e.getMessage(); }
        check(threw && msg.contains("STOPPED ANSWERING") && System.currentTimeMillis() - t0 < 2500, "a silent TV times out: " + msg);
        hung.close();
        t.join(4000);
        d = new FakeAdbd("plain", "cmd", null);
        t = new Thread(d);
        t.start();
        final AdbCConn stop = AdbCConn.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
        new Thread(new Runnable() {
            @Override public void run() {
                try { Thread.sleep(300); } catch (InterruptedException ignored) { /* test */ }
                stop.close();
            }
        }).start();
        threw = false;
        msg = "";
        try { stop.shell("hang", new Collect(), 10000); } catch (IOException e) { threw = true; msg = e.getMessage(); }
        check(threw && "STOPPED".equals(msg), "close() from another thread stops a running command: " + msg);
        t.join(4000);

        section("session: stop one command, keep the session");
        d = new FakeAdbd("plain", "cmd", null);
        t = new Thread(d);
        t.start();
        final AdbCConn keep = AdbCConn.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
        keep.stopCurrent(); // nothing runs: must do nothing
        final Collect ticks = new Collect();
        new Thread(new Runnable() {
            @Override public void run() {
                try { Thread.sleep(300); } catch (InterruptedException ignored) { /* test */ }
                keep.stopCurrent();
            }
        }).start();
        keep.shell("forever", ticks, 5000);
        check(ticks.text().startsWith("tick") && !keep.isClosed(), "stopCurrent ends a running command and the session stays open");
        c = new Collect();
        keep.shell("echo after stop", c, 5000);
        check("after stop\r\n".equals(c.text()), "the session runs the next command after a stop");
        keep.close();
        t.join(3000);

        section("session: old style AUTH");
        d = new FakeAdbd("auth", "cmd", null);
        t = new Thread(d);
        t.start();
        s = AdbCConn.open(new Socket("127.0.0.1", d.port()), keys, "Pixel 8", null);
        c = new Collect();
        s.shell("echo ok", c, 5000);
        check("ok\r\n".equals(c.text()), "connected after AUTH");
        byte[] sig = d.authSignature.get();
        BigInteger opened = new BigInteger(1, sig).modPow(keys.publicKey.getPublicExponent(), keys.publicKey.getModulus());
        byte[] ob = opened.toByteArray();
        byte[] block = new byte[256];
        System.arraycopy(ob, Math.max(0, ob.length - 256), block, 256 - Math.min(256, ob.length), Math.min(256, ob.length));
        check(Arrays.equals(block, AdbCPubkey.authBlock(d.token)), "the first AUTH answer is a valid signature of the token");
        byte[] pk = d.authKey.get();
        check(pk != null && Arrays.equals(pk, keys.publicKeyForAdb("Pixel 8")), "the second AUTH answer is the public key with our name");
        s.close();
        t.join(3000);
        threw = false;
        try { AdbCConn.open(new Socket("127.0.0.1", startSilent()), keys, "x", null); } catch (IOException e) { threw = true; }
        check(threw, "a daemon that sends junk is an IOException");

        section("session: TLS upgrade (Wireless debugging)");
        AdbCKeys serverKeys = AdbCKeys.generate("fake tv");
        SSLContext serverCtx = serverContext(serverKeys);
        d = new FakeAdbd("tls", "shell_v2,cmd", serverCtx);
        t = new Thread(d);
        t.start();
        final SSLContext clientCtx = AdbCTls.create(keys);
        final Socket plain = new Socket("127.0.0.1", d.port());
        final int port = d.port();
        s = AdbCConn.open(plain, keys, "Pixel", new AdbCConn.TlsUpgrade() {
            @Override public Socket upgrade(Socket p) throws IOException { return AdbCTls.wrap(clientCtx, p, "127.0.0.1", port); }
        });
        check(s.isTls(), "the session is TLS after STLS");
        c = new Collect();
        s.shell("echo secure", c, 5000);
        check("secure\r\n".equals(c.text()), "a command runs over TLS 1.3");
        X509Certificate[] chain = d.clientChain.get();
        check(chain != null && chain.length == 1 && ((RSAPublicKey) chain[0].getPublicKey()).getModulus().equals(keys.publicKey.getModulus()), "the TV saw our key as the client certificate");
        s.close();
        t.join(3000);
        check(d.error.get() == null, "the fake TV saw no protocol error: " + d.error.get());
        threw = false;
        FakeAdbd d2 = new FakeAdbd("tls", "cmd", serverCtx);
        Thread t2 = new Thread(d2);
        t2.start();
        try { AdbCConn.open(new Socket("127.0.0.1", d2.port()), keys, "x", null); } catch (IOException e) { threw = true; }
        check(threw, "STLS without a TLS setup is an IOException");
        t2.join(3000);
    }

    /** A server that answers with garbage and closes. Returns its port. */
    private static int startSilent() throws IOException {
        final ServerSocket ss = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"));
        new Thread(new Runnable() {
            @Override public void run() {
                try (Socket s = ss.accept()) {
                    s.getOutputStream().write(new byte[40]);
                    Thread.sleep(200);
                } catch (Exception ignored) {
                    // test double
                }
            }
        }).start();
        return ss.getLocalPort();
    }

    static SSLContext serverContext(AdbCKeys k) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("s", k.privateKey, "pw".toCharArray(), new java.security.cert.Certificate[] {k.certificate});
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
}
