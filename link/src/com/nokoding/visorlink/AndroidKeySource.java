package com.nokoding.visorlink;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Key;
import java.security.KeyStore;

import javax.crypto.KeyGenerator;

/** An AES 256 key for one saved token (Voice Monkey), held by the Android Keystore. The app can use it but never read it out. */
final class AndroidKeySource implements AesGcmBox.KeySource {
    private static final String PROVIDER = "AndroidKeyStore";
    private final String alias;


    AndroidKeySource(String alias) { this.alias = alias; }

    @Override
    public Key get(boolean create) throws GeneralSecurityException {
        try {
            KeyStore ks = KeyStore.getInstance(PROVIDER);
            ks.load(null);
            Key k = ks.getKey(alias, null);
            if (k != null || !create) return k;
            KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER);
            g.init(new KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            return g.generateKey();
        } catch (IOException e) {
            throw new GeneralSecurityException("keystore not readable");
        }
    }

    @Override
    public void delete() {
        try {
            KeyStore ks = KeyStore.getInstance(PROVIDER);
            ks.load(null);
            if (ks.containsAlias(alias)) ks.deleteEntry(alias);
        } catch (IOException | GeneralSecurityException | RuntimeException ignored) {
            // nothing left to delete
        }
    }
}
