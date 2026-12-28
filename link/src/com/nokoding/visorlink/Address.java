package com.nokoding.visorlink;

/** The TV address and port as typed by the user. Pure Java. */
final class Address {
    static final int DEFAULT_PORT = 8765;

    private Address() {}

    /**
     * Cleans a typed address: trims, drops "http://" or "https://", drops a path, drops a trailing
     * ":port". Returns "" when nothing usable is left (spaces inside, or empty).
     */
    static String cleanHost(String raw) {
        if (raw == null) return "";
        String s = raw.trim();
        String low = s.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("http://")) s = s.substring(7);
        else if (low.startsWith("https://")) s = s.substring(8);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        int colon = s.lastIndexOf(':');
        if (colon >= 0 && s.indexOf(':') == colon) s = s.substring(0, colon); // one colon means host:port
        s = s.trim();
        if (s.isEmpty()) return "";
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '.' || c == '-' || c == '_';
            if (!ok) return "";
        }
        return s;
    }

    /** A port typed after the host as "host:port", or -1 when there is none. */
    static int portInHost(String raw) {
        if (raw == null) return -1;
        String s = raw.trim();
        String low = s.toLowerCase(java.util.Locale.ROOT);
        if (low.startsWith("http://")) s = s.substring(7);
        else if (low.startsWith("https://")) s = s.substring(8);
        int slash = s.indexOf('/');
        if (slash >= 0) s = s.substring(0, slash);
        int colon = s.lastIndexOf(':');
        if (colon < 0 || s.indexOf(':') != colon) return -1;
        return parsePort(s.substring(colon + 1), -1);
    }

    /** 1 to 65535, otherwise the fallback. */
    static int parsePort(String raw, int fallback) {
        if (raw == null) return fallback;
        String s = raw.trim();
        if (s.isEmpty() || s.length() > 5) return fallback;
        int v = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return fallback;
            v = v * 10 + (c - '0');
        }
        return v >= 1 && v <= 65535 ? v : fallback;
    }

    /** http://HOST:PORT/PATH (path starts with a slash), or null when the host or port is not usable. */
    static String url(String host, int port, String path) {
        String h = cleanHost(host);
        if (h.isEmpty() || port < 1 || port > 65535 || path == null) return null;
        return "http://" + h + ":" + port + path;
    }

    /** http://HOST:PORT/note, or null when the host is empty. */
    static String noteUrl(String host, int port) {
        return url(host, port, "/note");
    }

    /**
     * True when the host is a private LAN IPv4 address (10.x, 172.16 to 172.31, 192.168.x, 169.254.x)
     * or a local style name: one word with no dots (onn-tv), or ending in .local, .lan, .home,
     * .home.arpa or .internal. A public IP or a normal internet name such as example.com is refused,
     * so a bad link cannot point the phone's notes at a server on the internet. Pure syntax check,
     * nothing is looked up.
     */
    static boolean isPrivateHost(String raw) {
        String h = cleanHost(raw).toLowerCase(java.util.Locale.ROOT);
        if (h.isEmpty() || h.length() > 253) return false;
        int[] ip = ipv4(h);
        if (ip != null) {
            if (ip[0] == 10) return true;
            if (ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31) return true;
            if (ip[0] == 192 && ip[1] == 168) return true;
            return ip[0] == 169 && ip[1] == 254;
        }
        if (looksNumeric(h)) return false; // 1.2.3 or 999.1.1.1: not a name and not a valid address
        if (h.startsWith(".") || h.endsWith(".") || h.startsWith("-") || h.contains("..")) return false;
        if (h.indexOf('.') < 0) return true;
        return h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home")
                || h.endsWith(".home.arpa") || h.endsWith(".internal");
    }

    /** Four numbers 0 to 255 as an array, or null when the text is not a dotted IPv4 address. */
    static int[] ipv4(String h) {
        String[] parts = h.split("\\.", -1);
        if (parts.length != 4) return null;
        int[] out = new int[4];
        for (int i = 0; i < 4; i++) {
            String p = parts[i];
            if (p.isEmpty() || p.length() > 3) return null;
            int v = 0;
            for (int k = 0; k < p.length(); k++) {
                char c = p.charAt(k);
                if (c < '0' || c > '9') return null;
                v = v * 10 + (c - '0');
            }
            if (v > 255) return null;
            out[i] = v;
        }
        return out;
    }

    private static boolean looksNumeric(String h) {
        for (int i = 0; i < h.length(); i++) {
            char c = h.charAt(i);
            if (!((c >= '0' && c <= '9') || c == '.')) return false;
        }
        return true;
    }
}
