package com.nokoding.visorlink;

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
 * 1.3 self update, the network part. Plain Java, so the tests run it against a local server.
 * Every request has 8 second timeouts. Redirects are followed by hand and each hop must pass the Policy. No account and no token:
 * the releases are public.
 */
final class UpdateNet {
    static final int TIMEOUT_MS = 8000, MAX_HOPS = 4, MAX_JSON = 1_000_000;

    /** Which addresses may be called. first is true for the address it was given, false for a redirect target. */
    interface Policy {
        boolean allowed(URL u, boolean first);
    }

    static final Policy GITHUB = new Policy() {
        @Override public boolean allowed(URL u, boolean first) {
            if (u == null || !"https".equals(u.getProtocol()) || (u.getPort() != -1 && u.getPort() != 443) || u.getUserInfo() != null) return false;
            String h = u.getHost().toLowerCase(java.util.Locale.ROOT);
            if (h.equals("api.github.com") || h.equals("github.com")) return true;
            return !first && h.endsWith(".githubusercontent.com") && h.length() > ".githubusercontent.com".length();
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
        this.agent = agent == null || agent.isEmpty() ? "Visor-Link-Updater" : agent;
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

    private Opened open(String url, String accept, boolean identity) {
        Opened o = new Opened();
        try {
            URL u = new java.net.URI(url).toURL();
            for (int hop = 0; hop <= MAX_HOPS; hop++) {
                if (!policy.allowed(u, hop == 0)) { o.fail = fail("THE ADDRESS IS NOT ONE VISOR LINK MAY CALL."); return o; }
                HttpURLConnection c = (HttpURLConnection) u.openConnection();
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(TIMEOUT_MS);
                c.setReadTimeout(TIMEOUT_MS);
                c.setRequestMethod("GET");
                c.setRequestProperty("User-Agent", agent);
                c.setRequestProperty("Accept", accept);
                c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
                if (identity) c.setRequestProperty("Accept-Encoding", "identity");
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
                Result r = fail(httpError(code, limited));
                r.http = code;
                r.rateLimited = limited;
                o.fail = r;
                return o;
            }
            o.fail = fail("TOO MANY REDIRECTS.");
        } catch (Throwable t) {
            o.fail = fail(netError(t));
        }
        return o;
    }

    /** One GET that returns text (JSON). At most maxBytes of body. */
    Result getText(String url, int maxBytes) {
        return text(url, "application/vnd.github+json", maxBytes);
    }

    /** The content of a small release file, as text. */
    Result getFile(String url, int maxBytes) {
        return text(url, "application/octet-stream", maxBytes);
    }

    private Result text(String url, String accept, int maxBytes) {
        Opened o = open(url, accept, false);
        if (o.fail != null) return o.fail;
        HttpURLConnection c = o.c;
        try {
            long len = c.getContentLengthLong();
            if (len > maxBytes) return fail(BAD_ANSWER);
            InputStream in = c.getInputStream();
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream(8192);
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (b.size() + n > maxBytes) return fail(BAD_ANSWER);
                b.write(buf, 0, n);
            }
            Result r = new Result();
            r.ok = true;
            r.http = c.getResponseCode();
            r.body = new String(b.toByteArray(), StandardCharsets.UTF_8);
            r.bytes = b.size();
            return r;
        } catch (Throwable t) {
            return fail(netError(t));
        } finally {
            c.disconnect();
        }
    }

    /**
     * Downloads to dest through a ".part" file next to it. The size cap applies to the declared length and to what really
     * arrives. When expectSize is above 0 the file must be exactly that long. The result holds the SHA-256 of the bytes.
     * The final file only appears when everything held, and a failed download leaves no ".part" behind.
     */
    Result download(String url, File dest, long maxBytes, long expectSize, Progress p) {
        Opened o = open(url, "application/octet-stream", true);
        if (o.fail != null) return o.fail;
        HttpURLConnection c = o.c;
        File part = new File(dest.getPath() + ".part");
        boolean done = false;
        try {
            long len = c.getContentLengthLong();
            if (len > maxBytes || (expectSize > 0 && len > 0 && len != expectSize)) return fail(len > maxBytes ? TOO_BIG : SHA_BAD);
            File dir = dest.getAbsoluteFile().getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return fail(NO_SPACE);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long total = len > 0 ? len : expectSize;
            long got = 0;
            long lastTick = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    got += n;
                    if (got > maxBytes) return fail(TOO_BIG);
                    md.update(buf, 0, n);
                    out.write(buf, 0, n);
                    if (p != null && got - lastTick >= 65536) { lastTick = got; p.on(got, total); }
                }
                out.flush();
            }
            if (got == 0 || (len > 0 && got != len) || (expectSize > 0 && got != expectSize)) return fail(SHA_BAD);
            if (p != null) p.on(got, total);
            if (dest.exists() && !dest.delete()) return fail(NO_SPACE);
            if (!part.renameTo(dest)) return fail(NO_SPACE);
            Result r = new Result();
            r.ok = true;
            r.http = 200;
            r.bytes = got;
            r.sha256 = hex(md.digest());
            done = true;
            return r;
        } catch (Throwable t) {
            return fail(isNoSpace(t) ? NO_SPACE : netError(t));
        } finally {
            c.disconnect();
            if (!done) { try { part.delete(); } catch (Throwable ignored) {} }
        }
    }

    private static boolean isNoSpace(Throwable t) {
        String m = t.getMessage();
        return m != null && m.toLowerCase(java.util.Locale.ROOT).contains("no space");
    }

    static final String BAD_ANSWER = "GITHUB SENT AN ANSWER THAT COULD NOT BE READ.";
    static final String SHA_BAD = "THE DOWNLOAD DID NOT MATCH ITS CHECKSUM. IT WAS DELETED.";
    static final String TOO_BIG = "THE FILE IS TOO BIG. IT WAS DELETED.";
    static final String NO_SPACE = "NOT ENOUGH SPACE TO SAVE THE FILE.";

    static String httpError(int code, boolean limited) {
        if (limited) return "GITHUB SAYS TOO MANY REQUESTS. TRY AGAIN IN AN HOUR.";
        return "GITHUB ANSWERED " + code + ".";
    }

    static String netError(Throwable t) {
        return t instanceof java.net.UnknownHostException || t instanceof java.net.ConnectException ? "NO INTERNET, OR GITHUB IS DOWN."
                : t instanceof java.net.SocketTimeoutException ? "GITHUB TOOK TOO LONG." : "COULD NOT REACH GITHUB.";
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder(b.length * 2);
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }
}
