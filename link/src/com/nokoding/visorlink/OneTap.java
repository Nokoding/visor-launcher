package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * 1.6: ADB TERMINAL's one button. Asks Deck (2.53) over the paired link, waits for the OK on the TV, then pairs and
 * connects. A phone the TV already allowed only asks for the connect port. Pure Java: the adb and Android parts come in
 * through Phone, so the JVM tests run it against Deck's own route code. It never prints the password, the key or the
 * token.
 */
final class OneTap {
    static final int CONNECTED = 0, ASK_FIRST = 1, NOT_PAIRED = 2, NO_TV = 3, OLD_DECK = 4, REFUSED = 5, NEEDS_LAB = 6, FAILED = 7, CANCELLED = 8;

    static final String OLD = "NEEDS VISOR 2.67, THE TV HAS AN OLDER ONE";
    static final String PAIR_FIRST = "PAIR THIS PHONE WITH VISOR FIRST (VISOR LINK HOME, PAIR)";
    static final String GONE = "THE TV IS NOT ANSWERING. CHECK IT IS ON, ON THIS NETWORK, AND PHONE LINK IS ON";

    private static final int QUICK_MS = 8000, PORT_MS = 25000;
    static final int POLLS = 160, MISSES = 5;

    /** What the button needs from the phone. All calls block. */
    interface Phone {
        String publicKey() throws Exception;
        String checkCode() throws Exception;
        String name();
        byte[] decrypt(byte[] data) throws Exception;
        /** Pairing needs Android 12. */
        boolean canPair();
        boolean pair(String host, int port, String password);
        boolean connect(String host, int port);
        /** The port the TV announces under this pairing name, 0 when none is found. */
        int findPairPort(String service);
        /** The TV's connect port from its own announcement, 0 when none is found. */
        int findConnectPort(String host);
        void say(String line);
        boolean cancelled();
        void sleep(long ms);
    }

    static final class Outcome {
        final int result;
        final String words;
        Outcome(int result, String words) { this.result = result; this.words = words; }
    }

    private final String host, token;
    private final int port;
    private final Phone phone;

    OneTap(String host, int port, String token, Phone phone) {
        this.host = host;
        this.port = port;
        this.token = token;
        this.phone = phone;
    }

    /** mayAsk false: only try the remembered way, so opening the screen never puts a card on the TV. */
    Outcome run(boolean mayAsk) {
        if (Token.headerValue(token) == null || Address.url(host, port, "/adb/port") == null) return out(NOT_PAIRED, PAIR_FIRST);
        try {
            Outcome o = remembered();
            if (o != null) return o;
            if (!mayAsk) return out(ASK_FIRST, "TAP CONNECT. THE TV WILL ASK ONCE");
            return ask();
        } catch (Exception e) {
            return out(FAILED, "SOMETHING WENT WRONG ON THIS PHONE (" + e.getClass().getSimpleName() + ")");
        }
    }

    /** The answer for an allowed phone, or null when the TV has to be asked. */
    private Outcome remembered() {
        Http.Reply r = call("GET", "/adb/port", null, PORT_MS);
        if (!r.answered()) return out(NO_TV, GONE);
        if (r.status == 401) return out(NOT_PAIRED, PAIR_FIRST);
        JSONObject o = json(r.body);
        String code = o.optString("code", "");
        if (r.status == 404) return "unknown".equals(code) ? null : out(OLD_DECK, OLD);
        if (r.status == 200) {
            int p = portOf(o.opt("port"));
            // no connection here usually means Android forgot this phone: ask again
            return p > 0 && phone.connect(host, p) ? out(CONNECTED, "CONNECTED") : null;
        }
        if (r.status == 503 && "noadb".equals(code)) {
            int p = phone.findConnectPort(host);
            if (p > 0 && phone.connect(host, p)) return out(CONNECTED, "CONNECTED");
            return out(NEEDS_LAB, o.optString("error", ""));
        }
        if (r.status == 503) return out(NEEDS_LAB, o.optString("error", ""));
        return out(FAILED, "THE TV ANSWERED " + r.status);
    }

