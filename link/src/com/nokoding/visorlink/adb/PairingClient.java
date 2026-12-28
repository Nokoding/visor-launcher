package com.nokoding.visorlink.adb;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The client side of Android Wireless debugging pairing, after the TLS 1.3 connection to the pairing port is up.
 * It follows AOSP adb pairing_connection.cpp and pairing_auth (checked against the AOSP source text, not run
 * against a TV):
 * 1. password = the 6 digit code bytes + 64 bytes exported from the TLS session (label "adb-label" plus a NUL)
 * 2. both sides send a SPAKE2 message (type 0), the client is Alice
 * 3. key = HKDF-SHA256(spake key, no salt, info "adb pairing_auth aes-128-gcm key") 16 bytes
 * 4. both sides send a PeerInfo (type 1): 8192 bytes, a type byte (0 is an RSA key) then the data, sealed with
 *    AES-128-GCM, the nonce is a little endian counter in 12 bytes starting at 0
 * Each packet has a 6 byte header: version 1, type, payload length as 4 bytes big endian.
 * The TLS socket and the exported bytes come from the caller, so this class runs on a plain JVM in tests.
 */
public final class PairingClient {
    public static final String EXPORT_LABEL = "adb-label\u0000";
    public static final int EXPORT_SIZE = 64;
    static final int VERSION = 1;
    static final int TYPE_SPAKE2 = 0;
    static final int TYPE_PEER_INFO = 1;
    static final int PEER_INFO_SIZE = 1 << 13;
    static final int MAX_PAYLOAD = 2 * PEER_INFO_SIZE;
    static final byte PEER_RSA_KEY = 0;
    static final byte[] CLIENT_NAME = "adb pair client\u0000".getBytes(StandardCharsets.US_ASCII);
    static final byte[] SERVER_NAME = "adb pair server\u0000".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] HKDF_INFO = "adb pairing_auth aes-128-gcm key".getBytes(StandardCharsets.US_ASCII);

    /** Pairing did not finish. The message is plain words for the screen and never holds the code. */
    public static final class PairingException extends IOException {
        private static final long serialVersionUID = 1L;
        public PairingException(String m) { super(m); }
    }

    private PairingClient() {}

    /**
     * Runs the exchange. code is the six digit code as typed. keyMaterial is the 64 exported bytes.
     * publicKeyLine is what {@link AndroidPubkey#encodeWithName} makes. Returns the TV's PeerInfo data (its
     * type byte first), which the caller may ignore. Throws PairingException on a wrong code or a bad packet.
     */
    public static byte[] pair(InputStream rawIn, OutputStream out, String code, byte[] keyMaterial, byte[] publicKeyLine) throws IOException {
        if (keyMaterial == null || keyMaterial.length != EXPORT_SIZE) throw new PairingException("NO TLS KEY MATERIAL");
        if (publicKeyLine.length > PEER_INFO_SIZE - 1) throw new PairingException("KEY TOO LONG");
        byte[] codeBytes = code.getBytes(StandardCharsets.US_ASCII);
        byte[] password = new byte[codeBytes.length + keyMaterial.length];
        System.arraycopy(codeBytes, 0, password, 0, codeBytes.length);
        System.arraycopy(keyMaterial, 0, password, codeBytes.length, keyMaterial.length);
        Spake2 spake = new Spake2(Spake2.Role.ALICE, CLIENT_NAME, SERVER_NAME);
        try {
            DataInputStream in = new DataInputStream(rawIn);
            writePacket(out, TYPE_SPAKE2, spake.generateMessage(password));
            Packet theirs = readPacket(in, TYPE_SPAKE2);
            byte[] key = spake.processMessage(theirs.payload);
            if (key == null) throw new PairingException("THE TV SENT A BAD MESSAGE");
            Seal seal = new Seal(key);
            byte[] info = new byte[PEER_INFO_SIZE];
            info[0] = PEER_RSA_KEY;
            System.arraycopy(publicKeyLine, 0, info, 1, publicKeyLine.length);
            writePacket(out, TYPE_PEER_INFO, seal.encrypt(info));
            Packet peer = readPacket(in, TYPE_PEER_INFO);
            byte[] plain = seal.decrypt(peer.payload);
            if (plain == null) throw new PairingException("WRONG CODE");
            if (plain.length != PEER_INFO_SIZE) throw new PairingException("THE TV SENT A BAD PEER INFO");
            return plain;
        } catch (java.io.EOFException e) {
            // adbd closes the pairing socket without a message when the code is wrong
            throw new PairingException("WRONG CODE, OR THE TV CLOSED THE CONNECTION");
        } finally {
            spake.destroy();
            Arrays.fill(password, (byte) 0);
        }
    }

    static final class Packet {
        final int type;
        final byte[] payload;
        Packet(int type, byte[] payload) { this.type = type; this.payload = payload; }
    }

    static void writePacket(OutputStream out, int type, byte[] payload) throws IOException {
        ByteBuffer h = ByteBuffer.allocate(6);
        h.put((byte) VERSION).put((byte) type).putInt(payload.length);
        out.write(h.array());
        out.write(payload);
        out.flush();
    }

    static Packet readPacket(DataInputStream in, int expectType) throws IOException {
        byte[] h = new byte[6];
        in.readFully(h);
        ByteBuffer b = ByteBuffer.wrap(h);
        int version = b.get();
        int type = b.get();
        int size = b.getInt();
        if (version != VERSION) throw new PairingException("THE TV SPEAKS PAIRING VERSION " + version);
        if (type != expectType) throw new PairingException("UNEXPECTED PACKET TYPE " + type);
        if (size <= 0 || size > MAX_PAYLOAD) throw new PairingException("BAD PACKET SIZE");
        byte[] payload = new byte[size];
        in.readFully(payload);
        return new Packet(type, payload);
    }

    /** HKDF-SHA256 with an empty salt (RFC 5869). */
    static byte[] hkdf(byte[] ikm, byte[] salt, byte[] info, int length) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            byte[] s = salt == null || salt.length == 0 ? new byte[32] : salt;
            mac.init(new SecretKeySpec(s, "HmacSHA256"));
            byte[] prk = mac.doFinal(ikm);
            mac.init(new SecretKeySpec(prk, "HmacSHA256"));
            byte[] out = new byte[length];
            byte[] t = new byte[0];
            int pos = 0;
            for (int i = 1; pos < length; i++) {
                mac.update(t);
                mac.update(info);
                mac.update((byte) i);
                t = mac.doFinal();
                int n = Math.min(t.length, length - pos);
                System.arraycopy(t, 0, out, pos, n);
                pos += n;
            }
            return out;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** AES-128-GCM with a counter nonce, one counter per direction. Also used by the test server. */
    static final class Seal {
        private final SecretKeySpec key;
        private long encCounter;
        private long decCounter;

        Seal(byte[] spakeKey) {
            key = new SecretKeySpec(hkdf(spakeKey, null, HKDF_INFO, 16), "AES");
        }

        private static byte[] nonce(long counter) {
            byte[] n = new byte[12];
            for (int i = 0; i < 8; i++) n[i] = (byte) (counter >>> (8 * i));
            return n;
        }

        byte[] encrypt(byte[] plain) throws IOException {
            try {
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, nonce(encCounter++)));
                return c.doFinal(plain);
            } catch (GeneralSecurityException e) {
                throw new PairingException("COULD NOT ENCRYPT");
            }
        }

        /** Null when the tag does not match, which is what a wrong code gives. */
        byte[] decrypt(byte[] sealed) {
            try {
                Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
                c.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, nonce(decCounter++)));
                return c.doFinal(sealed);
            } catch (GeneralSecurityException e) {
                return null;
            }
        }
    }
}
