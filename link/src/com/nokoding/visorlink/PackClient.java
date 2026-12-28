package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;

/**
 * The phone's calls to the TV's /packs routes (docs/packs-protocol.md). Blocking, so call it from a worker thread. Never
 * throws. No Android classes, so the JVM tests run it against a local test server. Like the other calls it does not check
 * that the host is a private address: the screen does that with Address.isPrivateHost before it calls.
 */
final class PackClient {
    static final int CONNECT_MS = 3000, READ_MS = 20000, MAX_REPLY = 256 * 1024;
    /** 1.5: the TV unpacks a zip before it answers. */
    static final int ZIP_READ_MS = 120000;

    /** Called with the bytes sent so far for one file. Return false to cancel. */
    interface Progress {
        boolean onBytes(long sent, long total);
    }

    /**
     * The TV answers 429 when one sender makes more than 10 requests a second, and a preset with many files does that
     * (found by the interop run against the real Deck receiver). So every pack request waits its turn: at most this many
     * request starts in any 1.1 seconds, for the whole app. 0 switches pacing off (the JVM tests do that).
     * 1.2: the budget is shared with the note lane (RateWindow). A note start is written down and never waits, so notes are
     * never held back by packs, and the next pack start makes room for the notes that went out.
     */
    static volatile int perWindow = 8;
    static final long WINDOW_MS = 1100;
    private static RateWindow rate;
    private static int rateFor = -1;

    private static synchronized RateWindow rate() {
        int n = perWindow;
        if (rate == null || rateFor != n) {
            rate = new RateWindow(n, WINDOW_MS);
            rateFor = n;
        }
        return rate;
    }

    /** Blocks until a pack request may start. Returns false if the thread was interrupted. */
    static boolean pace() {
        long wait = rate().packStart(System.currentTimeMillis());
        if (wait > 0) {
            try { Thread.sleep(wait); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return false; }
        }
        return true;
    }

    /** The note lane calls this when a note request starts. It only counts, it never waits. */
    static void noteStarted() {
        rate().noteStart(System.currentTimeMillis());
    }

    private final String host, token;
    private final int port;

    PackClient(String host, int port, String token) {
        this.host = host;
        this.port = port;
        this.token = token;
    }

    private String url(String path) { return Address.url(host, port, path); }

    /** GET /packs: the answer and, when it parsed, the TV set. */
    static final class StateResult {
        PackReply reply = PackReply.none();
        TvState tv;
    }

    StateResult state() {
        StateResult s = new StateResult();
        s.reply = call("GET", "/packs", null, null, null, null);
        if (s.reply.ok()) s.tv = TvState.parse(s.reply.body);
        return s;
    }

