package com.nokoding.deck;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 2.25 self update, the network part, plain Java (no Android types) so the tests can run it against a local HTTP server.
 *
 * Two calls: getText (one JSON answer, size capped) and download (a file in private storage, size capped, SHA-256
 * computed while it streams). Every request has 8 second connect and read timeouts. Redirects are followed by hand, at most
 * four, and each hop must pass the Policy. The token goes out as "Authorization: Bearer" on the first request only, and only
 * when the Policy allows it for that address (api.github.com). It is never copied to a redirect, because GitHub sends asset
 * downloads to a signed address on another host. A Result never holds the token and never holds an exception message.
 *
 * GITHUB is the real policy: https only, api.github.com and github.com first, then githubusercontent.com hosts for the file.
 */
final class UpdateNet {
    static final int TIMEOUT_MS = 8000, MAX_HOPS = 4, MAX_JSON = 1_000_000;

    /** Which addresses may be called. first is true for the address Deck was given, false for a redirect target. */
    interface Policy {
        boolean allowed(URL u, boolean first);
        boolean sendAuth(URL u);
    }

    static final Policy GITHUB = new Policy() {
        @Override public boolean allowed(URL u, boolean first) {
            if (u == null || !"https".equals(u.getProtocol()) || (u.getPort() != -1 && u.getPort() != 443) || u.getUserInfo() != null) return false;
            String h = u.getHost().toLowerCase(java.util.Locale.ROOT);
            if (h.equals("api.github.com") || h.equals("github.com")) return true;
            return !first && h.endsWith(".githubusercontent.com") && h.length() > ".githubusercontent.com".length();
        }

        @Override public boolean sendAuth(URL u) {
            return u != null && u.getHost().equalsIgnoreCase("api.github.com");
        }
    };

    interface Progress { void on(long done, long total); }

    static final class Result {
        boolean ok;
        int http;
        boolean rateLimited;
        /** A plain sentence when ok is false. */
        String error = "";
        String body = "";
        /** download(): the SHA-256 of the file, lowercase hex. */
        String sha256 = "";
        long bytes;
    }

    private final Policy policy;
    private final String agent;

    UpdateNet(Policy policy, String agent) {
        this.policy = policy;
        this.agent = agent == null || agent.isEmpty() ? "Deck-Updater" : agent;
    }

    private static Result fail(String why) {
        Result r = new Result();
        r.error = why;
        return r;
    }

    /** An open connection that answered 2xx, or a Result with the reason. */
    private static final class Opened {
        HttpURLConnection c;
        Result fail;
    }

