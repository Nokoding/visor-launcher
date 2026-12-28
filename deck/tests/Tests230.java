package com.nokoding.deck;

import static com.nokoding.deck.LogicTests.check;
import static com.nokoding.deck.LogicTests.section;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;

/**
 * 2.30 the adb client ported from the phone app (Visor Link, package com.nokoding.visorlink.adb) into Deck's AdbC
 * classes. These are the phone app's own tests, moved over with the new names: SPAKE2 against the vectors of the
 * BoringSSL algorithm, HKDF against RFC 5869, the Android public key format against the AOSP test key, the key and
 * certificate, and the packet format. The fake TVs in Tests230A are written from the same protocol notes as the
 * client, so they prove the client is self consistent and follows those notes. They do NOT prove it works against a
 * real adbd.
 */
final class Tests230 {
    private Tests230() {}

    static void run() {
        try {
            spake();
            hkdf();
            pubkey();
            keys();
            message();
            Tests230A.run();
            Tests230B.run();
            Tests230C.run();
            Tests230D.run();
        } catch (Exception e) {
            LogicTests.fail++;
            System.out.println("  FAIL: Tests230 threw " + e);
            e.printStackTrace();
        }
    }

    static byte[] hex(String h) { return AdbCSpake.fromHex(h); }

    static String hexOf(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }

    // ---- SPAKE2

    private static final byte[] CN = AdbCPair.CLIENT_NAME;
    private static final byte[] SN = AdbCPair.SERVER_NAME;

    static void spake() {
        section("spake2");
        check(AdbCSpake.BASE.encode().length == 32
                && "5866666666666666666666666666666666666666666666666666666666666666".equals(hexOf(AdbCSpake.BASE.encode())), "base point encodes to the standard value");
        check(AdbCSpake.BASE.multiply(AdbCSpake.L).isZero(), "the base point has order l");
        check(!AdbCSpake.M.isZero() && !AdbCSpake.N.isZero() && !AdbCSpake.M.add(AdbCSpake.N.negate()).isZero(), "M and N are real, different points");
        check(AdbCSpake.M_HEX.equals(hexOf(AdbCSpake.M.encode())) && AdbCSpake.N_HEX.equals(hexOf(AdbCSpake.N.encode())), "M and N encode back to BoringSSL's bytes");
        check(AdbCSpake.decode(new byte[31]) == null && AdbCSpake.decode(null) == null, "bad length is refused");
        byte[] bad = new byte[32];
        bad[0] = 2; // y = 2 is not on the curve
        check(AdbCSpake.decode(bad) == null, "a point off the curve is refused");

        byte[] pw = "123456abcdefgh".getBytes(StandardCharsets.US_ASCII);
        byte[] r1 = hex("01080f161d242b323940474e555c636a71787f868d949ba2a9b0b7bec5ccd3dae1e8eff6fd040b121920272e353c434a51585f666d747b828990979ea5acb3ba");
        byte[] r2 = hex("fffcf9f6f3f0edeae7e4e1dedbd8d5d2cfccc9c6c3c0bdbab7b4b1aeaba8a5a29f9c999693908d8a8784817e7b7875726f6c696663605d5a5754514e4b484542");
        String aliceMsg = "7b3b6e2911564f3bf77256c6197956944ed98a2cc066a7a73596f8c1bcaeaa9f";
        String bobMsg = "f78f1972c4efeeab4e5de18e86b4a34cc2029570ae79888c4607be2d2bae749a";
        String key = "d753bfcafd181b949a50dff4a26fd05be274b6c0ff68eb193cfb1ea5f051a58ee1a7b11777553c2fe4cb5aed10d403228e4444c207df1b2b4d616b1800091424";
        AdbCSpake a = new AdbCSpake(AdbCSpake.Role.ALICE, CN, SN);
        check(aliceMsg.equals(hexOf(a.generateMessage(pw, r1))), "Alice's message matches the oracle for fixed random bytes");
        check(key.equals(hexOf(a.processMessage(hex(bobMsg)))), "Alice's key matches the oracle");
        AdbCSpake b = new AdbCSpake(AdbCSpake.Role.BOB, SN, CN);
        check(bobMsg.equals(hexOf(b.generateMessage(pw, r2))), "Bob's message matches the oracle");
        check(key.equals(hexOf(b.processMessage(hex(aliceMsg)))), "Bob's key matches the oracle");

        for (int i = 0; i < 5; i++) {
            AdbCSpake x = new AdbCSpake(AdbCSpake.Role.ALICE, CN, SN);
            AdbCSpake y = new AdbCSpake(AdbCSpake.Role.BOB, SN, CN);
            byte[] xm = x.generateMessage(pw);
            byte[] ym = y.generateMessage(pw);
            check(Arrays.equals(x.processMessage(ym), y.processMessage(xm)), "random round " + i + " gives equal keys");
        }
        AdbCSpake x = new AdbCSpake(AdbCSpake.Role.ALICE, CN, SN);
        AdbCSpake y = new AdbCSpake(AdbCSpake.Role.BOB, SN, CN);
        byte[] xm = x.generateMessage("111111".getBytes(StandardCharsets.US_ASCII));
        byte[] ym = y.generateMessage("222222".getBytes(StandardCharsets.US_ASCII));
        check(!Arrays.equals(x.processMessage(ym), y.processMessage(xm)), "a wrong password gives different keys");
        AdbCSpake z = new AdbCSpake(AdbCSpake.Role.ALICE, CN, SN);
        z.generateMessage(pw);
        check(z.processMessage(new byte[31]) == null && z.processMessage(bad) == null, "a bad peer message gives no key");
        boolean threw = false;
        try { z.generateMessage(pw); } catch (IllegalStateException e) { threw = true; }
        check(threw, "a second message is refused");
    }

