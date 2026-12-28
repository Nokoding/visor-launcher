package com.nokoding.visorlink.adb;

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
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.security.KeyFactory;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * JVM tests for the embedded ADB client (package com.nokoding.visorlink.adb). Run by link/tools/test.sh.
 * The fake TVs below are written from the same protocol notes as the client, so they prove the client is
 * self consistent and follows those notes. They do NOT prove it works against a real adbd.
 * The SPAKE2 vectors were made with the throwaway oracle (Spake2-Java, outside the repo) that is known to work with
 * Android 11 wireless debugging, with fixed random bytes.
 */
public final class AdbTests {
    private static int pass;
    private static int fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++; else { fail++; System.out.println("  FAIL: " + what); }
    }

    private static void section(String s) { System.out.println("[" + s + "]"); }

    public static void main(String[] args) throws Exception {
        spake();
        hkdf();
        pubkey();
        keys();
        message();
        pairing();
        session();
        System.out.println(pass + " passed, " + fail + " failed (adb tests)");
        if (fail > 0) System.exit(1);
    }

    static byte[] hex(String h) { return Spake2.fromHex(h); }

    static String hexOf(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    // ---- SPAKE2

    private static final byte[] CN = PairingClient.CLIENT_NAME;
    private static final byte[] SN = PairingClient.SERVER_NAME;

    private static void spake() {
        section("spake2");
        check(Spake2.BASE.encode().length == 32
                && "5866666666666666666666666666666666666666666666666666666666666666".equals(hexOf(Spake2.BASE.encode())), "base point encodes to the standard value");
        check(Spake2.BASE.multiply(Spake2.L).isZero(), "the base point has order l");
        check(!Spake2.M.isZero() && !Spake2.N.isZero() && !Spake2.M.add(Spake2.N.negate()).isZero(), "M and N are real, different points");
        check(Spake2.M_HEX.equals(hexOf(Spake2.M.encode())) && Spake2.N_HEX.equals(hexOf(Spake2.N.encode())), "M and N encode back to BoringSSL's bytes");
        check(Spake2.decode(new byte[31]) == null && Spake2.decode(null) == null, "bad length is refused");
        byte[] bad = new byte[32];
        bad[0] = 2; // y = 2 is not on the curve
        check(Spake2.decode(bad) == null, "a point off the curve is refused");

        byte[] pw = "123456abcdefgh".getBytes(StandardCharsets.US_ASCII);
        byte[] r1 = hex("01080f161d242b323940474e555c636a71787f868d949ba2a9b0b7bec5ccd3dae1e8eff6fd040b121920272e353c434a51585f666d747b828990979ea5acb3ba");
        byte[] r2 = hex("fffcf9f6f3f0edeae7e4e1dedbd8d5d2cfccc9c6c3c0bdbab7b4b1aeaba8a5a29f9c999693908d8a8784817e7b7875726f6c696663605d5a5754514e4b484542");
        String aliceMsg = "7b3b6e2911564f3bf77256c6197956944ed98a2cc066a7a73596f8c1bcaeaa9f";
        String bobMsg = "f78f1972c4efeeab4e5de18e86b4a34cc2029570ae79888c4607be2d2bae749a";
        String key = "d753bfcafd181b949a50dff4a26fd05be274b6c0ff68eb193cfb1ea5f051a58ee1a7b11777553c2fe4cb5aed10d403228e4444c207df1b2b4d616b1800091424";
        Spake2 a = new Spake2(Spake2.Role.ALICE, CN, SN);
        check(aliceMsg.equals(hexOf(a.generateMessage(pw, r1))), "Alice's message matches the oracle for fixed random bytes");
        check(key.equals(hexOf(a.processMessage(hex(bobMsg)))), "Alice's key matches the oracle");
        Spake2 b = new Spake2(Spake2.Role.BOB, SN, CN);
        check(bobMsg.equals(hexOf(b.generateMessage(pw, r2))), "Bob's message matches the oracle");
        check(key.equals(hexOf(b.processMessage(hex(aliceMsg)))), "Bob's key matches the oracle");

        for (int i = 0; i < 5; i++) {
            Spake2 x = new Spake2(Spake2.Role.ALICE, CN, SN);
            Spake2 y = new Spake2(Spake2.Role.BOB, SN, CN);
            byte[] xm = x.generateMessage(pw);
            byte[] ym = y.generateMessage(pw);
            check(Arrays.equals(x.processMessage(ym), y.processMessage(xm)), "random round " + i + " gives equal keys");
        }
        Spake2 x = new Spake2(Spake2.Role.ALICE, CN, SN);
        Spake2 y = new Spake2(Spake2.Role.BOB, SN, CN);
        byte[] xm = x.generateMessage("111111".getBytes(StandardCharsets.US_ASCII));
        byte[] ym = y.generateMessage("222222".getBytes(StandardCharsets.US_ASCII));
        check(!Arrays.equals(x.processMessage(ym), y.processMessage(xm)), "a wrong password gives different keys");
        Spake2 z = new Spake2(Spake2.Role.ALICE, CN, SN);
        z.generateMessage(pw);
        check(z.processMessage(new byte[31]) == null && z.processMessage(bad) == null, "a bad peer message gives no key");
        boolean threw = false;
        try { z.generateMessage(pw); } catch (IllegalStateException e) { threw = true; }
        check(threw, "a second message is refused");
    }

    // ---- HKDF (RFC 5869 test case 3: no salt, no info)

    private static void hkdf() {
        section("hkdf");
        byte[] ikm = new byte[22];
        Arrays.fill(ikm, (byte) 0x0b);
        byte[] okm = PairingClient.hkdf(ikm, null, new byte[0], 42);
        check("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8".equals(hexOf(okm)), "RFC 5869 case 3");
        byte[] ikm1 = hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b");
        byte[] okm1 = PairingClient.hkdf(ikm1, hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42);
        check("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865".equals(hexOf(okm1)), "RFC 5869 case 1 (with salt)");
    }

    // ---- Android public key format

    private static final String AOSP_KEY = "40000000138aa211e52fdb2c49cc15605ae83a10031106286ad1624b62dbba7adb836366869b380990c2096d0f1c4e0d17f5ae5334f3632b244ecdf17946c326d001ad188090488e417978e78b1674ada583380b7fbc78ec227c08d6feef1305d880b074ac0a706d508263bf1b9a1132d0d2ecb009e3fc3db316e800d85786e6dd9c5e619b90fb954818cbed41cbcab41713bd146ddc90a39e8eaf87fb750f86b07f8534f1edd76de9e09e2c72e92883b20b5ea1744f34c7b95bc5bf29be7d802015c4124e1653ac6ea715c3690760c4d0bfbbf6bb238ebd2b1ea232c2d3d3a217b5d2c0d0aee1569ddab68ee03ef043913bcd99dcf8aeb88c3ccc2f046f3e553a8644ce907c7c8e42f7e77cacbd783db2d64cae362debfe585a6a312693e6d34982e65c18f40e5f75bac5bd86468f1c57b769b106bf2f58af85d3da65cb8f6f88fc1bbb2cfe16423ce0dffbf21ea5a888cde407ed43a4daff797c2147e81fcd1beeb118825b9d39bd0e8f9b89462ec40f5d1a2ed587223f23c065f12c35668a56642b50979539740eca5d69bbaecaafd9d205846c5aa0bb5d04067b766653fffa29ba1f8d2cde59a8759a66a88024b1a8fe7c59353066248854070f2a8ade2b74bb8df4ffd9f4ec691f8533ac7601e4e07f5e6a862f96b48354b79ca93476f47b3bedbf38b145e9e9b68b0efa754017adaab31c2aff405b107025d0d38ef80ff3025d30120d515301000100";

    private static void pubkey() throws Exception {
        section("android public key");
        byte[] aosp = hex(AOSP_KEY);
        check(aosp.length == AndroidPubkey.ENCODED_SIZE, "the AOSP test key is 524 bytes");
        BigInteger n = AndroidPubkey.modulusOf(aosp);
        RSAPublicKey pub = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, BigInteger.valueOf(65537)));
        check(Arrays.equals(aosp, AndroidPubkey.encode(pub)), "encoding the AOSP test key's modulus gives the AOSP bytes");
        byte[] line = AndroidPubkey.encodeWithName(pub, "Pixel 8");
        String text = new String(line, 0, line.length - 1, StandardCharsets.US_ASCII);
        check(line[line.length - 1] == 0, "the line ends with a NUL");
        check(text.endsWith(" Pixel 8") && Arrays.equals(java.util.Base64.getDecoder().decode(text.substring(0, text.indexOf(' '))), aosp), "base64 key, a space, the name");
        check(new String(AndroidPubkey.encodeWithName(pub, "a\u0000b"), StandardCharsets.US_ASCII).contains("a b"), "a NUL inside the name is replaced");
        boolean threw = false;
        try { AndroidPubkey.authBlock(new byte[19]); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "an AUTH token must be 20 bytes");
        byte[] blk = AndroidPubkey.authBlock(new byte[20]);
        check(blk.length == 256 && blk[0] == 0 && blk[1] == 1 && blk[2] == (byte) 0xff && blk[219] == (byte) 0xff && blk[220] == 0 && blk[221] == 0x30, "AUTH block layout");
    }

    // ---- keys and certificate

    private static AdbKeys sharedKeys;

    static synchronized AdbKeys keysForTests() throws Exception {
        if (sharedKeys == null) sharedKeys = AdbKeys.generate("Visor Link test");
        return sharedKeys;
    }

    private static void keys() throws Exception {
        section("keys and certificate");
        AdbKeys k = keysForTests();
        X509Certificate c = k.certificate;
        check(c.getVersion() == 3, "version 3");
        check(c.getSubjectX500Principal().getName().contains("CN=Visor Link test"), "subject");
        check(c.getSubjectX500Principal().equals(c.getIssuerX500Principal()), "self signed");
        check("SHA256withRSA".equalsIgnoreCase(c.getSigAlgName()), "signature algorithm");
        boolean verified = true;
        try { c.verify(k.publicKey); } catch (Exception e) { verified = false; }
        check(verified, "the signature verifies with the key");
        try { c.checkValidity(); check(true, "valid now"); } catch (Exception e) { check(false, "valid now"); }
        check(c.getSerialNumber().signum() > 0, "positive serial");
        check(k.publicKey.getModulus().bitLength() == 2048, "2048 bit key");
        AdbKeys again = AdbKeys.load(k.privateKeyBytes(), k.certificateBytes());
        check(again.publicKey.getModulus().equals(k.publicKey.getModulus()), "save and load keeps the key");
        byte[] token = new byte[20];
        for (int i = 0; i < 20; i++) token[i] = (byte) (i * 11 + 3);
        byte[] sig = again.signAuthToken(token);
        BigInteger back = new BigInteger(1, sig).modPow(k.publicKey.getPublicExponent(), k.publicKey.getModulus());
        byte[] backBytes = Spake2.toLe(back, 256);
        byte[] be = new byte[256];
        for (int i = 0; i < 256; i++) be[i] = backBytes[255 - i];
        check(Arrays.equals(be, AndroidPubkey.authBlock(token)), "an AUTH signature opens to the padded token");
        byte[] junk = new byte[10];
        boolean threw = false;
        try { AdbKeys.load(junk, junk); } catch (java.security.GeneralSecurityException e) { threw = true; }
        check(threw, "junk key bytes are refused");
    }

    // ---- messages

    private static void message() throws Exception {
        section("adb messages");
        AdbMessage m = new AdbMessage(AdbMessage.A_OPEN, 7, 0, "shell:ls\u0000".getBytes(StandardCharsets.US_ASCII));
        byte[] e = m.encode();
        check(e.length == 24 + 9, "length");
        check(e[0] == 'O' && e[1] == 'P' && e[2] == 'E' && e[3] == 'N', "command bytes spell OPEN");
        check(e[4] == 7 && e[8] == 0 && e[12] == 9, "arg0 and data length, little endian");
        check((e[20] & 0xff) == 0xb0 && (e[21] & 0xff) == 0xaf && (e[22] & 0xff) == 0xba && (e[23] & 0xff) == 0xb1, "magic is the command with every bit flipped");
        AdbMessage back = AdbMessage.read(new ByteArrayInputStream(e), 1000);
        check(back.command == AdbMessage.A_OPEN && back.arg0 == 7 && Arrays.equals(back.payload, m.payload), "round trip");
        byte[] badMagic = e.clone();
        badMagic[20] ^= 1;
        check(throwsIo(badMagic, 1000), "bad magic");
        check(throwsIo(e, 5), "payload over the limit");
        check(throwsIo(Arrays.copyOf(e, 30), 1000), "truncated payload");
        check(throwsIo(Arrays.copyOf(e, 10), 1000), "truncated header");
        byte[] unknown = new AdbMessage(0x41414141, 0, 0, null).encode();
        check(throwsIo(unknown, 1000), "unknown command");
        check("CNXN".equals(AdbMessage.name(AdbMessage.A_CNXN)) && "STLS".equals(AdbMessage.name(AdbMessage.A_STLS)), "names");
    }

    private static boolean throwsIo(byte[] data, int max) {
        try { AdbMessage.read(new ByteArrayInputStream(data), max); return false; } catch (IOException e) { return true; }
    }

    // ---- pairing against a fake TV

    /** The TV side of pairing, from the same notes. Returns the client's PeerInfo, or null when the code was wrong. */
    static byte[] fakePairingServer(InputStream rawIn, OutputStream out, String code, byte[] keyMaterial, byte[] myPeerData) throws IOException {
        byte[] codeBytes = code.getBytes(StandardCharsets.US_ASCII);
        byte[] password = new byte[codeBytes.length + keyMaterial.length];
        System.arraycopy(codeBytes, 0, password, 0, codeBytes.length);
        System.arraycopy(keyMaterial, 0, password, codeBytes.length, keyMaterial.length);
        DataInputStream in = new DataInputStream(rawIn);
        Spake2 bob = new Spake2(Spake2.Role.BOB, PairingClient.SERVER_NAME, PairingClient.CLIENT_NAME);
        PairingClient.writePacket(out, PairingClient.TYPE_SPAKE2, bob.generateMessage(password));
        PairingClient.Packet theirs = PairingClient.readPacket(in, PairingClient.TYPE_SPAKE2);
        byte[] key = bob.processMessage(theirs.payload);
        PairingClient.Seal seal = new PairingClient.Seal(key);
        PairingClient.Packet peer = PairingClient.readPacket(in, PairingClient.TYPE_PEER_INFO);
        byte[] plain = seal.decrypt(peer.payload);
        if (plain == null) return null; // adbd closes the socket
        byte[] mine = new byte[PairingClient.PEER_INFO_SIZE];
        mine[0] = 1;
        System.arraycopy(myPeerData, 0, mine, 1, myPeerData.length);
        PairingClient.writePacket(out, PairingClient.TYPE_PEER_INFO, seal.encrypt(mine));
        return plain;
    }

    private static void pairing() throws Exception {
        section("pairing against a fake TV");
        final byte[] material = new byte[64];
        for (int i = 0; i < 64; i++) material[i] = (byte) (i * 5 + 9);
        final AdbKeys keys = keysForTests();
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
                    byte[] peer = PairingClient.pair(c.getInputStream(), c.getOutputStream(), typed, material, line);
                    t.join(5000);
                    check(peer.length == PairingClient.PEER_INFO_SIZE && peer[0] == 1 && new String(peer, 1, 12, StandardCharsets.US_ASCII).equals("tv-guid-1234"), "right code: the TV's peer info comes back");
                    byte[] got = serverGot.get();
                    check(got != null && got.length == PairingClient.PEER_INFO_SIZE && got[0] == 0, "the TV got a type 0 (RSA key) peer info of 8192 bytes");
                    check(got != null && Arrays.equals(Arrays.copyOfRange(got, 1, 1 + line.length), line) && got[1 + line.length] == 0, "the TV got our key line, NUL terminated and zero padded");
                    check(serverErr.get() == null, "the fake TV saw no error");
                } else {
                    boolean threw = false;
                    String msg = "";
                    try {
                        PairingClient.pair(c.getInputStream(), c.getOutputStream(), typed, material, line);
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
        try { PairingClient.pair(new ByteArrayInputStream(new byte[0]), new ByteArrayOutputStream(), "123456", new byte[10], new byte[5]); } catch (IOException e) { threw = true; }
        check(threw, "short key material is refused");
        // a header with a huge size
        byte[] huge = {1, 0, 0x7f, 0, 0, 0};
        threw = false;
        try { PairingClient.readPacket(new DataInputStream(new ByteArrayInputStream(huge)), 0); } catch (IOException e) { threw = true; }
        check(threw, "a huge packet size is refused");
        byte[] wrongVersion = {2, 0, 0, 0, 0, 5, 1, 2, 3, 4, 5};
        threw = false;
        try { PairingClient.readPacket(new DataInputStream(new ByteArrayInputStream(wrongVersion)), 0); } catch (IOException e) { threw = true; }
        check(threw, "a wrong header version is refused");
        PairingClient.Seal s1 = new PairingClient.Seal(new byte[64]);
        PairingClient.Seal s2 = new PairingClient.Seal(new byte[64]);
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
                AdbMessage cn = AdbMessage.read(in, 1 << 20);
                if (cn.command != AdbMessage.A_CNXN) throw new IOException("expected CNXN");
                if (mode.equals("tls")) {
                    new AdbMessage(AdbMessage.A_STLS, AdbSession.STLS_VERSION, 0, null).writeTo(out);
                    AdbMessage reply = AdbMessage.read(in, 1 << 20);
                    if (reply.command != AdbMessage.A_STLS) throw new IOException("expected STLS");
                    SSLSocket t = (SSLSocket) tlsContext.getSocketFactory().createSocket(s, null, s.getPort(), true);
                    t.setUseClientMode(false);
                    t.setNeedClientAuth(true);
                    t.setEnabledProtocols(new String[] {"TLSv1.3"});
                    t.startHandshake();
                    clientChain.set((X509Certificate[]) t.getSession().getPeerCertificates());
                    if (features.equals("unknownkey")) return; // as adbd with a key it was never paired with
                    in = t.getInputStream();
                    out = t.getOutputStream();
                    new AdbMessage(AdbMessage.A_CNXN, AdbSession.VERSION, 1 << 20, ("device::ro.product.model=FakeTV;features=" + features).getBytes(StandardCharsets.US_ASCII)).writeTo(out);
                    serve(in, out);
                    return;
                }
                if (mode.equals("auth")) {
                    new AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_TOKEN, 0, token).writeTo(out);
                    AdbMessage sig = AdbMessage.read(in, 1 << 20);
                    authSignature.set(sig.payload);
                    // pretend the key is unknown: ask again, the client must send its public key
                    new AdbMessage(AdbMessage.A_AUTH, AdbMessage.AUTH_TOKEN, 0, token).writeTo(out);
                    AdbMessage key = AdbMessage.read(in, 1 << 20);
                    if (key.arg0 != AdbMessage.AUTH_RSAPUBLICKEY) throw new IOException("expected the public key");
                    authKey.set(key.payload);
                }
                new AdbMessage(AdbMessage.A_CNXN, AdbSession.VERSION, 1 << 20, ("device::ro.product.model=FakeTV;features=" + features).getBytes(StandardCharsets.US_ASCII)).writeTo(out);
                serve(in, out);
            } catch (Throwable e) {
                if (!(e instanceof IOException && String.valueOf(e.getMessage()).contains("CLOSED"))) error.set(e);
            }
        }

        private void serve(InputStream in, OutputStream out) throws IOException {
            while (true) {
                AdbMessage m;
                try { m = AdbMessage.read(in, 1 << 20); } catch (IOException e) { return; }
                if (m.command != AdbMessage.A_OPEN) continue;
                String svc = new String(m.payload, 0, m.payload.length - 1, StandardCharsets.UTF_8);
                seenService.set(svc);
                int local = m.arg0;
                int remote = 77;
                if (svc.startsWith("refuse:")) {
                    new AdbMessage(AdbMessage.A_CLSE, 0, local, null).writeTo(out);
                    continue;
                }
                new AdbMessage(AdbMessage.A_OKAY, remote, local, null).writeTo(out);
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
                    new AdbMessage(AdbMessage.A_CLSE, remote, local, null).writeTo(out);
                    continue;
                } else if (svc.equals("shell:hang")) {
                    try { Thread.sleep(3000); } catch (InterruptedException e) { return; }
                } else if (svc.startsWith("exec:cmd package install -r -S ") || svc.startsWith("exec:pm install -r -S ")) {
                    long size = Long.parseLong(svc.substring(svc.lastIndexOf(' ') + 1));
                    ByteArrayOutputStream got = new ByteArrayOutputStream();
                    while (got.size() < size) {
                        AdbMessage w = AdbMessage.read(in, 1 << 20);
                        if (w.command != AdbMessage.A_WRTE) continue;
                        got.write(w.payload);
                        new AdbMessage(AdbMessage.A_OKAY, remote, local, null).writeTo(out);
                    }
                    installed.set(got.toByteArray());
                    write(out, remote, local, "Success\r\n".getBytes(StandardCharsets.US_ASCII), in);
                }
                new AdbMessage(AdbMessage.A_CLSE, remote, local, null).writeTo(out);
            }
        }

        /** Sends one WRTE and waits for the client's OKAY, as adbd does. */
        private boolean write(OutputStream out, int remote, int local, byte[] data, InputStream in) throws IOException {
            new AdbMessage(AdbMessage.A_WRTE, remote, local, data).writeTo(out);
            while (true) {
                AdbMessage m = AdbMessage.read(in, 1 << 20);
                if (m.command == AdbMessage.A_OKAY) return true;
                if (m.command == AdbMessage.A_CLSE) return false;
            }
        }
    }

    private static final class Collect implements AdbSession.Sink {
        final ByteArrayOutputStream buf = new ByteArrayOutputStream();
        @Override public void onData(byte[] b, int off, int len) { buf.write(b, off, len); }
        String text() { return new String(buf.toByteArray(), StandardCharsets.UTF_8); }
    }

    private static void session() throws Exception {
        final AdbKeys keys = keysForTests();

        section("session: plain adb over TCP");
        FakeAdbd d = new FakeAdbd("plain", "shell_v2,cmd,stat_v2", null);
        Thread t = new Thread(d);
        t.start();
        AdbSession s = AdbSession.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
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
        s = AdbSession.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
        s.install(new ByteArrayInputStream(new byte[100]), 100, new Collect(), 5000);
        check("exec:pm install -r -S 100".equals(d.seenService.get()), "pm install when the cmd feature is missing");
        s.close();
        t.join(3000);

        section("session: stop and timeout");
        d = new FakeAdbd("plain", "cmd", null);
        t = new Thread(d);
        t.start();
        final AdbSession hung = AdbSession.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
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
        final AdbSession stop = AdbSession.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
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
        final AdbSession keep = AdbSession.open(new Socket("127.0.0.1", d.port()), keys, "Pixel", null);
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
        s = AdbSession.open(new Socket("127.0.0.1", d.port()), keys, "Pixel 8", null);
        c = new Collect();
        s.shell("echo ok", c, 5000);
        check("ok\r\n".equals(c.text()), "connected after AUTH");
        byte[] sig = d.authSignature.get();
        BigInteger opened = new BigInteger(1, sig).modPow(keys.publicKey.getPublicExponent(), keys.publicKey.getModulus());
        byte[] ob = opened.toByteArray();
        byte[] block = new byte[256];
        System.arraycopy(ob, Math.max(0, ob.length - 256), block, 256 - Math.min(256, ob.length), Math.min(256, ob.length));
        check(Arrays.equals(block, AndroidPubkey.authBlock(d.token)), "the first AUTH answer is a valid signature of the token");
        byte[] pk = d.authKey.get();
        check(pk != null && Arrays.equals(pk, keys.publicKeyForAdb("Pixel 8")), "the second AUTH answer is the public key with our name");
        s.close();
        t.join(3000);
        threw = false;
        try { AdbSession.open(new Socket("127.0.0.1", startSilent()), keys, "x", null); } catch (IOException e) { threw = true; }
        check(threw, "a daemon that sends junk is an IOException");

        section("session: TLS upgrade (Wireless debugging)");
        AdbKeys serverKeys = AdbKeys.generate("fake tv");
        SSLContext serverCtx = serverContext(serverKeys);
        d = new FakeAdbd("tls", "shell_v2,cmd", serverCtx);
        t = new Thread(d);
        t.start();
        final SSLContext clientCtx = AdbTlsContext.create(keys);
        final Socket plain = new Socket("127.0.0.1", d.port());
        final int port = d.port();
        s = AdbSession.open(plain, keys, "Pixel", new AdbSession.TlsUpgrade() {
            @Override public Socket upgrade(Socket p) throws IOException { return AdbTlsContext.wrap(clientCtx, p, "127.0.0.1", port); }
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
        try { AdbSession.open(new Socket("127.0.0.1", d2.port()), keys, "x", null); } catch (IOException e) { threw = true; }
        check(threw, "STLS without a TLS setup is an IOException");
        t2.join(3000);
        FakeAdbd d3 = new FakeAdbd("tls", "unknownkey", serverCtx);
        Thread t3 = new Thread(d3);
        t3.start();
        final int port3 = d3.port();
        boolean refused = false;
        try {
            AdbSession.open(new Socket("127.0.0.1", port3), keys, "x", new AdbSession.TlsUpgrade() {
                @Override public Socket upgrade(Socket p) throws IOException { return AdbTlsContext.wrap(clientCtx, p, "127.0.0.1", port3); }
            });
        } catch (javax.net.ssl.SSLException e) {
            refused = true;
        }
        check(refused, "a TV that closes after TLS refused the key");
        t3.join(3000);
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

    private static SSLContext serverContext(AdbKeys k) throws Exception {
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
