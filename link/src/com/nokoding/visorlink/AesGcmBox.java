package com.nokoding.visorlink;

import java.security.GeneralSecurityException;
import java.security.Key;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;

/**
 * AES/GCM/NoPadding over a key from a KeySource. The sealed form is: one version byte (1), the IV length, the IV, then the
 * ciphertext with its 128 bit tag. The IV is made by the cipher on encrypt (the Android Keystore insists on that), a fixed
 * label is bound in as associated data, so a blob made for something else does not open. Only javax.crypto, so the JVM tests
 * run it with a software key.
 */
final class AesGcmBox implements KeyBox {
    /** Where the key lives. The phone's version asks the Android Keystore. */
    interface KeySource {
        /** The key, made first if create is true and there is none. Null when there is none and create is false. */
        Key get(boolean create) throws GeneralSecurityException;

        void delete();
    }

    static final int VERSION = 1, TAG_BITS = 128, MAX_IV = 32;
    private static final String CIPHER = "AES/GCM/NoPadding";

    private final KeySource keys;
    private final byte[] label;

    AesGcmBox(KeySource keys, String label) {
        this.keys = keys;
        this.label = label.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Override
    public byte[] seal(byte[] plain) throws GeneralSecurityException {
        Key k = keys.get(true);
        if (k == null) throw new GeneralSecurityException("no key");
        Cipher c = Cipher.getInstance(CIPHER);
        c.init(Cipher.ENCRYPT_MODE, k);
        c.updateAAD(label);
        byte[] iv = c.getIV();
        if (iv == null || iv.length == 0 || iv.length > MAX_IV) throw new GeneralSecurityException("bad iv");
        byte[] ct = c.doFinal(plain);
        byte[] out = new byte[2 + iv.length + ct.length];
        out[0] = VERSION;
        out[1] = (byte) iv.length;
        System.arraycopy(iv, 0, out, 2, iv.length);
        System.arraycopy(ct, 0, out, 2 + iv.length, ct.length);
        return out;
    }

    @Override
    public byte[] open(byte[] sealed) throws GeneralSecurityException {
        if (sealed == null || sealed.length < 2 + 12 + TAG_BITS / 8 || sealed[0] != VERSION) throw new GeneralSecurityException("bad blob");
        int ivLen = sealed[1] & 255;
        if (ivLen == 0 || ivLen > MAX_IV || sealed.length < 2 + ivLen + TAG_BITS / 8) throw new GeneralSecurityException("bad blob");
        Key k = keys.get(false);
        if (k == null) throw new GeneralSecurityException("key is gone");
        Cipher c = Cipher.getInstance(CIPHER);
        c.init(Cipher.DECRYPT_MODE, k, new GCMParameterSpec(TAG_BITS, sealed, 2, ivLen));
        c.updateAAD(label);
        return c.doFinal(sealed, 2 + ivLen, sealed.length - 2 - ivLen);
    }

    @Override
    public void destroy() {
        keys.delete();
    }
}
