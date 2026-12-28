package com.nokoding.visorlink;

import java.security.GeneralSecurityException;

/**
 * Seals and opens bytes with a key the app cannot read out. On the phone this is AES GCM with a key held by the Android Keystore
 * (AesGcmBox with AndroidKeySource). The tests use a fake. Pure Java interface.
 */
interface KeyBox {
    /** Encrypts. The result carries everything needed to open it again (version, IV, tag). */
    byte[] seal(byte[] plain) throws GeneralSecurityException;

    /** Decrypts what seal made. Throws when the data was changed or the key is gone. */
    byte[] open(byte[] sealed) throws GeneralSecurityException;

    /** Deletes the key, so nothing sealed before can be opened any more. */
    void destroy();
}
