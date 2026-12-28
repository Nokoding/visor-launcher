package com.nokoding.visorlink;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 1.13 PLAY ON TV: one request to the TV over its own socket. The TV only takes a home network address that is the one the
 * request came from, so the body is built after connecting, from this end of the very connection that sends it. Pure Java,
 * it logs nothing.
 */
final class PlayHttp {
    private PlayHttp() {}

    static final int REPLY_MAX = 16 * 1024, CONNECT_MS = 3000, ANSWER_MS = 8000;

    interface Body {
        /** The JSON to send, given this phone's address on the connection. */
        String of(InetAddress local);
    }

    /** status -1 and reached false: nothing was sent. status -1 and reached true: the TV may have it, the answer got lost. */
    static final class Reply {
        final int status;
        final String body;
        final boolean reached;

        Reply(int status, String body, boolean reached) {
            this.status = status;
            this.body = body;
            this.reached = reached;
        }
    }

    /** POST with a body, GET when body is null. Blocking, never throws. */
    static Reply call(String ip, int port, String path, String token, Body body) {
        return call(body == null ? "GET" : "POST", ip, port, path, token, body, ANSWER_MS);
    }

    /** 1.17 any method, and as long a wait for the answer as it needs. */
    static Reply call(String method, String ip, int port, String path, String token, Body body, int answerMs) {
        boolean sent = false;
        try (Socket s = new Socket(Proxy.NO_PROXY)) {
            s.connect(new InetSocketAddress(ip, port), CONNECT_MS);
            s.setSoTimeout(answerMs);
            byte[] data = body == null ? null : body.of(s.getLocalAddress()).getBytes(StandardCharsets.UTF_8);
            StringBuilder h = new StringBuilder();
            h.append(method).append(' ').append(path).append(" HTTP/1.1\r\nHost: ").append(ip).append(':').append(port)
                    .append("\r\n").append(Token.HEADER).append(": ").append(token).append("\r\n").append(Http.APP_HEADER).append(": ")
                    .append(Http.APP_VERSION).append("\r\nConnection: close\r\n");
            if (data != null) h.append("Content-Type: ").append(Http.JSON_TYPE).append("\r\nContent-Length: ").append(data.length).append("\r\n");
            h.append("\r\n");
            OutputStream out = s.getOutputStream();
            out.write(h.toString().getBytes(StandardCharsets.US_ASCII));
            sent = true;
            if (data != null) out.write(data);
            out.flush();
            InputStream in = new BufferedInputStream(s.getInputStream(), 2048);
            String first = line(in);
            if (first == null || !first.startsWith("HTTP/1.") || first.length() < 12) return new Reply(-1, "", true);
            int status = Integer.parseInt(first.substring(9, 12));
            int length = -1;
            for (String l = line(in); l != null && !l.isEmpty(); l = line(in)) {
                if (l.toLowerCase(Locale.ROOT).startsWith("content-length:")) length = Integer.parseInt(l.substring(15).trim());
            }
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            while (b.size() < REPLY_MAX && (length < 0 || b.size() < length)) {
                int n = in.read(buf);
                if (n < 0) break;
                b.write(buf, 0, n);
            }
            return new Reply(status, new String(b.toByteArray(), StandardCharsets.UTF_8), true);
        } catch (IOException | RuntimeException e) {
            return new Reply(-1, "", sent);
        }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(64);
        int c;
        while ((c = in.read()) >= 0 && c != '\n' && b.size() < 4096) if (c != '\r') b.write(c);
        return c < 0 && b.size() == 0 ? null : new String(b.toByteArray(), StandardCharsets.UTF_8);
    }
}
