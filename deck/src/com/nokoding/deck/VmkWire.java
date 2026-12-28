package com.nokoding.deck;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 2.62 mouse and keyboard: the frames of the connection (docs/specs/mouse-keyboard.md). Pure Java. A frame is two bytes of
 * length, then AES-256-GCM of one message with its tag. The nonce is the direction and a counter from 0.
 */
final class VmkWire {
    private VmkWire() {}

    static final int TO_TV = 0, TO_PHONE = 1;
    static final int MIN = 17, MAX = 1040, PLAIN_MAX = MAX - 16;
    static final String LABEL = "deck-control-v1";

    /** key = HMAC-SHA256(the 64 characters of the token, LABEL + salt + session). */
    static byte[] key(String token, byte[] salt, byte[] session) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(token.getBytes(StandardCharsets.US_ASCII), "HmacSHA256"));
        m.update(LABEL.getBytes(StandardCharsets.US_ASCII));
        m.update(salt);
        m.update(session);
        return m.doFinal();
    }

    static byte[] nonce(int direction, long counter) {
        return ByteBuffer.allocate(12).putInt(direction).putLong(counter).array();
    }

    /** One direction of one connection: it counts its own frames. Not thread safe. */
    static final class Side {
        private final SecretKeySpec key;
        private final int direction;
        private long counter;

        Side(byte[] key, int direction) {
            this.key = new SecretKeySpec(key, "AES");
            this.direction = direction;
        }

        private byte[] crypt(int mode, byte[] in) throws GeneralSecurityException {
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(mode, key, new GCMParameterSpec(128, nonce(direction, counter)));
            byte[] out = c.doFinal(in);
            counter++;
            return out;
        }

        /** The whole frame, length included. */
        byte[] seal(byte[] plain) throws GeneralSecurityException {
            if (plain.length < 1 || plain.length > PLAIN_MAX) throw new GeneralSecurityException("bad length");
            byte[] sealed = crypt(Cipher.ENCRYPT_MODE, plain);
            byte[] out = new byte[2 + sealed.length];
            out[0] = (byte) (sealed.length >> 8);
            out[1] = (byte) sealed.length;
            System.arraycopy(sealed, 0, out, 2, sealed.length);
            return out;
        }

        /** The message inside what followed the length. Throws when it does not open. */
        byte[] open(byte[] sealed) throws GeneralSecurityException { return crypt(Cipher.DECRYPT_MODE, sealed); }

        void write(OutputStream out, byte[] plain) throws GeneralSecurityException, IOException {
            out.write(seal(plain));
            out.flush();
        }

        /** The next message, or null at a clean end of the stream. */
        byte[] read(DataInputStream in) throws GeneralSecurityException, IOException {
            int hi = in.read();
            if (hi < 0) return null;
            int len = (hi << 8) | in.readUnsignedByte();
            if (len < MIN || len > MAX) throw new EOFException("bad frame length");
            byte[] sealed = new byte[len];
            in.readFully(sealed);
            return open(sealed);
        }
    }

    static String hex(byte[] b) {
        StringBuilder o = new StringBuilder(b.length * 2);
        for (byte x : b) o.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return o.toString();
    }
}
