package com.nokoding.visorlink;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * A tiny HTTP/1.1 client for the note lane, on a plain socket. It keeps the connection open after an answer when the TV allows
 * it (no "Connection: close"), so the next note skips the TCP connect. Deck 2.28 answers "Connection: close" every time, so
 * against 2.28 every call connects fresh and nothing is lost. It also sets TCP_NODELAY and writes the head and the body in ONE
 * write, so Nagle and the TV's delayed ACK cannot hold the body back. The address must already be a literal IP: this class never
 * looks a name up. No Android classes, so the JVM tests run it against a local server. It never throws and never logs.
 * One request at a time. A call that finds the warm connection dead reports reused = true, so the caller can retry on a new one.
 */
final class WarmHttp {
    static final int CONNECT_MS = 1200, READ_MS = 2000;
    /** A connection that was idle longer than this is dropped before use: the TV closes idle sockets after a couple of seconds. */
    static final long MAX_IDLE_MS = 2000;
    static final int MAX_HEAD = 8192, MAX_BODY = 4096;

    /** What came back. status is -1 when there was no usable answer. */
    static final class Reply {
        final int status;
        final String body;
        /** The call used a connection that was already open. */
        final boolean reused;
        /** The TCP connection was made (or already open). False means nobody picked up at that address. */
        final boolean connected;
        /** Milliseconds spent making the connection, 0 when it was reused. */
        final long connectMs;
        /** Milliseconds for the whole call. */
        final long totalMs;

        Reply(int status, String body, boolean reused, boolean connected, long connectMs, long totalMs) {
            this.status = status;
            this.body = body == null ? "" : body;
            this.reused = reused;
            this.connected = connected;
            this.connectMs = connectMs;
            this.totalMs = totalMs;
        }

        boolean answered() { return status >= 0; }
    }

    private final int connectTimeout, readTimeout;
    private Socket sock;
    private InputStream in;
    private OutputStream out;
    private String sockIp = "";
    private int sockPort;
    private long lastUsed;
    /** Package private so a test can shorten it. */
    long maxIdleMs = MAX_IDLE_MS;
    /** How much of an answer body is kept. The reply relay raises it, a list of replies is longer than a status. */
    int maxBody = MAX_BODY;

    WarmHttp() { this(CONNECT_MS, READ_MS); }

    WarmHttp(int connectMs, int readMs) {
        this.connectTimeout = connectMs;
        this.readTimeout = readMs;
    }

    private static long now() { return System.nanoTime() / 1000000L; }

    /** True while a connection is held open for reuse. */
    synchronized boolean isOpen() {
        return sock != null;
    }

    /** Closes the warm connection (a network change, a failure, the screen of the app going away). */
    synchronized void close() {
        closeQuiet();
    }

