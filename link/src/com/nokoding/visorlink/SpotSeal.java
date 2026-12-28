package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;
import javax.crypto.spec.SecretKeySpec;

/**
 * 1.8 Spotify: locks the sign in to the key Deck made, so it never crosses the network readable (Deck's SpotHand opens
 * it). A one time AES-256-GCM key holds the sign in and RSA OAEP holds that key. Pure Java.
 */
final class SpotSeal {
    private SpotSeal() {}

    /** The check code of Deck's key, the same as the TV shows. */
    static String code(byte[] publicKey) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(publicKey);
            return String.format(java.util.Locale.ROOT, "%02X%02X %02X%02X %02X%02X", d[0], d[1], d[2], d[3], d[4], d[5]);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The body of POST /spotify/token. */
    static String seal(byte[] publicKey, String id, String clientId, String refresh, SecureRandom random)
            throws GeneralSecurityException, JSONException {
        PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(publicKey));
        byte[] aes = new byte[32], iv = new byte[12];
        random.nextBytes(aes);
        random.nextBytes(iv);
        try {
            Cipher g = Cipher.getInstance("AES/GCM/NoPadding");
            g.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aes, "AES"), new GCMParameterSpec(128, iv));
            g.updateAAD(id.getBytes(StandardCharsets.US_ASCII));
            byte[] data = g.doFinal(new JSONObject().put("c", clientId).put("r", refresh).toString().getBytes(StandardCharsets.UTF_8));
            Cipher r = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
            r.init(Cipher.ENCRYPT_MODE, key, new OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
            Base64.Encoder b = Base64.getEncoder();
            return new JSONObject().put("id", id).put("k", b.encodeToString(r.doFinal(aes))).put("iv", b.encodeToString(iv))
                    .put("data", b.encodeToString(data)).toString();
        } finally {
            Arrays.fill(aes, (byte) 0);
        }
    }
}
