package com.nokoding.visorlink;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;

/** One blocking request to the TV with HttpURLConnection. No Android classes, so the JVM tests run it. */
final class Http {
    static final int TIMEOUT_MS = 2000;
    static final String JSON_TYPE = "application/json; charset=utf-8";
    static final String TEXT_TYPE = "text/plain; charset=utf-8";
    private static final int MAX_REPLY_BYTES = 4096;

    /** What the TV answered. status is -1 when it did not answer at all. */
    /** 1.9: told to Deck with every request that carries the pairing token, so it can say when this app is too old. */
    static final String APP_HEADER = "X-Visor-App", APP_VERSION = "1.17";

    static final class Reply {
        final int status;
        final String body;
        Reply(int status, String body) { this.status = status; this.body = body; }
        boolean answered() { return status >= 0; }
    }

    private Http() {}

    /**
     * Sends one request. method is GET, POST or PUT. token may be null (no X-Visor-Token header).
     * json may be null for GET. Never throws. The body of the answer is cut at 4 KB.
     */
    static Reply call(String method, String url, String token, String json, int timeoutMs) {
        return call(method, url, token, json, JSON_TYPE, timeoutMs);
    }

    /**
     * Same as above with a content type for the body.
     * method may also be PUT. The body text is never logged by this class.
     */
    static Reply call(String method, String url, String token, String json, String contentType, int timeoutMs) {
        if (url == null) return new Reply(-1, "");
        HttpURLConnection c = null;
        try {
            // NO_PROXY: the TV is on the home network, a system proxy cannot reach it.
            c = (HttpURLConnection) java.net.URI.create(url).toURL().openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            if (token != null) {
                c.setRequestProperty(Token.HEADER, token);
                c.setRequestProperty(APP_HEADER, APP_VERSION);
            }
            if (json != null) {
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(body.length);
                c.setRequestProperty("Content-Type", contentType);
                OutputStream os = c.getOutputStream();
                try { os.write(body); } finally { os.close(); }
            }
            int code = c.getResponseCode();
            String text = readSome(code >= 400 ? c.getErrorStream() : c.getInputStream());
            return new Reply(code, text);
        } catch (IOException | RuntimeException e) {
            return new Reply(-1, "");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readSome(InputStream in) {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[512];
            int n;
            while (out.size() < MAX_REPLY_BYTES && (n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (IOException ignored) {
            // the status line already told us what we need
        } finally {
            try { in.close(); } catch (IOException ignored) { /* nothing to do */ }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
