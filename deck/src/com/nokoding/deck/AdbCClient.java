package com.nokoding.deck;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.security.GeneralSecurityException;
import java.util.List;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocket;

/**
 * 2.30: Deck's own adb client for its own TV. It pairs with Wireless debugging (SPAKE2 over TLS 1.3, AdbCPair),
 * connects (TLS then CNXN, AdbCConn) and runs shell lines (AdbCShell). Everything Android specific comes through Env,
 * so the JVM tests run this class against a fake adbd. It only ever opens a socket to an address AdbSelf allows, the
 * key never leaves AdbCKeys, and the pairing code is never logged or put in a result. Blocking: call from a worker
 * thread. Not run against a real TV.
 */
final class AdbCClient {
    interface Env {
        /** The key and certificate, made on first use. */
        AdbCKeys keys() throws GeneralSecurityException, IOException;

        /** The 64 bytes exported from a finished TLS 1.3 pairing handshake (Android 12 and newer). */
        byte[] export(SSLSocket socket) throws IOException;

        /** The name the TV lists for this key. */
        String keyName();

        /** The addresses this device has. AdbSelf checks every host against them. */
        List<String> ownAddresses();

        /** False on an Android older than 10, where TLS 1.3 for adb is missing. */
        boolean tlsAvailable();

        /** Remembers the connection that worked (host and port), so a later screen can show it. */
        void saveConnection(String host, int port);

        void log(String line);
    }

    static final int CONNECT_MS = 5000, PAIR_IDLE_MS = 15000, SHELL_IDLE_MS = 30000;

    private final Env env;
    private volatile AdbCConn session;
    private volatile String where = "";

    AdbCClient(Env env) { this.env = env; }

    boolean connected() { AdbCConn s = session; return s != null && !s.isClosed(); }

    /** Where the open session is, like 192.168.1.23:37425, or an empty string. */
    String where() { return connected() ? where : ""; }

    String banner() { AdbCConn s = session; return s == null ? "" : s.banner(); }

    // ------------------------------------------------------------------ pair

    AdbResult pair(String host, int port, String code) {
        String bad = AdbSelf.refusal(host, env.ownAddresses());
        if (bad != null) return AdbResult.failed(bad);
        Socket plain = new Socket();
        try {
            AdbCKeys keys = env.keys();
            env.log("PAIR: CONNECTING TO " + host + ":" + port);
            plain.connect(new InetSocketAddress(host, port), CONNECT_MS);
            plain.setSoTimeout(PAIR_IDLE_MS);
            plain.setTcpNoDelay(true);
            SSLContext ctx = AdbCTls.create(keys);
            SSLSocket ssl = AdbCTls.wrap(ctx, plain, host, port);
            env.log("PAIR: TLS 1.3 UP, RUNNING SPAKE2");
            byte[] material = env.export(ssl);
            AdbCPair.pair(ssl.getInputStream(), ssl.getOutputStream(), code, material, keys.publicKeyForAdb(env.keyName()));
            return AdbResult.ok("PAIRED. THIS TV NOW LISTS VISOR'S KEY AS AN ALLOWED COMPUTER");
        } catch (Exception e) {
            return AdbResult.failed(explain(e, true));
        } finally {
            try { plain.close(); } catch (IOException ignored) { /* closed */ }
        }
    }

    // ------------------------------------------------------------------ connect

    AdbResult connect(String host, int port) {
        List<String> tries = AdbSelf.candidates(host, env.ownAddresses());
        if (tries.isEmpty()) return AdbResult.failed(AdbSelf.refusal(host, env.ownAddresses()));
        disconnect();
        AdbResult last = AdbResult.failed("NOT TRIED");
        for (String h : tries) {
            last = connectOne(h, port);
            if (last.isOk()) return last;
            // only a socket that could not be opened is worth another address. A TLS or auth answer is the TV's answer.
            if (!last.text.startsWith("NO ANSWER")) return last;
            env.log("CONNECT " + h + ":" + port + " FAILED, " + (h.equals(tries.get(tries.size() - 1)) ? "NO MORE ADDRESSES" : "TRYING LOOPBACK"));
        }
        return last;
    }