    // ---- HKDF (RFC 5869 test case 3: no salt, no info)

    static void hkdf() {
        section("hkdf");
        byte[] ikm = new byte[22];
        Arrays.fill(ikm, (byte) 0x0b);
        byte[] okm = AdbCPair.hkdf(ikm, null, new byte[0], 42);
        check("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8".equals(hexOf(okm)), "RFC 5869 case 3");
        byte[] ikm1 = hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b");
        byte[] okm1 = AdbCPair.hkdf(ikm1, hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42);
        check("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865".equals(hexOf(okm1)), "RFC 5869 case 1 (with salt)");
    }

    // ---- Android public key format

    private static final String AOSP_KEY = "40000000138aa211e52fdb2c49cc15605ae83a10031106286ad1624b62dbba7adb836366869b380990c2096d0f1c4e0d17f5ae5334f3632b244ecdf17946c326d001ad188090488e417978e78b1674ada583380b7fbc78ec227c08d6feef1305d880b074ac0a706d508263bf1b9a1132d0d2ecb009e3fc3db316e800d85786e6dd9c5e619b90fb954818cbed41cbcab41713bd146ddc90a39e8eaf87fb750f86b07f8534f1edd76de9e09e2c72e92883b20b5ea1744f34c7b95bc5bf29be7d802015c4124e1653ac6ea715c3690760c4d0bfbbf6bb238ebd2b1ea232c2d3d3a217b5d2c0d0aee1569ddab68ee03ef043913bcd99dcf8aeb88c3ccc2f046f3e553a8644ce907c7c8e42f7e77cacbd783db2d64cae362debfe585a6a312693e6d34982e65c18f40e5f75bac5bd86468f1c57b769b106bf2f58af85d3da65cb8f6f88fc1bbb2cfe16423ce0dffbf21ea5a888cde407ed43a4daff797c2147e81fcd1beeb118825b9d39bd0e8f9b89462ec40f5d1a2ed587223f23c065f12c35668a56642b50979539740eca5d69bbaecaafd9d205846c5aa0bb5d04067b766653fffa29ba1f8d2cde59a8759a66a88024b1a8fe7c59353066248854070f2a8ade2b74bb8df4ffd9f4ec691f8533ac7601e4e07f5e6a862f96b48354b79ca93476f47b3bedbf38b145e9e9b68b0efa754017adaab31c2aff405b107025d0d38ef80ff3025d30120d515301000100";

    static void pubkey() throws Exception {
        section("android public key");
        byte[] aosp = hex(AOSP_KEY);
        check(aosp.length == AdbCPubkey.ENCODED_SIZE, "the AOSP test key is 524 bytes");
        BigInteger n = AdbCPubkey.modulusOf(aosp);
        RSAPublicKey pub = (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(n, BigInteger.valueOf(65537)));
        check(Arrays.equals(aosp, AdbCPubkey.encode(pub)), "encoding the AOSP test key's modulus gives the AOSP bytes");
        byte[] line = AdbCPubkey.encodeWithName(pub, "Pixel 8");
        String text = new String(line, 0, line.length - 1, StandardCharsets.US_ASCII);
        check(line[line.length - 1] == 0, "the line ends with a NUL");
        check(text.endsWith(" Pixel 8") && Arrays.equals(java.util.Base64.getDecoder().decode(text.substring(0, text.indexOf(' '))), aosp), "base64 key, a space, the name");
        check(new String(AdbCPubkey.encodeWithName(pub, "a\u0000b"), StandardCharsets.US_ASCII).contains("a b"), "a NUL inside the name is replaced");
        boolean threw = false;
        try { AdbCPubkey.authBlock(new byte[19]); } catch (IllegalArgumentException e) { threw = true; }
        check(threw, "an AUTH token must be 20 bytes");
        byte[] blk = AdbCPubkey.authBlock(new byte[20]);
        check(blk.length == 256 && blk[0] == 0 && blk[1] == 1 && blk[2] == (byte) 0xff && blk[219] == (byte) 0xff && blk[220] == 0 && blk[221] == 0x30, "AUTH block layout");
    }

