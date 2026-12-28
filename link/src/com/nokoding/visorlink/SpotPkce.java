package com.nokoding.visorlink;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

/** 1.8 Spotify: Spotify's sign in with PKCE (no client secret anywhere). Pure Java. */
final class SpotPkce {
    private SpotPkce() {}

    static final String REDIRECT = "visorlink-spotify://callback";
    static final String SCOPES = "user-read-playback-state user-modify-playback-state";
    static final String AUTHORIZE = "https://accounts.spotify.com/authorize";

    /** 32 hex characters, or "" when it is not one. */
    static String clientId(String pasted) {
        String s = pasted == null ? "" : pasted.trim();
        return s.matches("[0-9a-fA-F]{32}") ? s : "";
    }

    private static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    /** 86 characters for a verifier (64 bytes), 22 for a state (16 bytes). */
    static String random(SecureRandom r, int bytes) {
        byte[] b = new byte[bytes];
        r.nextBytes(b);
        return b64(b);
    }

    static String challenge(String verifier) {
        try {
            return b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static String authorizeUrl(String clientId, String verifier, String state) {
        return AUTHORIZE + "?client_id=" + enc(clientId) + "&response_type=code&redirect_uri=" + enc(REDIRECT)
                + "&scope=" + enc(SCOPES) + "&code_challenge_method=S256&code_challenge=" + challenge(verifier) + "&state=" + enc(state);
    }

    private static String param(String url, String name) {
        int q = url.indexOf('?');
        if (q < 0) return "";
        for (String p : url.substring(q + 1).split("&")) {
            if (p.startsWith(name + "=")) {
                try {
                    return URLDecoder.decode(p.substring(name.length() + 1), "UTF-8");
                } catch (UnsupportedEncodingException | IllegalArgumentException e) {
                    return "";
                }
            }
        }
        return "";
    }

    /** What stands after the question mark of our own callback link, or null when it is another link. A browser or Spotify may
     * put a slash after the host and a # part behind the end, and may change the case of the scheme and host. */
    private static String query(String link) {
        if (link == null || link.length() > 4096) return null;
        int hash = link.indexOf('#');
        String s = hash < 0 ? link : link.substring(0, hash);
        if (!s.regionMatches(true, 0, REDIRECT, 0, REDIRECT.length())) return null;
        String rest = s.substring(REDIRECT.length());
        if (rest.startsWith("/")) rest = rest.substring(1);
        return rest.startsWith("?") ? rest : null;
    }

    /** The code of a callback link, "" when the link is not ours, the state is not the one sent, or Spotify said no. */
    static String code(String link, String state) { return why(link, state).isEmpty() ? param(query(link), "code") : ""; }

    /** Why a callback link has no usable code, in words for the person, "" when it has one. Never holds the code or the state. */
    static String why(String link, String state) {
        String q = query(link);
        if (q == null) return "THE BROWSER CAME BACK WITH A LINK THIS APP DOES NOT KNOW.";
        if (state == null || state.isEmpty() || !state.equals(param(q, "state"))) return "THAT ANSWER BELONGS TO AN OLDER TRY. CLOSE THE BROWSER TAB AND TAP SIGN IN TO SPOTIFY ONCE.";
        String e = plain(param(q, "error"));
        if (e.equals("ACCESS DENIED")) return "SPOTIFY SAYS IT WAS CANCELLED. TAP SIGN IN TO SPOTIFY AND THEN AGREE.";
        if (!param(q, "error").isEmpty()) return "SPOTIFY SAID NO: " + (e.isEmpty() ? "NO REASON GIVEN" : e) + ".";
        return param(q, "code").isEmpty() ? "SPOTIFY SENT NO CODE. TRY AGAIN." : "";
    }

    /** An error word from Spotify made safe to show: letters only, 40 at most. */
    static String plain(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; s != null && i < s.length() && b.length() < 40; i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z') b.append((char) (c - 32));
            else if (c >= 'A' && c <= 'Z') b.append(c);
            else if ((c == '_' || c == ' ') && b.length() > 0) b.append(' ');
        }
        return b.toString().trim();
    }
}
