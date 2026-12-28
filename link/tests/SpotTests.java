package com.nokoding.visorlink;

import java.security.SecureRandom;

/** 1.8 PC Spotify: the parts of the sign in that need no TV. The hand over to Deck's own code is tested in deck/tests. */
public final class SpotTests {
    private static int pass, fail;

    private static void check(boolean ok, String what) {
        if (ok) pass++;
        else {
            fail++;
            System.out.println("  FAIL: " + what);
        }
    }

    public static void main(String[] args) throws Exception {
        String v = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
        check(SpotPkce.challenge(v).equals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"), "PKCE S256, the RFC 7636 appendix B example");
        SecureRandom r = new SecureRandom();
        String a = SpotPkce.random(r, 64), s = SpotPkce.random(r, 16);
        check(a.length() == 86 && a.matches("[A-Za-z0-9_-]+") && s.length() == 22 && !a.equals(SpotPkce.random(r, 64)), "verifier and state shape");
        String url = SpotPkce.authorizeUrl("0123456789abcdef0123456789ABCDEF", v, s);
        check(url.startsWith(SpotPkce.AUTHORIZE + "?client_id=") && url.contains("code_challenge_method=S256") && url.contains("state=" + s)
                && url.contains("redirect_uri=visorlink-spotify%3A%2F%2Fcallback") && url.contains("scope=user-read-playback-state+user-modify-playback-state&")
                && !url.contains(v) && !url.contains("secret"), "the sign in address: two scopes, the challenge and no verifier");
        check(SpotApp.CLIENT_ID.isEmpty() && SpotApp.pick("").isEmpty() && SpotApp.pick(null).isEmpty(), "no client id is built in");
        check(SpotApp.pick(" 0123456789abcdef0123456789abcdef ").startsWith("0123") && SpotApp.pick("abc").isEmpty(), "a pasted one is used, junk is refused");
        check(SpotPkce.clientId(" 0123456789abcdef0123456789ABCDEF\n").length() == 32 && SpotPkce.clientId("abc").isEmpty()
                && SpotPkce.clientId("g123456789abcdef0123456789abcdef").isEmpty() && SpotPkce.clientId(null).isEmpty(), "client id shape");
        String back = SpotPkce.REDIRECT + "?code=AQD_x-1&state=" + s;
        check(SpotPkce.code(back, s).equals("AQD_x-1"), "the code of our own callback");
        check(SpotPkce.code(back, s + "x").isEmpty() && SpotPkce.code(SpotPkce.REDIRECT + "?code=AQD", s).isEmpty() && SpotPkce.code(back, "").isEmpty(), "a wrong or missing state");
        check(SpotPkce.code("visorlink://pair?code=1&state=" + s, s).isEmpty() && SpotPkce.code(SpotPkce.REDIRECT + "?error=access_denied&state=" + s, s).isEmpty()
                && SpotPkce.code(SpotPkce.REDIRECT + "?code=%zz&state=" + s, s).isEmpty() && SpotPkce.code(null, s).isEmpty(), "other links, a refusal and junk");
        // 1.8.1: what browsers and Spotify do to the link on the way back
        String q = "code=AQD_x-1&state=" + s;
        for (String l : new String[] {"visorlink-spotify://callback/?" + q, "visorlink-spotify://callback?" + q + "#_=_", "visorlink-spotify://callback/?" + q + "#",
                "Visorlink-Spotify://Callback?" + q}) check(SpotPkce.code(l, s).equals("AQD_x-1") && SpotPkce.why(l, s).isEmpty(), "accepted: " + l.replace(s, "STATE"));
        for (String l : new String[] {"visorlink-spotify://callbackx?" + q, "visorlink-spotify://callback/a?" + q, "visorlink-spotify://callback#?" + q, "https://callback/?" + q})
            check(SpotPkce.code(l, s).isEmpty() && SpotPkce.why(l, s).contains("DOES NOT KNOW"), "refused: " + l.replace(s, "STATE"));
        check(SpotPkce.why(back, "other").contains("OLDER TRY") && !SpotPkce.why(back, "other").contains(s), "an old answer says so, without the state");
        check(SpotPkce.why(SpotPkce.REDIRECT + "?error=access_denied&state=" + s, s).contains("CANCELLED")
                && SpotPkce.why(SpotPkce.REDIRECT + "/?error=server_error&state=" + s, s).equals("SPOTIFY SAID NO: SERVER ERROR."), "Spotify's reasons");
        check(SpotPkce.plain("<b>invalid_grant</b>1").equals("BINVALID GRANTB") && SpotPkce.plain(null).isEmpty() && SpotPkce.plain("a".repeat(99)).length() == 40, "reasons are letters only, 40 at most");
        com.sun.net.httpserver.HttpServer h = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        h.createContext("/", x -> {
            String b = new String(x.getRequestBody().readAllBytes());
            boolean good = b.contains("code=good");
            byte[] o = (good ? "{\"refresh_token\":\"" + "r".repeat(40) + "\"}" : "{\"error\":\"invalid_grant\"}").getBytes();
            x.sendResponseHeaders(good ? 200 : 400, o.length);
            x.getResponseBody().write(o);
            x.close();
        });
        h.start();
        String at = "http://127.0.0.1:" + h.getAddress().getPort() + "/";
        String[] ok = SpotLogin.trade(at, "c", "good", "v"), bad = SpotLogin.trade(at, "c", "bad", "v");
        h.stop(0);
        String[] gone = SpotLogin.trade(at, "c", "good", "v");
        check(ok[0].length() == 40 && ok[1].isEmpty() && bad[0].isEmpty() && bad[1].equals("INVALID GRANT 400") && gone[0].isEmpty() && gone[1].startsWith("NO ANSWER"), "the exchange and why it failed");
        check(SpotSeal.code(new byte[]{1, 2, 3}).matches("[0-9A-F]{4} [0-9A-F]{4} [0-9A-F]{4}"), "check code shape");
        check(Knocks.isKnock(new byte[]{'V', 'L', 'K', 'N', 1}, 5) && !Knocks.isKnock(new byte[]{'V', 'L', 'K', 'N', 2}, 5) && !Knocks.isKnock(new byte[8], 4), "the knock is five fixed bytes");
        SpotAsk ask = new SpotAsk();
        ask.arrived(0);
        check(ask.take(1) && !ask.take(2), "an ask is handled once");
        ask.arrived(3);
        check(!ask.pending(3 + SpotAsk.KEEP_MS), "and expires after two minutes");
        java.util.regex.Pattern text = java.util.regex.Pattern.compile("\"(?:[^\"\\\\\n]|\\\\.)*\"");
        boolean named = false;
        java.util.List<java.io.File> all = new java.util.ArrayList<>();
        all.add(new java.io.File(System.getProperty("link.root"), "src/com/nokoding/visorlink"));
        all.add(new java.io.File(System.getProperty("link.root"), "res/values"));
        while (!all.isEmpty()) {
            java.io.File f = all.remove(0);
            if (f.isDirectory()) java.util.Collections.addAll(all, f.listFiles());
            else {
                java.util.regex.Matcher m = text.matcher(new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8));
                while (m.find()) named |= m.group().toUpperCase(java.util.Locale.ROOT).contains("PC SPOTIFY");
            }
        }
        check(!named, "no PC SPOTIFY in any text of Visor Link");
        System.out.println(pass + " passed, " + fail + " failed (Spotify tests)");
        if (fail > 0) System.exit(1);
    }
}
