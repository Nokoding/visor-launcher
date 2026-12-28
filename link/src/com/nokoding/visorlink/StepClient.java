package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.nio.charset.StandardCharsets;

/**
 * 1.14 TV STEPS: the blocking requests. Http cuts an answer at 4 KB and reads text only, and the step list and the report
 * are bigger, so this has its own small reader. No Android classes. Nothing here is logged.
 */
final class StepClient {
    static final int TIMEOUT_MS = 8000;
    static final int MAX_JSON = 128 * 1024;
    static final long MAX_FILE = 16L * 1024 * 1024;

    /** Why a request gave nothing. */
    static final String OFFLINE = "offline", UNPAIRED = "unpaired", OLD_DECK = "olddeck", REFUSED = "refused";

    static final class Fail extends Exception {
        private static final long serialVersionUID = 1L;
        final String kind, code;

        Fail(String kind, String code, String words) {
            super(words);
            this.kind = kind;
            this.code = code;
        }
    }

    private final String base, token;

    /** base is http://host:port, token the pairing token. */
    StepClient(String base, String token) {
        this.base = base;
        this.token = token;
    }

    String token() {
        return token;
    }

    Steps.Board board() throws Fail {
        try {
            return Steps.board(ask("GET", "/steps"));
        } catch (JSONException e) {
            throw garbled();
        }
    }

    /** POST /steps/id. Returns the run id. */
    String start(String id) throws Fail {
        if (!Steps.idOk(id)) throw new Fail(REFUSED, "nostep", "THE TV DOES NOT KNOW THIS STEP");
        try {
            return new JSONObject(ask("POST", "/steps/" + id)).getString("run");
        } catch (JSONException e) {
            throw garbled();
        }
    }

    Steps.Run run(String run) throws Fail {
        try {
            return Steps.run(ask("GET", "/steps/run/" + part(run)));
        } catch (JSONException e) {
            throw garbled();
        }
    }

    Steps.Allow allow() throws Fail {
        try {
            return Steps.allow(ask("POST", "/steps/allow"));
        } catch (JSONException e) {
            throw garbled();
        }
    }

    Steps.Allow allowState(String id) throws Fail {
        try {
            return Steps.allow(ask("GET", "/steps/allow/" + part(id)));
        } catch (JSONException e) {
            throw garbled();
        }
    }

    Steps.Guide guide() throws Fail {
        try {
            return Steps.guide(ask("GET", "/steps/setup"));
        } catch (JSONException e) {
            throw garbled();
        }
    }

    /** The guide's big button. */
    void guideDo(String act) throws Fail {
        if (!Steps.idOk(act)) throw new Fail(REFUSED, "nostep", "THE TV DOES NOT KNOW THIS STEP");
        ask("POST", "/steps/setup/" + act);
    }

    /** Copies the file of a run into out. A half file is removed. */
    void file(String run, File out) throws Fail {
        HttpURLConnection c = null;
        boolean whole = false;
        try {
            c = open("GET", "/steps/run/" + part(run) + "/file");
            int code = c.getResponseCode();
            if (code != 200) throw fail(code, read(c.getErrorStream()));
            long want = c.getContentLengthLong();
            if (want > MAX_FILE) throw new Fail(REFUSED, "big", "THE FILE IS TOO BIG");
            long got = 0;
            InputStream in = c.getInputStream();
            try {
                OutputStream os = new FileOutputStream(out);
                try {
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        got += n;
                        if (got > MAX_FILE) throw new Fail(REFUSED, "big", "THE FILE IS TOO BIG");
                        os.write(buf, 0, n);
                    }
                } finally {
                    os.close();
                }
            } finally {
                in.close();
            }
            if (want >= 0 && got != want) throw new Fail(OFFLINE, "cut", "THE FILE DID NOT ARRIVE WHOLE");
            whole = true;
        } catch (IOException | RuntimeException e) {
            throw new Fail(OFFLINE, "cut", "THE FILE DID NOT ARRIVE WHOLE");
        } finally {
            if (c != null) c.disconnect();
            if (!whole) out.delete();
        }
    }

    /** A run or request id from the TV goes into a path only when it is plain. */
    private static String part(String id) throws Fail {
        if (!Steps.idOk(id)) throw new Fail(REFUSED, "gone", "THE TV NO LONGER HAS THIS");
        return id;
    }

    private static Fail garbled() {
        return new Fail(REFUSED, "garbled", "THE TV SENT SOMETHING THIS APP DOES NOT UNDERSTAND");
    }

    private HttpURLConnection open(String method, String path) throws IOException {
        HttpURLConnection c = (HttpURLConnection) java.net.URI.create(base + path).toURL().openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(TIMEOUT_MS);
        c.setReadTimeout(TIMEOUT_MS);
        c.setInstanceFollowRedirects(false);
        c.setUseCaches(false);
        c.setRequestMethod(method);
        c.setRequestProperty(Token.HEADER, token);
        c.setRequestProperty(Http.APP_HEADER, Http.APP_VERSION);
        if ("POST".equals(method)) {
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(0);
        }
        return c;
    }

    private String ask(String method, String path) throws Fail {
        HttpURLConnection c = null;
        try {
            c = open(method, path);
            if ("POST".equals(method)) c.getOutputStream().close();
            int code = c.getResponseCode();
            String body = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code < 200 || code >= 300) throw fail(code, body);
            return body;
        } catch (IOException | RuntimeException e) {
            throw new Fail(OFFLINE, "", "THE TV DOES NOT ANSWER");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static Fail fail(int status, String body) {
        String error = "", code = "";
        int wait = 0;
        try {
            JSONObject o = new JSONObject(body);
            error = o.optString("error");
            code = o.optString("code");
            wait = o.optInt("wait");
        } catch (JSONException ignored) {
            // the status says enough
        }
        if (status == 401) return new Fail(UNPAIRED, "unpaired", "THIS PHONE IS NOT PAIRED WITH THE TV ANY MORE");
        if (status == 404 && "no such route".equals(error)) return new Fail(OLD_DECK, "olddeck", "UPDATE VISOR TO 2.67");
        if ("wait".equals(code) && wait > 0) return new Fail(REFUSED, code, "WAIT " + wait + " SECONDS, THEN TRY AGAIN");
        if (error.isEmpty()) return new Fail(REFUSED, code, "TV ERROR " + status);
        return new Fail(REFUSED, code, error.length() > 160 ? error.substring(0, 160) : error);
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                if (out.size() + n > MAX_JSON) throw new IOException("too long");
                out.write(buf, 0, n);
            }
        } finally {
            in.close();
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