    PackReply putPreset(String id, String name) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("name", name);
            return call("PUT", "/packs/" + id, o.toString(), null, null, null);
        } catch (JSONException e) {
            return PackReply.none();
        }
    }

    PackReply putFile(String id, String slot, String ext, File f, Progress p) {
        return call("PUT", "/packs/" + id + "/" + slot, null, ext, f, p);
    }

    /** 1.5: PUT /zip, a whole pack zip. kind is ZipPeek's. */
    PackReply putZip(File f, String name, String kind, boolean use, Progress p) {
        String encoded;
        try {
            encoded = java.net.URLEncoder.encode(name, "UTF-8");
        } catch (java.io.UnsupportedEncodingException impossible) {
            return PackReply.none();
        }
        String[] headers = {"X-Zip-Name", encoded, "X-Zip-Kind", kind, "X-Zip-Use", use ? "1" : "0"};
        return call("PUT", "/zip", null, null, f, p, headers, ZIP_READ_MS);
    }

    PackReply deleteSlot(String id, String slot) { return call("DELETE", "/packs/" + id + "/" + slot, null, null, null, null); }

    PackReply deletePreset(String id, boolean force) {
        return call(force ? "DELETE!" : "DELETE", "/packs/" + id, null, null, null, null);
    }

    PackReply favorite(String id, boolean fav) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("favorite", fav);
            return call("POST", "/packs/" + id + "/favorite", o.toString(), null, null, null);
        } catch (JSONException e) {
            return PackReply.none();
        }
    }

    PackReply activate(String id) { return call("POST", "/packs/" + id + "/activate", "{}", null, null, null); }

    /** 1.15: the packs made from zips. what is "activate" or "deactivate". The id must be one GET /packs listed. */
    PackReply zipAction(String id, String what) {
        return TvState.zipId(id) ? call("POST", "/packs/zips/" + id + "/" + what, "{}", null, null, null) : PackReply.none();
    }

    PackReply deleteZip(String id) {
        return TvState.zipId(id) ? call("DELETE", "/packs/zips/" + id, null, null, null, null) : PackReply.none();
    }

    PackReply deactivate() { return call("POST", "/packs/deactivate", "{}", null, null, null); }

    /**
     * One request. method "DELETE!" means DELETE with X-Pack-Force. jsonBody or file may be given (not both). A 429 is
     * tried once more after a second, because the TV allows 10 requests a second (the file is read again from the start).
     */
    private PackReply call(String method, String path, String jsonBody, String ext, File file, Progress progress) {
        return call(method, path, jsonBody, ext, file, progress, null, READ_MS);
    }

    private PackReply call(String method, String path, String jsonBody, String ext, File file, Progress progress,
            String[] headers, int readMs) {
        PackReply r = once(method, path, jsonBody, ext, file, progress, headers, readMs);
        if (r.status == 429) {
            try { Thread.sleep(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return r; }
            r = once(method, path, jsonBody, ext, file, progress, headers, readMs);
        }
        return r;
    }

    private PackReply once(String method, String path, String jsonBody, String ext, File file, Progress progress,
            String[] headers, int readMs) {
        String u = url(path);
        String t = Token.headerValue(token);
        if (u == null || t == null) return PackReply.none();
        if (!pace()) return PackReply.none();
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) java.net.URI.create(u).toURL().openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(CONNECT_MS);
            c.setReadTimeout(readMs);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            boolean force = method.equals("DELETE!");
            c.setRequestMethod(force ? "DELETE" : method);
            c.setRequestProperty(Token.HEADER, t);
            c.setRequestProperty(Http.APP_HEADER, Http.APP_VERSION);
            if (force) c.setRequestProperty("X-Pack-Force", "1");
            if (headers != null) for (int i = 0; i + 1 < headers.length; i += 2) c.setRequestProperty(headers[i], headers[i + 1]);
            long total = 0;
            if (file != null) {
                total = file.length();
                c.setRequestProperty("X-Pack-Ext", ext == null ? "" : ext);
                c.setRequestProperty("Content-Type", "application/octet-stream");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(total);
            } else if (jsonBody != null) {
                byte[] b = jsonBody.getBytes(StandardCharsets.UTF_8);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(b.length);
                OutputStream os = c.getOutputStream();
                try { os.write(b); } finally { os.close(); }
            }
            if (file != null) {
                boolean cancelled = false;
                try {
                    OutputStream os = c.getOutputStream();
                    InputStream in = new FileInputStream(file);
                    try {
                        byte[] buf = new byte[16 * 1024];
                        long sent = 0;
                        int n;
                        if (progress != null && !progress.onBytes(0, total)) cancelled = true;
                        while (!cancelled && (n = in.read(buf)) > 0) {
                            os.write(buf, 0, n);
                            sent += n;
                            if (progress != null && !progress.onBytes(sent, total)) cancelled = true;
                        }
                    } finally {
                        in.close();
                        if (!cancelled) os.close();
                    }
                } catch (IOException e) {
                    // the TV may have answered early and closed (a refused file): read the answer below if there is one
                }
                if (cancelled) return PackReply.none();
            }
            int code;
            try {
                code = c.getResponseCode();
            } catch (IOException e) {
                return PackReply.none();
            }
            return PackReply.parse(code, readSome(code >= 400 ? c.getErrorStream() : c.getInputStream()));
        } catch (IOException e) {
            return PackReply.none();
        } catch (RuntimeException e) {
            return PackReply.none();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readSome(InputStream in) {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[2048];
            int n;
            while (out.size() < MAX_REPLY && (n = in.read(buf)) > 0) out.write(buf, 0, n);
        } catch (IOException ignored) {
            // the status line already told us what we need
        } finally {
            try { in.close(); } catch (IOException ignored) { /* nothing to do */ }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
