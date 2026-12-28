package com.nokoding.visorlink.adb;

import java.io.IOException;
import java.net.Socket;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedKeyManager;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * The TLS 1.3 setup adb uses for pairing and for Wireless debugging: our own key and self signed certificate as the
 * client identity, and no check of the TV's certificate (adbd's is self signed and adb does not check it either).
 * Pairing protects against a man in the middle with the code, not with the certificate. Plain JSSE, so it runs on
 * Android 10 and later and on a JVM. Not constant across Android versions: on Android 9 and older TLS 1.3 is missing.
 */
public final class AdbTlsContext {
    private AdbTlsContext() {}

    public static SSLContext create(AdbKeys keys) throws GeneralSecurityException {
        SSLContext c = SSLContext.getInstance("TLSv1.3");
        c.init(new KeyManager[] {new Identity(keys.privateKey, keys.certificate)}, new TrustManager[] {new TrustAll()}, new SecureRandom());
        return c;
    }

    /** Layers TLS over an open socket and finishes the handshake. */
    public static SSLSocket wrap(SSLContext ctx, Socket plain, String host, int port) throws IOException {
        SSLSocket s = layer(ctx, plain, host, port);
        s.startHandshake();
        return s;
    }

    /** 1.17 the TLS socket before its handshake, so the caller can give it a timeout of its own first. */
    public static SSLSocket layer(SSLContext ctx, Socket plain, String host, int port) throws IOException {
        SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(plain, host, port, true);
        s.setEnabledProtocols(new String[] {"TLSv1.3"});
        return s;
    }

    private static final class Identity extends X509ExtendedKeyManager {
        private static final String ALIAS = "adb";
        private final PrivateKey key;
        private final X509Certificate cert;

        Identity(PrivateKey key, X509Certificate cert) {
            this.key = key;
            this.cert = cert;
        }

        private static String pick(String[] keyTypes) {
            if (keyTypes == null) return ALIAS;
            for (String t : keyTypes) {
                if ("RSA".equals(t) || "RSASSA-PSS".equals(t)) return ALIAS;
            }
            return null;
        }

        @Override public String[] getClientAliases(String keyType, Principal[] issuers) { return new String[] {ALIAS}; }
        @Override public String chooseClientAlias(String[] keyTypes, Principal[] issuers, Socket socket) { return pick(keyTypes); }
        @Override public String chooseEngineClientAlias(String[] keyTypes, Principal[] issuers, SSLEngine engine) { return pick(keyTypes); }
        @Override public String[] getServerAliases(String keyType, Principal[] issuers) { return null; }
        @Override public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) { return null; }
        @Override public String chooseEngineServerAlias(String keyType, Principal[] issuers, SSLEngine engine) { return null; }
        @Override public X509Certificate[] getCertificateChain(String alias) { return ALIAS.equals(alias) ? new X509Certificate[] {cert} : null; }
        @Override public PrivateKey getPrivateKey(String alias) { return ALIAS.equals(alias) ? key : null; }
    }

    /** Accepts any certificate. See the class comment for why that is how adb works. */
    @SuppressWarnings("java:S4830")
    private static final class TrustAll extends X509ExtendedTrustManager {
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) { }
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) { }
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) { }
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) { }
        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) { }
        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) { }
        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }
}