    private AdbResult connectOne(final String host, final int port) {
        Socket plain = new Socket();
        try {
            AdbCKeys keys = env.keys();
            plain.connect(new InetSocketAddress(host, port), CONNECT_MS);
            final SSLContext ctx = env.tlsAvailable() ? AdbCTls.create(keys) : null;
            AdbCConn.TlsUpgrade up = ctx == null ? null : new AdbCConn.TlsUpgrade() {
                @Override public Socket upgrade(Socket p) throws IOException { return AdbCTls.wrap(ctx, p, host, port); }
            };
            AdbCConn s = AdbCConn.open(plain, keys, env.keyName(), up);
            session = s;
            where = host + ":" + port;
            env.saveConnection(host, port);
            return AdbResult.ok("CONNECTED TO " + where + (s.isTls() ? " (TLS)" : "") + ". " + shortBanner(s.banner()));
        } catch (Exception e) {
            try { plain.close(); } catch (IOException ignored) { /* closed */ }
            return AdbResult.failed(explain(e, false));
        }
    }

    private static String shortBanner(String b) {
        if (b == null) return "";
        int i = b.indexOf("ro.product.model=");
        if (i < 0) return "";
        String m = b.substring(i + "ro.product.model=".length());
        int e = m.indexOf(';');
        return "MODEL " + (e >= 0 ? m.substring(0, e) : m);
    }

    void disconnect() {
        AdbCConn s = session;
        session = null;
        where = "";
        if (s != null) s.close();
    }

    // ------------------------------------------------------------------ shell

    /** Runs one shell line. The guard checks it first. Throws IOException when the connection breaks; the session is then closed. */
    AdbCShell.Out exec(String command) throws IOException {
        String no = AdbShellGuard.check(command);
        if (no != null) throw new IOException(no);
        AdbCConn s = session;
        if (s == null || s.isClosed()) throw new IOException("NOT CONNECTED. PAIR AND CONNECT FIRST");
        try {
            return AdbCShell.run(s, command, SHELL_IDLE_MS);
        } catch (IOException e) {
            // a timeout or a read error leaves the stream in an unknown state: a fresh connection is the safe thing
            if (session == s) disconnect();
            throw e;
        }
    }

    AdbResult shell(String command) {
        try {
            AdbCShell.Out o = exec(command);
            String text = o.text + (o.cut ? " [CUT]" : "");
            if (o.code > 0) return AdbResult.failed("EXIT " + o.code + (text.isEmpty() ? "" : ": " + text));
            return AdbResult.ok(text.isEmpty() ? "(NO OUTPUT)" : text);
        } catch (IOException e) {
            return AdbResult.failed(String.valueOf(e.getMessage()));
        }
    }

    // ------------------------------------------------------------------ words

    /** Plain words for an exception. Never holds the pairing code. */
    static String explain(Throwable e, boolean pairing) {
        if (e instanceof AdbCPair.PairingException) return String.valueOf(e.getMessage());
        if (e instanceof ConnectException || e instanceof NoRouteToHostException || e instanceof SocketTimeoutException) {
            // Android says "Read timed out", with a capital
            if (e instanceof SocketTimeoutException && String.valueOf(e.getMessage()).toLowerCase(java.util.Locale.ROOT).contains("read")) {
                return "THE TV STOPPED ANSWERING. PRESS " + (pairing ? "START PAIRING" : "CONNECT") + " AGAIN (D-QUIET)";
            }
            return pairing
                    ? "NO ANSWER. CHECK THE PAIRING PORT. IT EXISTS ONLY WHILE THE PAIRING POP UP IS OPEN ON THE TV. PRESS START PAIRING AGAIN (D-PPORT)"
                    : "NO ANSWER. CHECK THE PORT. IT CHANGES EVERY TIME WIRELESS DEBUGGING IS SWITCHED ON. PRESS CONNECT AGAIN (D-CPORT)";
        }
        if (e instanceof SSLException) {
            return pairing
                    ? "TLS FAILED WITH THE PAIRING PORT. USE THE PORT IN THE PAIRING POP UP AND PRESS START PAIRING (D-PTLS)"
                    : "THE TV REFUSED VISOR, IT IS NOT PAIRED. PRESS START PAIRING (D-CTLS)";
        }
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    /** The name the TV lists for the key: deck@ plus the model, safe characters only. */
    static String keyName(String model) {
        StringBuilder b = new StringBuilder("deck@");
        String m = model == null ? "" : model;
        for (int i = 0; i < m.length() && b.length() < 40; i++) {
            char c = m.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '.' || c == '-' || c == '_';
            b.append(ok ? c : '_');
        }
        if (m.isEmpty()) b.append("tv");
        return b.toString();
    }
}