    private void closeQuiet() {
        Socket s = sock;
        sock = null;
        in = null;
        out = null;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) { /* already closed */ }
        }
    }

    /**
     * One request on the warm connection, or on a new one. body may be null (GET, DELETE). token may be null. contentType is
     * used only with a body. Never throws.
     */
    synchronized Reply call(String method, String ip, int port, String path, String token, String body, String contentType) {
        long t0 = now();
        if (ip == null || ip.isEmpty() || port < 1 || port > 65535 || path == null || method == null || badHeader(token) || badHeader(contentType)) {
            return new Reply(-1, "", false, false, 0, 0);
        }
        boolean reused = false;
        long connectTook = 0;
        try {
            if (sock != null && (sock.isClosed() || !ip.equals(sockIp) || port != sockPort || t0 - lastUsed > maxIdleMs)) closeQuiet();
            if (sock == null) {
                Socket s = new Socket();
                try {
                    s.setTcpNoDelay(true);
                    s.connect(new InetSocketAddress(ip, port), connectTimeout);
                    s.setSoTimeout(readTimeout);
                    sock = s;
                    in = new BufferedInputStream(s.getInputStream(), 2048);
                    out = s.getOutputStream();
                    sockIp = ip;
                    sockPort = port;
                } catch (IOException | RuntimeException e) {
                    try { s.close(); } catch (IOException ignored) { /* never opened */ }
                    long t = now() - t0;
                    return new Reply(-1, "", false, false, t, t);
                }
                connectTook = now() - t0;
            } else {
                reused = true;
            }
            out.write(request(method, ip, port, path, token, body, contentType));
            out.flush();
            Reply r = readReply(reused, connectTook, t0);
            lastUsed = now();
            return r;
        } catch (IOException | RuntimeException e) {
            closeQuiet();
            long t = now() - t0;
            return new Reply(-1, "", reused, true, connectTook, t);
        }
    }

    private static boolean badHeader(String v) {
        return v != null && (v.indexOf('\r') >= 0 || v.indexOf('\n') >= 0);
    }

    static byte[] request(String method, String ip, int port, String path, String token, String body, String contentType) {
        byte[] b = body == null ? null : body.getBytes(StandardCharsets.UTF_8);
        StringBuilder h = new StringBuilder(256);
        h.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
        h.append("Host: ").append(ip).append(':').append(port).append("\r\n");
        h.append("Connection: keep-alive\r\n");
        if (token != null) {
            h.append(Token.HEADER).append(": ").append(token).append("\r\n");
            h.append(Http.APP_HEADER).append(": ").append(Http.APP_VERSION).append("\r\n");
        }
        if (b != null) {
            h.append("Content-Type: ").append(contentType == null ? Http.JSON_TYPE : contentType).append("\r\n");
            h.append("Content-Length: ").append(b.length).append("\r\n");
        }
        h.append("\r\n");
        byte[] head = h.toString().getBytes(StandardCharsets.ISO_8859_1);
        if (b == null) return head;
        byte[] all = new byte[head.length + b.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(b, 0, all, head.length, b.length);
        return all;
    }

    private Reply readReply(boolean reused, long connectTook, long t0) throws IOException {
        String head = readHead(in);
        if (head == null) throw new IOException("no answer");
        String[] lines = head.split("\r\n", -1);
        String[] sl = lines[0].split(" ", 3);
        if (sl.length < 2 || !sl[0].startsWith("HTTP/1.")) throw new IOException("bad status line");
        int status = parseStatus(sl[1]);
        if (status < 100) throw new IOException("bad status");
        boolean http10 = sl[0].equals("HTTP/1.0");
        long length = -1;
        boolean close = http10, chunked = false;
        for (int i = 1; i < lines.length; i++) {
            int c = lines[i].indexOf(':');
            if (c <= 0) continue;
            String name = lines[i].substring(0, c).trim().toLowerCase(java.util.Locale.ROOT);
            String value = lines[i].substring(c + 1).trim();
            if (name.equals("content-length")) length = parseLength(value);
            else if (name.equals("connection")) {
                String v = value.toLowerCase(java.util.Locale.ROOT);
                if (v.contains("close")) close = true;
                else if (v.contains("keep-alive")) close = false;
            } else if (name.equals("transfer-encoding") && value.toLowerCase(java.util.Locale.ROOT).contains("chunked")) chunked = true;
        }
        byte[] body = new byte[0];
        boolean noBody = status == 204 || status == 304 || (status >= 100 && status < 200);
        if (chunked) {
            close = true; // not supported: keep the status, drop the rest
        } else if (!noBody && length >= 0) {
            int keep = (int) Math.min(length, maxBody);
            body = readFully(in, keep);
            if (length > keep) close = true; // a bigger body is not drained, so this connection cannot be reused
        } else if (!noBody) {
            body = readToEnd(in, maxBody);
            close = true;
        }
        if (close) closeQuiet();
        long total = now() - t0;
        return new Reply(status, new String(body, StandardCharsets.UTF_8), reused, true, connectTook, total);
    }

    private static int parseStatus(String s) {
        if (s.length() != 3) return -1;
        int v = 0;
        for (int i = 0; i < 3; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
            v = v * 10 + (c - '0');
        }
        return v;
    }

    private static long parseLength(String s) {
        if (s.isEmpty() || s.length() > 9) return -1;
        long v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
            v = v * 10 + (c - '0');
        }
        return v;
    }

    /** The head text without the blank line, or null when the peer closed before a whole head came. */
    private static String readHead(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(256);
        int m = 0;
        while (b.size() <= MAX_HEAD) {
            int x = in.read();
            if (x < 0) return null;
            b.write(x);
            if ((m == 0 || m == 2) && x == '\r') m++;
            else if ((m == 1 || m == 3) && x == '\n') m++;
            else m = x == '\r' ? 1 : 0;
            if (m == 4) {
                byte[] a = b.toByteArray();
                return new String(a, 0, a.length - 4, StandardCharsets.ISO_8859_1);
            }
        }
        throw new IOException("head too long");
    }

    private static byte[] readFully(InputStream in, int len) throws IOException {
        byte[] buf = new byte[len];
        int n = 0;
        while (n < len) {
            int r = in.read(buf, n, len - n);
            if (r < 0) throw new IOException("short body");
            n += r;
        }
        return buf;
    }

    private static byte[] readToEnd(InputStream in, int max) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[512];
            int n;
            while (out.size() < max && (n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (IOException ignored) {
            // the status line already told us what we need
        }
        return out.toByteArray();
    }
}
