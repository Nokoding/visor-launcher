package com.nokoding.visorlink.adb;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/**
 * This phone's adb identity: an RSA 2048 key and a self signed certificate for it. adbd learns the public
 * key during pairing and then accepts a TLS client with that key. Wireless debugging only compares the key, so
 * the certificate is built with the least fields: version 3, a serial, SHA256withRSA, a name, fixed dates
 * (2020 to 2049, so a TV with a wrong clock does not matter) and the key. Built by hand in DER so no
 * certificate library is needed. Pure Java.
 */
public final class AdbKeys {
    final PrivateKey privateKey;
    final RSAPublicKey publicKey;
    final X509Certificate certificate;

    private AdbKeys(PrivateKey priv, RSAPublicKey pub, X509Certificate cert) {
        this.privateKey = priv;
        this.publicKey = pub;
        this.certificate = cert;
    }

    public static AdbKeys generate(String commonName) throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        RSAPublicKey pub = (RSAPublicKey) kp.getPublic();
        byte[] der = certificateDer(kp.getPrivate(), pub, commonName);
        return new AdbKeys(kp.getPrivate(), pub, parseCertificate(der));
    }

    /** Rebuilds the identity from {@link #privateKeyBytes()} and {@link #certificateBytes()}. */
    public static AdbKeys load(byte[] pkcs8, byte[] certDer) throws GeneralSecurityException {
        PrivateKey priv = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
        X509Certificate cert = parseCertificate(certDer);
        if (!(cert.getPublicKey() instanceof RSAPublicKey)) throw new GeneralSecurityException("not an RSA certificate");
        return new AdbKeys(priv, (RSAPublicKey) cert.getPublicKey(), cert);
    }

    public byte[] privateKeyBytes() { return privateKey.getEncoded(); }

    public byte[] certificateBytes() throws GeneralSecurityException { return certificate.getEncoded(); }

    /** The key in adb's own text form, with a name that shows in the TV's list of allowed computers. */
    public byte[] publicKeyForAdb(String name) {
        return AndroidPubkey.encodeWithName(publicKey, name);
    }

    /** 1.6: the public key alone, base64 in adb's own layout, for Deck's POST /adb/pair. */
    public String publicKeyBase64() {
        return java.util.Base64.getEncoder().encodeToString(AndroidPubkey.encode(publicKey));
    }

    /** 1.6: what this phone and the TV card both show: the first 12 hex of SHA-256 of the key, in three groups. */
    public String checkCode() throws GeneralSecurityException {
        byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(AndroidPubkey.encode(publicKey));
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 6; i++) {
            if (i > 0 && i % 2 == 0) s.append(' ');
            s.append(String.format(java.util.Locale.ROOT, "%02X", d[i] & 0xff));
        }
        return s.toString();
    }

    /** 1.6: reads what Deck encrypted to this key (RSA OAEP, SHA-256 also for MGF1). */
    public byte[] decrypt(byte[] data) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        c.init(Cipher.DECRYPT_MODE, privateKey, new OAEPParameterSpec("SHA-256", "MGF1",
                java.security.spec.MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT));
        return c.doFinal(data);
    }

    /** Signs an AUTH token the old way (RSA over SHA-1 style padding, no hashing). */
    byte[] signAuthToken(byte[] token) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("RSA/ECB/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, privateKey);
        return c.doFinal(AndroidPubkey.authBlock(token));
    }

    private static X509Certificate parseCertificate(byte[] der) throws GeneralSecurityException {
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(new ByteArrayInputStream(der));
    }

    // ---- DER

    private static final byte[] OID_SHA256_RSA = {0x2a, (byte) 0x86, 0x48, (byte) 0x86, (byte) 0xf7, 0x0d, 0x01, 0x01, 0x0b};
    private static final byte[] OID_CN = {0x55, 0x04, 0x03};

    static byte[] certificateDer(PrivateKey signer, RSAPublicKey pub, String commonName) throws GeneralSecurityException {
        byte[] alg = seq(cat(tlv(0x06, OID_SHA256_RSA), new byte[] {0x05, 0x00}));
        byte[] name = seq(tlv(0x31, seq(cat(tlv(0x06, OID_CN), tlv(0x0c, commonName.getBytes(StandardCharsets.UTF_8))))));
        byte[] validity = seq(cat(tlv(0x17, ascii("200101000000Z")), tlv(0x17, ascii("491231235959Z"))));
        byte[] serial = new byte[9];
        new java.security.SecureRandom().nextBytes(serial);
        serial[0] = 0x00; // keeps the INTEGER positive
        serial[1] |= 0x01; // and never zero
        byte[] tbs = seq(cat(
                tlv(0xa0, tlv(0x02, new byte[] {0x02})), // version 3
                tlv(0x02, serial),
                alg,
                name,
                validity,
                name,
                pub.getEncoded()));
        Signature s = Signature.getInstance("SHA256withRSA");
        s.initSign(signer);
        s.update(tbs);
        byte[] sig = s.sign();
        return seq(cat(tbs, alg, tlv(0x03, cat(new byte[] {0x00}, sig))));
    }

    private static byte[] ascii(String s) { return s.getBytes(StandardCharsets.US_ASCII); }

    private static byte[] seq(byte[] body) { return tlv(0x30, body); }

    static byte[] tlv(int tag, byte[] body) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(tag);
        int n = body.length;
        if (n < 128) {
            o.write(n);
        } else if (n < 256) {
            o.write(0x81);
            o.write(n);
        } else {
            o.write(0x82);
            o.write(n >> 8);
            o.write(n & 0xff);
        }
        try { o.write(body); } catch (IOException e) { throw new IllegalStateException(e); }
        return o.toByteArray();
    }

    private static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parts) {
            try { o.write(p); } catch (IOException e) { throw new IllegalStateException(e); }
        }
        return o.toByteArray();
    }
}