    // ---- keys and certificate

    private static AdbCKeys sharedKeys;

    static synchronized AdbCKeys keysForTests() throws Exception {
        if (sharedKeys == null) sharedKeys = AdbCKeys.generate("Visor test");
        return sharedKeys;
    }

    static void keys() throws Exception {
        section("keys and certificate");
        AdbCKeys k = keysForTests();
        X509Certificate c = k.certificate;
        check(c.getVersion() == 3, "version 3");
        check(c.getSubjectX500Principal().getName().contains("CN=Visor test"), "subject");
        check(c.getSubjectX500Principal().equals(c.getIssuerX500Principal()), "self signed");
        check("SHA256withRSA".equalsIgnoreCase(c.getSigAlgName()), "signature algorithm");
        boolean verified = true;
        try { c.verify(k.publicKey); } catch (Exception e) { verified = false; }
        check(verified, "the signature verifies with the key");
        try { c.checkValidity(); check(true, "valid now"); } catch (Exception e) { check(false, "valid now"); }
        check(c.getSerialNumber().signum() > 0, "positive serial");
        check(k.publicKey.getModulus().bitLength() == 2048, "2048 bit key");
        AdbCKeys again = AdbCKeys.load(k.privateKeyBytes(), k.certificateBytes());
        check(again.publicKey.getModulus().equals(k.publicKey.getModulus()), "save and load keeps the key");
        byte[] token = new byte[20];
        for (int i = 0; i < 20; i++) token[i] = (byte) (i * 11 + 3);
        byte[] sig = again.signAuthToken(token);
        BigInteger back = new BigInteger(1, sig).modPow(k.publicKey.getPublicExponent(), k.publicKey.getModulus());
        byte[] backBytes = AdbCSpake.toLe(back, 256);
        byte[] be = new byte[256];
        for (int i = 0; i < 256; i++) be[i] = backBytes[255 - i];
        check(Arrays.equals(be, AdbCPubkey.authBlock(token)), "an AUTH signature opens to the padded token");
        byte[] junk = new byte[10];
        boolean threw = false;
        try { AdbCKeys.load(junk, junk); } catch (java.security.GeneralSecurityException e) { threw = true; }
        check(threw, "junk key bytes are refused");
    }

    // ---- messages

    static void message() throws Exception {
        section("adb messages");
        AdbCMsg m = new AdbCMsg(AdbCMsg.A_OPEN, 7, 0, "shell:ls\u0000".getBytes(StandardCharsets.US_ASCII));
        byte[] e = m.encode();
        check(e.length == 24 + 9, "length");
        check(e[0] == 'O' && e[1] == 'P' && e[2] == 'E' && e[3] == 'N', "command bytes spell OPEN");
        check(e[4] == 7 && e[8] == 0 && e[12] == 9, "arg0 and data length, little endian");
        check((e[20] & 0xff) == 0xb0 && (e[21] & 0xff) == 0xaf && (e[22] & 0xff) == 0xba && (e[23] & 0xff) == 0xb1, "magic is the command with every bit flipped");
        AdbCMsg back = AdbCMsg.read(new ByteArrayInputStream(e), 1000);
        check(back.command == AdbCMsg.A_OPEN && back.arg0 == 7 && Arrays.equals(back.payload, m.payload), "round trip");
        byte[] badMagic = e.clone();
        badMagic[20] ^= 1;
        check(throwsIo(badMagic, 1000), "bad magic");
        check(throwsIo(e, 5), "payload over the limit");
        check(throwsIo(Arrays.copyOf(e, 30), 1000), "truncated payload");
        check(throwsIo(Arrays.copyOf(e, 10), 1000), "truncated header");
        byte[] unknown = new AdbCMsg(0x41414141, 0, 0, null).encode();
        check(throwsIo(unknown, 1000), "unknown command");
        check("CNXN".equals(AdbCMsg.name(AdbCMsg.A_CNXN)) && "STLS".equals(AdbCMsg.name(AdbCMsg.A_STLS)), "names");
    }

    private static boolean throwsIo(byte[] data, int max) {
        try { AdbCMsg.read(new ByteArrayInputStream(data), max); return false; } catch (IOException e) { return true; }
    }

}
