package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/** 1.8 Spotify: trading the code for the sign in, and the three calls to Deck. Blocking, no Android classes, no log. */
final class SpotLogin {
    private SpotLogin() {}

    static final String TOKEN_URL = "https://accounts.spotify.com/api/token";
    private static final int REPLY_MAX = 16 * 1024, TV_TIMEOUT_MS = 8000;

    /** The refresh token, or "" when Spotify did not give one. url is TOKEN_URL except in tests. */
    static String exchange(String url, String clientId, String code, String verifier) { return trade(url, clientId, code, verifier)[0]; }

    /** 1.8.1: {the refresh token or "", why it failed in words or ""}. The reason never holds a code or a token. */
    static String[] trade(String url, String clientId, String code, String verifier) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) java.net.URI.create(url).toURL().openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setUseCaches(false);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            byte[] form = ("grant_type=authorization_code&code=" + SpotPkce.enc(code) + "&redirect_uri=" + SpotPkce.enc(SpotPkce.REDIRECT)
                    + "&client_id=" + SpotPkce.enc(clientId) + "&code_verifier=" + SpotPkce.enc(verifier)).getBytes(StandardCharsets.UTF_8);
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(form.length);
            try (OutputStream o = c.getOutputStream()) { o.write(form); }
            int status = c.getResponseCode();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = status == 200 ? c.getInputStream() : c.getErrorStream()) {
                byte[] buf = new byte[1024];
                for (int n; in != null && (n = in.read(buf)) > 0; ) {
                    if (b.size() + n > REPLY_MAX) return no("ITS ANSWER WAS TOO LONG");
                    b.write(buf, 0, n);
                }
            }
            String text = new String(b.toByteArray(), StandardCharsets.UTF_8);
            if (status != 200) {
                String word = "";
                try { word = SpotPkce.plain(new JSONObject(text).optString("error", "")); } catch (Exception notJson) { /* the number says enough */ }
                return no((word.isEmpty() ? "" : word + " ") + status);
            }
            String r = new JSONObject(text).optString("refresh_token", "");
            return r.matches("[A-Za-z0-9_.~+/=-]{16,1500}") ? new String[] {r, ""} : no("ITS ANSWER HAD NO SIGN IN");
        } catch (IOException e) {
            return no("NO ANSWER. CHECK THE INTERNET ON THIS PHONE");
        } catch (Exception e) {   // JSONException is checked on Android and unchecked in the test jar
            return no("ITS ANSWER COULD NOT BE READ");
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String[] no(String why) { return new String[] {"", why}; }

    /** What Deck gave for one sign in: the request's id, its key and the check code. error is "" when it worked. */
    static final class Offer {
        final String id, code, error;
        final byte[] key;

        Offer(String id, byte[] key, String error) {
            this.id = id;
            this.key = key;
            this.code = key == null ? "" : SpotSeal.code(key);
            this.error = error;
        }
    }

    static final String NO_TV = "VISOR DID NOT ANSWER. CHECK THAT THE TV IS ON AND PHONE LINK IS ON.",
            UNPAIRED = "THIS PHONE IS NOT PAIRED ANY MORE. PAIR IT AGAIN.",
            OLD_DECK = "THE TV'S VISOR CANNOT TAKE IT. IT NEEDS VISOR 2.67, THE TV HAS AN OLDER ONE.";

    private static String why(Http.Reply r) {
        if (!r.answered()) return NO_TV;
        if (r.status == 401) return UNPAIRED;
        if (r.status == 404) return OLD_DECK;
        if (r.status == 409) return "THE TV IS ASKING SOMEONE ELSE RIGHT NOW. TRY AGAIN IN A MINUTE.";
        if (r.status == 429) return "THE TV SAID NO A MOMENT AGO. WAIT HALF A MINUTE.";
        return "THE TV COULD NOT SHOW THE QUESTION.";
    }

    /** base is http://host:port without a path. */
    static Offer begin(String base, String token) {
        Http.Reply r = Http.call("GET", base + "/spotify/state", token, null, TV_TIMEOUT_MS);
        if (r.status != 200) return new Offer("", null, why(r));
        r = Http.call("POST", base + "/spotify/begin", token, "{}", TV_TIMEOUT_MS);
        if (r.status != 202) return new Offer("", null, why(r));
        try {
            JSONObject o = new JSONObject(r.body);
            String id = o.getString("id");
            if (!id.matches("[0-9a-f]{32}")) return new Offer("", null, OLD_DECK);
            return new Offer(id, Base64.getDecoder().decode(o.getString("key")), "");
        } catch (JSONException | IllegalArgumentException e) {
            return new Offer("", null, OLD_DECK);
        }
    }

    /** "waiting", "ready", "refused", "gone", "done", or "" when the TV did not answer. */
    static String state(String base, String token, String id) {
        Http.Reply r = Http.call("GET", base + "/spotify/begin/" + id, token, null, TV_TIMEOUT_MS);
        if (r.status != 200) return "";
        try {
            return new JSONObject(r.body).optString("state", "");
        } catch (JSONException e) {
            return "";
        }
    }

    /** True when Deck stored it. */
    static boolean send(String base, String token, Offer offer, String clientId, String refresh) {
        try {
            String body = SpotSeal.seal(offer.key, offer.id, clientId, refresh, new SecureRandom());
            return Http.call("POST", base + "/spotify/token", token, body, TV_TIMEOUT_MS).status == 200;
        } catch (GeneralSecurityException | JSONException e) {
            return false;
        }
    }
}