    private Opened open(String url, String token, String accept, boolean identity) {
        Opened o = new Opened();
        try {
            URL u = new java.net.URI(url).toURL();
            for (int hop = 0; hop <= MAX_HOPS; hop++) {
                if (!policy.allowed(u, hop == 0)) { o.fail = fail("THE ADDRESS IS NOT ONE VISOR MAY CALL."); return o; }
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(TIMEOUT_MS);
                c.setReadTimeout(TIMEOUT_MS);
                c.setRequestMethod("GET");
                c.setRequestProperty("User-Agent", agent);
                c.setRequestProperty("Accept", accept);
                c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                if (identity) c.setRequestProperty("Accept-Encoding", "identity");
                if (hop == 0 && token != null && !token.isEmpty() && policy.sendAuth(u)) c.setRequestProperty("Authorization", "Bearer " + token);
                int code = c.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (loc == null || loc.isEmpty() || loc.length() > 2000) { o.fail = fail("GITHUB SENT A BAD REDIRECT."); return o; }
                    u = u.toURI().resolve(loc).toURL();
                    continue;
                }
                if (code >= 200 && code < 300) { o.c = c; return o; }
                String rem = c.getHeaderField("X-RateLimit-Remaining");
                boolean limited = code == 429 || (code == 403 && ("0".equals(rem) || c.getHeaderField("Retry-After") != null));
                c.disconnect();
                Result r = fail(UpdateText.httpError(code, limited));
                r.http = code;
                r.rateLimited = limited;
                o.fail = r;
                return o;
            }
            o.fail = fail("TOO MANY REDIRECTS.");
        } catch (Throwable t) {
            o.fail = fail(UpdateText.netError(t));
        }
        return o;
    }

    /** One GET that returns text (JSON). At most maxBytes of body. */
    Result getText(String url, String token, int maxBytes) {
        Opened o = open(url, token, "application/vnd.github+json", false);
        if (o.fail != null) return o.fail;
        HttpURLConnection c = o.c;
        try {
            long len = c.getContentLengthLong();
            if (len > maxBytes) return fail(UpdateText.BAD_ANSWER);
            InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(8192);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (b.size() + n > maxBytes) return fail(UpdateText.BAD_ANSWER);
                b.write(buf, 0, n);
            }
            Result r = new Result();
            r.ok = true;
            r.http = c.getResponseCode();
            r.body = new String(b.toByteArray(), StandardCharsets.UTF_8);
            r.bytes = b.size();
            return r;
        } catch (Throwable t) {
            return fail(UpdateText.netError(t));
        } finally {
            c.disconnect();
        }
    }

    /**
     * Downloads to dest through a ".part" file next to it. The size cap applies to the declared length and to what really
     * arrives. When expectSize is above 0 the file must be exactly that long. The result holds the SHA-256 of the bytes.
     * The final file only appears when everything held, and a failed download leaves no ".part" behind.
     */
    Result download(String url, String token, File dest, long maxBytes, long expectSize, Progress p) {
        Opened o = open(url, token, "application/octet-stream", true);
        if (o.fail != null) return o.fail;
        HttpURLConnection c = o.c;
        File part = new File(dest.getPath() + ".part");
        boolean done = false;
        try {
            long len = c.getContentLengthLong();
            if (len > maxBytes || (expectSize > 0 && len > 0 && len != expectSize)) return fail(len > maxBytes ? UpdateText.TOO_BIG : UpdateText.SHA_BAD);
            File dir = dest.getAbsoluteFile().getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return fail(UpdateText.NO_SPACE);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long total = len > 0 ? len : expectSize;
            long got = 0;
            long lastTick = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    got += n;
                    if (got > maxBytes) return fail(UpdateText.TOO_BIG);
                    md.update(buf, 0, n);
                    out.write(buf, 0, n);
                    if (p != null && got - lastTick >= 65536) { lastTick = got; p.on(got, total); }
                }
                out.flush();
            }
            if (got == 0 || (len > 0 && got != len) || (expectSize > 0 && got != expectSize)) return fail(UpdateText.SHA_BAD);
            if (p != null) p.on(got, total);
            if (dest.exists() && !dest.delete()) return fail(UpdateText.NO_SPACE);
            if (!part.renameTo(dest)) return fail(UpdateText.NO_SPACE);
            Result r = new Result();
            r.ok = true;
            r.http = 200;
            r.bytes = got;
            r.sha256 = NoteLink.hex(md.digest());
            done = true;
            return r;
        } catch (Throwable t) {
            return fail(isNoSpace(t) ? UpdateText.NO_SPACE : UpdateText.netError(t));
        } finally {
            c.disconnect();
            if (!done) { try { part.delete(); } catch (Throwable ignored) {} }
        }
    }

    private static boolean isNoSpace(Throwable t) {
        String m = t.getMessage();
        return m != null && m.toLowerCase(java.util.Locale.ROOT).contains("no space");
    }

    /** The SHA-256 of a file, lowercase hex, or "" when it cannot be read. */
    static String sha256(File f) {
        try (InputStream in = new java.io.FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
            return NoteLink.hex(md.digest());
        } catch (Throwable t) {
            return "";
        }
    }
}