    private Outcome ask() throws Exception {
        // STOP while the remembered way ran: no card goes to the TV after that
        if (phone.cancelled()) return out(CANCELLED, "STOPPED");
        if (!phone.canPair()) return out(FAILED, "THE ONE TAP NEEDS ANDROID 12 OR NEWER ON THIS PHONE. SEE BY HAND BELOW");
        JSONObject body = new JSONObject();
        body.put("v", 1);
        body.put("key", phone.publicKey());
        body.put("name", phone.name());
        Http.Reply r = call("POST", "/adb/pair", body.toString(), QUICK_MS);
        if (!r.answered()) return out(NO_TV, GONE);
        JSONObject o = json(r.body);
        if (r.status == 401) return out(NOT_PAIRED, PAIR_FIRST);
        if (r.status == 404) return out(OLD_DECK, OLD);
        if (r.status == 429) return out(FAILED, wait(o));
        if (r.status == 409) return out(FAILED, "THE TV IS BUSY WITH ANOTHER REQUEST. TRY AGAIN IN A MINUTE");
        String id = o.optString("id", "");
        if (r.status != 202 || !id.matches("[0-9a-f]{8,64}")) return out(FAILED, "THE TV ANSWERED " + r.status);
        phone.say("[LOOK AT THE TV. PRESS OK ON ITS REMOTE. THE TV MUST SHOW THE CODE " + phone.checkCode() + "]");
        int misses = 0;
        for (int i = 0; i < POLLS; i++) {
            if (phone.cancelled()) return out(CANCELLED, "STOPPED");
            phone.sleep(1000);
            Http.Reply p = call("GET", "/adb/pair/" + id, null, QUICK_MS);
            if (p.status != 200) {
                if (++misses > MISSES || p.status == 404 || p.status == 401) return out(FAILED, p.answered() ? "THE TV DROPPED THE REQUEST" : GONE);
                continue;
            }
            misses = 0;
            JSONObject s = json(p.body);
            String state = s.optString("state", "");
            if ("waiting".equals(state)) continue;
            if ("refused".equals(state)) return out(REFUSED, "THE TV SAID NO");
            if ("failed".equals(state)) {
                String code = s.optString("code", "");
                return out("noadb".equals(code) || "wifioff".equals(code) ? NEEDS_LAB : FAILED, s.optString("why", "THE TV COULD NOT DO IT"));
            }
            if ("ready".equals(state)) return pairAndConnect(id, s);
            return out(FAILED, "THE TV ANSWERED SOMETHING UNKNOWN");
        }
        return out(FAILED, "THE TV TOOK TOO LONG");
    }

    private Outcome pairAndConnect(String id, JSONObject s) throws Exception {
        String service = s.optString("service", "");
        int connect = portOf(s.opt("connect")), pair = portOf(s.opt("pair"));
        if (!service.startsWith("deck-") || connect == 0) return out(FAILED, "THE TV ANSWERED SOMETHING UNKNOWN");
        byte[] password = phone.decrypt(Base64.getDecoder().decode(s.optString("secret", "")));
        phone.say("[ALLOWED. PAIRING]");
        if (pair == 0) pair = phone.findPairPort(service);
        boolean ok = pair > 0 && phone.pair(host, pair, new String(password, StandardCharsets.US_ASCII));
        java.util.Arrays.fill(password, (byte) 0);
        // the TV closes its pairing window on this
        call("POST", "/adb/pair/" + id + "/done", "{\"ok\":" + ok + "}", QUICK_MS);
        if (!ok) return out(FAILED, pair == 0 ? "THE TV'S PAIRING PORT WAS NOT FOUND. TRY AGAIN" : "PAIRING FAILED. TRY AGAIN");
        for (int i = 0; i < 3; i++) {
            if (i > 0) phone.sleep(1000);
            if (phone.connect(host, connect)) return out(CONNECTED, "CONNECTED");
        }
        return out(FAILED, "PAIRED, BUT THE CONNECTION FAILED. TAP CONNECT AGAIN");
    }

    /** OPEN IT ON THE TV: the TV shows its ADB LAB. True when it said yes. */
    boolean openLab() {
        return call("POST", "/adb/lab", "{}", QUICK_MS).status == 200;
    }

    private Http.Reply call(String method, String path, String body, int ms) {
        return Http.call(method, Address.url(host, port, path), token, body, ms);
    }

    private static String wait(JSONObject o) {
        int s = o.optInt("wait", 60);
        String t = s > 90 ? ((s + 59) / 60) + " MINUTES" : s + " SECONDS";
        return "THE TV ASKS YOU TO WAIT " + t + " BEFORE ASKING AGAIN";
    }

    private static int portOf(Object v) {
        if (!(v instanceof Integer)) return 0;
        int p = (Integer) v;
        return p > 0 && p < 65536 ? p : 0;
    }

    private static JSONObject json(String s) {
        try {
            return new JSONObject(s == null ? "" : s);
        } catch (JSONException e) {
            return new JSONObject();
        }
    }

    private static Outcome out(int result, String words) { return new Outcome(result, words); }
}
