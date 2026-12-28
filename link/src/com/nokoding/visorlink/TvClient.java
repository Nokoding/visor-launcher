package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

/** The three calls the phone makes to the TV: POST /pair, GET /ping, POST /note. Blocking, never throws. */
final class TvClient {
    static final int MAX_NAME = 60;

    private TvClient() {}

    /** The outcome of a pairing try. token is set only when result is PAIRED. */
    static final class PairOutcome {
        final String result;
        final String token;
        PairOutcome(String result, String token) { this.result = result; this.token = token; }
    }

    /** {"v":1,"code":"123456","name":"Galaxy A15"} */
    static String pairBody(String code, String name) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("code", Code.normalize(code));
            o.put("name", Payload.cap(name, MAX_NAME));
            return o.toString();
        } catch (JSONException e) {
            throw new IllegalStateException(e); // only thrown for NaN numbers, which we never put
        }
    }

    /**
     * POST /pair. The pairing request carries no token header. This class does not check that the
     * host is a private address (the JVM test talks to 127.0.0.1): the screen checks with
     * Address.isPrivateHost before it calls.
     */
    static PairOutcome pair(String host, int port, String code, String name, int timeoutMs) {
        if (!Code.valid(code)) return new PairOutcome(LinkResult.BAD_CODE, null);
        String url = Address.url(host, port, "/pair");
        if (url == null) return new PairOutcome(LinkResult.BAD_ADDRESS, null);
        Http.Reply r = Http.call("POST", url, null, pairBody(code, name), timeoutMs);
        if (!r.answered()) return new PairOutcome(LinkResult.TV_NOT_FOUND, null);
        String result = LinkResult.fromPair(r.status);
        if (!LinkResult.PAIRED.equals(result)) return new PairOutcome(result, null);
        String token = tokenFrom(r.body);
        if (token == null) return new PairOutcome(LinkResult.BAD_ANSWER, null);
        return new PairOutcome(LinkResult.PAIRED, token);
    }

    /** The "token" member of the 200 answer, or null when it is missing or not 64 lowercase hex characters. */
    static String tokenFrom(String body) {
        if (body == null) return null;
        try {
            Object t = new JSONObject(body).opt("token");
            return t instanceof String && Token.valid((String) t) ? (String) t : null;
        } catch (JSONException e) {
            return null;
        }
    }

    /** GET /ping with the token. PAIRED, UNPAIRED (401), TV NOT FOUND or TV ERROR n. */
    static String ping(String host, int port, String token, int timeoutMs) {
        String t = Token.headerValue(token);
        if (t == null) return LinkResult.NOT_PAIRED;
        String url = Address.url(host, port, "/ping");
        if (url == null) return LinkResult.TV_NOT_FOUND;
        Http.Reply r = Http.call("GET", url, t, null, timeoutMs);
        return r.answered() ? LinkResult.fromPing(r.status) : LinkResult.TV_NOT_FOUND;
    }

    /** POST /note with the token. SENT, UNPAIRED (401), TV NOT FOUND or TV ERROR n. */
    static String note(String host, int port, String token, String json, int timeoutMs) {
        String t = Token.headerValue(token);
        if (t == null) return LinkResult.NOT_PAIRED;
        String url = Address.noteUrl(host, port);
        if (url == null) return LinkResult.TV_NOT_FOUND;
        Http.Reply r = Http.call("POST", url, t, json, timeoutMs);
        return r.answered() ? LinkResult.fromNote(r.status) : LinkResult.TV_NOT_FOUND;
    }
}
