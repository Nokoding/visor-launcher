package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * 1.11: Voice Monkey, API v3 (voicemonkey.io/docs/api). Starts the flow that asks and reads, finds the flow by its name and
 * reads what is left this month. The token goes in a header, over HTTPS only, and is never part of any text made here. Pure
 * Java. Written from the public documentation, not tried with a real account.
 */
final class AlexaClient {
    static final String BASE = "https://api-v3.voicemonkey.io";
    static final String V_ASK = "DISCORD_ASK", V_TEXT = "DISCORD_TEXT";
    /** OK. RETRY: try again soon. WAIT: not before until. SETUP: the user has to do something. */
    static final int OK = 0, RETRY = 1, WAIT = 2, SETUP = 3;
    private static final int TIMEOUT_MS = 15_000, MAX_BYTES = 64 * 1024;

    static final class Answer {
        final int result;
        final String words;
        /** Wall clock for WAIT, else 0. */
        final long until;
        /** The flow's number, from flow(). */
        String ref = "";
        Answer(int result, String words, long until) {
            this.result = result;
            this.words = words;
            this.until = until;
        }
    }

    private final String base, token;

    AlexaClient(String base, String token) {
        this.base = base;
        this.token = token;
    }

    /** A token as pasted: one word of ordinary signs, or "". */
    static String token(String pasted) {
        String t = pasted == null ? "" : pasted.trim();
        return t.matches("[A-Za-z0-9_.~+/=-]{8,512}") ? t : "";
    }

    Answer start(String ref, String[] said, long now) {
        String body;
        try {
            body = new JSONObject().put("flow", ref).put("var-" + V_ASK, said[0]).put("var-" + V_TEXT, said[1]).toString();
        } catch (JSONException e) {
            return new Answer(SETUP, "THE MESSAGE COULD NOT BE PACKED", 0);
        }
        Http.Reply r = call("POST", "/flow", body);
        return r.status == 200 ? new Answer(OK, "SENT TO ALEXA", 0) : why(r, now);
    }

    /** The first switched on flow with DISCORD in its name. */
    Answer flow(long now) {
        Http.Reply r = call("GET", "/flows", null);
        if (r.status != 200) return why(r, now);
        JSONArray a = json(r.body).optJSONArray("data");
        boolean off = false;
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject f = a.optJSONObject(i);
            String ref = f == null ? "" : f.optString("requestRef", "");
            if (!ref.matches("[A-Za-z0-9_-]{1,32}") || !f.optString("name", "").toUpperCase(Locale.ROOT).contains("DISCORD")) continue;
            if (!f.optBoolean("isEnabled", true)) { off = true; continue; }
            Answer out = new Answer(OK, "FLOW FOUND", 0);
            out.ref = ref;
            return out;
        }
        return new Answer(SETUP, off ? "THE DISCORD FLOW IS SWITCHED OFF IN VOICE MONKEY" : "THE TOKEN WORKS, BUT THERE IS NO FLOW WITH DISCORD IN ITS NAME", 0);
    }

    /** "143 OF 200 LEFT THIS MONTH", or "" when it cannot be told. */
    String left() {
        Http.Reply r = call("GET", "/usage", null);
        JSONObject d = r.status == 200 ? json(r.body).optJSONObject("data") : null;
        if (d == null) return "";
        if (d.isNull("limit")) return "NO MONTHLY LIMIT";
        int limit = d.optInt("limit", -1), left = d.optInt("remaining", -1);
        return limit < 0 || left < 0 ? "" : left + " OF " + limit + " LEFT THIS MONTH";
    }

    static Answer why(Http.Reply r, long now) {
        if (!r.answered()) return new Answer(RETRY, "VOICE MONKEY DID NOT ANSWER. IS THE PHONE ONLINE?", 0);
        JSONObject o = json(r.body);
        String e = o.optString("error", "");
        if (r.status == 429) {
            boolean month = e.startsWith("MONTHLY");
            long until = time(o.optString(month ? "periodEnd" : "lockoutUntil", e.startsWith("THROTTLED:") ? e.substring(10) : ""));
            if (until <= now) until = now + (month ? 6 * 3_600_000L : 5 * 60_000L);
            return new Answer(WAIT, month ? "THE MONTHLY LIMIT IS USED UP" : "VOICE MONKEY ASKS FOR A BREAK", until);
        }
        if (r.status == 401) return new Answer(SETUP, "VOICE MONKEY DOES NOT KNOW THIS TOKEN. PASTE A NEW ONE", 0);
        if (e.equals("FLOW_NOT_FOUND")) return new Answer(SETUP, "THE DISCORD FLOW IS GONE. TAP CHECK", 0);
        if (e.equals("FLOW_DISABLED")) return new Answer(SETUP, "THE DISCORD FLOW IS SWITCHED OFF IN VOICE MONKEY", 0);
        if (r.status >= 500) return new Answer(RETRY, "VOICE MONKEY COULD NOT REACH ALEXA", 0);
        return new Answer(SETUP, "VOICE MONKEY SAID NO: " + (e.matches("[A-Z_]{3,40}") ? e.replace('_', ' ') : String.valueOf(r.status)), 0);
    }

    private static long time(String iso) {
        try {
            return Instant.parse(iso.trim()).toEpochMilli();
        } catch (DateTimeParseException e) {
            return 0;
        }
    }

    private static JSONObject json(String s) {
        try {
            return new JSONObject(s);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private Http.Reply call(String method, String path, String json) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) java.net.URI.create(base + path).toURL().openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setInstanceFollowRedirects(false);   // the token must not follow one
            c.setUseCaches(false);
            c.setRequestMethod(method);
            c.setRequestProperty("Authorization", "Bearer " + token);
            if (json != null) {
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setFixedLengthStreamingMode(body.length);
                c.setRequestProperty("Content-Type", Http.JSON_TYPE);
                try (OutputStream os = c.getOutputStream()) { os.write(body); }
            }
            int code = c.getResponseCode();
            return new Http.Reply(code, read(code >= 400 ? c.getErrorStream() : c.getInputStream()));
        } catch (IOException | RuntimeException e) {
            return new Http.Reply(-1, "");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream i = in) {
            byte[] buf = new byte[2048];
            int n;
            while (out.size() < MAX_BYTES && (n = i.read(buf)) > 0) out.write(buf, 0, n);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
}
