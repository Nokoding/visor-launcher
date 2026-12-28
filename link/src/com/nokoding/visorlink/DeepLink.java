package com.nokoding.visorlink;

import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.net.URLDecoder;
import java.util.HashMap;
import java.util.Map;

/**
 * Reads the QR link the TV shows: visorlink://pair?h=192.168.1.50&amp;p=8765&amp;c=123456&amp;n=Living%20room
 * h is the host, p the port, c the 6 digit code, n the TV name. Bad or missing parts never throw.
 * The result says what is usable and why not. Pure Java, so the JVM tests run it.
 */
final class DeepLink {
    static final String SCHEME = "visorlink";
    static final String HOST = "pair";
    static final int MAX_NAME = 40;
    static final int MAX_LINK = 2000;

    /** Why a link is not usable. NONE means host and port are good. */
    static final int NONE = 0;
    static final int NOT_OURS = 1;
    static final int BAD_HOST = 2;
    static final int BAD_PORT = 3;

    int problem = NONE;
    String host = "";
    int port = Address.DEFAULT_PORT;
    /** The code exactly as given when it is 6 digits, otherwise the empty string. */
    String code = "";
    String name = "";

    private DeepLink() {}

    /** True when the link has a good host and port and a good code, so the app can pair at once. */
    boolean canPair() {
        return problem == NONE && !code.isEmpty();
    }

    /** Never returns null and never throws. A null or odd string gives problem NOT_OURS. */
    static DeepLink parse(String link) {
        DeepLink d = new DeepLink();
        if (link == null || link.length() > MAX_LINK) { d.problem = NOT_OURS; return d; }
        URI u;
        try {
            u = new URI(link.trim());
        } catch (java.net.URISyntaxException | RuntimeException e) {
            d.problem = NOT_OURS;
            return d;
        }
        String scheme = u.getScheme();
        String host = u.getHost();
        if (scheme == null || !SCHEME.equalsIgnoreCase(scheme) || host == null || !HOST.equalsIgnoreCase(host)) {
            d.problem = NOT_OURS;
            return d;
        }
        Map<String, String> q = query(u.getRawQuery());

        String h = Address.cleanHost(q.get("h"));
        if (h.isEmpty() || !Address.isPrivateHost(h)) { d.problem = BAD_HOST; return d; }
        d.host = h;

        String p = q.get("p");
        if (p != null && !p.trim().isEmpty()) {
            int port = Address.parsePort(p, -1);
            if (port < 0) { d.problem = BAD_PORT; return d; }
            d.port = port;
        }

        String c = Code.normalize(q.get("c"));
        d.code = Code.valid(c) ? c : "";

        d.name = cleanName(q.get("n"));
        return d;
    }

    /** Drops control characters and cuts to MAX_NAME without splitting a surrogate pair. */
    static String cleanName(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7f) sb.append(' '); else sb.append(c);
        }
        return Payload.cap(sb.toString().trim(), MAX_NAME).trim();
    }

    /** Splits "a=1&amp;b=2" into decoded pairs. The first value of a repeated name wins. */
    private static Map<String, String> query(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null) return m;
        String[] parts = raw.split("&", -1);
        for (String part : parts) {
            if (part.isEmpty()) continue;
            int eq = part.indexOf('=');
            String k = eq < 0 ? part : part.substring(0, eq);
            String v = eq < 0 ? "" : part.substring(eq + 1);
            k = decode(k);
            v = decode(v);
            if (k != null && v != null && !m.containsKey(k)) m.put(k, v);
        }
        return m;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return null;
        }
    }
}
