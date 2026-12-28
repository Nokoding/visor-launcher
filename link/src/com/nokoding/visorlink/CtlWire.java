package com.nokoding.visorlink;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * 1.12 mouse and keyboard: the frames of the connection (docs/specs/mouse-keyboard.md, Deck's VmkWire is the other side). Pure
 * Java. A frame is two bytes of length, then AES-256-GCM of one message with its tag. The nonce is the direction and a counter
 * from 0.
 */
final class CtlWire {
    private CtlWire() {}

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
            c.init(mode, key, new GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(direction).putLong(counter).array()));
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

        /** The next message, or null at a clean end of the stream. Throws on a frame that does not open. */
        byte[] read(DataInputStream in) throws GeneralSecurityException, IOException {
            int hi = in.read();
            if (hi < 0) return null;
            int len = (hi << 8) | in.readUnsignedByte();
            if (len < MIN || len > MAX) throw new EOFException("bad frame length");
            byte[] sealed = new byte[len];
            in.readFully(sealed);
            return crypt(Cipher.DECRYPT_MODE, sealed);
        }
    }

    /** Lower case or upper case hex of exactly n bytes, or null. */
    static byte[] unhex(String s, int n) {
        if (s == null || s.length() != n * 2) return null;
        byte[] o = new byte[n];
        for (int i = 0; i < n; i++) {
            int a = Character.digit(s.charAt(2 * i), 16), b = Character.digit(s.charAt(2 * i + 1), 16);
            if (a < 0 || b < 0) return null;
            o[i] = (byte) (a * 16 + b);
        }
        return o;
    }
}
