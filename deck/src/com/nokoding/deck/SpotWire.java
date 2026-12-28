package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * 2.55 SPOTIFY: one HTTPS request, pure Java. Only Spotify's own hosts, no redirects, every answer capped. Nothing here
 * logs, and a failed request never carries an exception message.
 */
final class SpotWire {
    private SpotWire() {}

    static final String API = "https://api.spotify.com/v1", ACCOUNTS = "https://accounts.spotify.com/api/token";
    static final int TIMEOUT_MS = 8000;

    static final class Answer {
        /** 0 when there was no answer at all. */
        final int status;
        /** Never null. Empty when the body was bigger than asked for. */
        final byte[] body;
        /** Retry-After in seconds, 0 when the answer had none. */
        final long retryAfterS;

        Answer(int status, byte[] body, long retryAfterS) {
            this.status = status;
            this.body = body == null ? new byte[0] : body;
            this.retryAfterS = retryAfterS;
        }

        static Answer none() { return new Answer(0, null, 0); }

        String text() { return new String(body, java.nio.charset.StandardCharsets.UTF_8); }
    }

    /** What SpotCore calls. Blocks. */
    interface Net {
        Answer call(String method, String url, String bearer, String contentType, byte[] body, int max);
    }

    /** Which addresses may be called. */
    interface Rule {
        boolean allowed(URL u);
    }

    static final Rule SPOTIFY = u -> {
        if (u == null || !"https".equals(u.getProtocol()) || (u.getPort() != -1 && u.getPort() != 443) || u.getUserInfo() != null) return false;
        String h = u.getHost().toLowerCase(Locale.ROOT);
        return h.equals("api.spotify.com") || h.equals("accounts.spotify.com") || imageHost(h);
    };

    /** Spotify serves covers from these two domains. */
    static boolean imageHost(String h) {
        return h != null && ((h.endsWith(".scdn.co") && h.length() > 8) || (h.endsWith(".spotifycdn.com") && h.length() > 15));
    }

    /** True for a cover address Deck will fetch (no token goes with it). */
    static boolean coverUrl(String url) {
        if (url == null || url.length() > 500) return false;
        try {
            URL u = new java.net.URI(url).toURL();
            return SPOTIFY.allowed(u) && imageHost(u.getHost().toLowerCase(Locale.ROOT));
        } catch (Exception e) {
            return false;
        }
    }

    static final class Http implements Net {
        private final Rule rule;

        Http(Rule rule) { this.rule = rule; }

        @Override public Answer call(String method, String url, String bearer, String contentType, byte[] body, int max) {
            HttpURLConnection c = null;
            try {
                URL u = new java.net.URI(url).toURL();
                if (!rule.allowed(u)) return Answer.none();
                c = (HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(TIMEOUT_MS);
                c.setReadTimeout(TIMEOUT_MS);
                c.setUseCaches(false);
                c.setRequestMethod(method);
                c.setRequestProperty("User-Agent", "Deck");
                c.setRequestProperty("Accept-Encoding", "identity");
                if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
                if (body != null) {
                    if (contentType != null) c.setRequestProperty("Content-Type", contentType);
                    c.setDoOutput(true);
                    c.setFixedLengthStreamingMode(body.length);
                    try (OutputStream o = c.getOutputStream()) { o.write(body); }
                }
                int code = c.getResponseCode();
                if (code <= 0) return Answer.none();
                long wait = seconds(c.getHeaderField("Retry-After"));
                InputStream in = code >= 400 ? c.getErrorStream() : (code >= 300 ? null : c.getInputStream());
                return new Answer(code, read(in, max), wait);
            } catch (Exception e) {
                return Answer.none();
            } finally {
                if (c != null) c.disconnect();
            }
        }

        private static byte[] read(InputStream in, int max) throws IOException {
            if (in == null) return null;
            try (InputStream i = in) {
                ByteArrayOutputStream b = new ByteArrayOutputStream(4096);
                byte[] buf = new byte[4096];
                int n;
                while ((n = i.read(buf)) > 0) {
                    if (b.size() + n > max) return null;
                    b.write(buf, 0, n);
                }
                return b.toByteArray();
            }
        }
    }

    /** A Retry-After header as whole seconds, 0 when it is missing or not a number, one hour at most. */
    static long seconds(String header) {
        if (header == null) return 0;
        String s = header.trim();
        if (s.isEmpty() || s.length() > 9) return 0;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < '0' || s.charAt(i) > '9') return 0;
        return Math.min(3600L, Long.parseLong(s));
    }
}
