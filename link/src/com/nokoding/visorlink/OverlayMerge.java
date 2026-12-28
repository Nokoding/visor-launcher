package com.nokoding.visorlink;

/**
 * Android keeps every enabled accessibility service in ONE setting, enabled_accessibility_services, a colon separated
 * list. Writing only Deck's name would switch off every other service (a remote app, TalkBack). So the overlay step
 * reads the list, adds Deck's entry and writes it back. This is the same logic as deck/tools/enable-ps-overlay.sh.
 * Pure Java.
 */
final class OverlayMerge {
    static final String PKG = "com.nokoding.deck";
    static final String SERVICE = PKG + "/" + PKG + ".PsService";
    static final String SHORT = PKG + "/.PsService";
    static final String KEY = "enabled_accessibility_services";

    private OverlayMerge() {}

    /** Keeps real entries only: drops blanks, "null", spaces and repeats, keeps the order. */
    static String clean(String list) {
        if (list == null) return "";
        StringBuilder out = new StringBuilder();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String e : list.split(":", -1)) {
            String x = e.replaceAll("\\s", "");
            if (x.isEmpty() || x.equals("null") || !seen.add(x)) continue;
            if (out.length() > 0) out.append(':');
            out.append(x);
        }
        return out.toString();
    }

    static boolean hasDeck(String list) {
        for (String e : clean(list).split(":")) {
            if (e.equals(SERVICE) || e.equals(SHORT)) return true;
        }
        return false;
    }

    /** The list with Deck's entry added at the end, or the same list when it is already there. */
    static String withDeck(String list) {
        String c = clean(list);
        if (hasDeck(c)) return c;
        return c.isEmpty() ? SERVICE : c + ":" + SERVICE;
    }

    /** The list without Deck's entry. */
    static String withoutDeck(String list) {
        StringBuilder out = new StringBuilder();
        for (String e : clean(list).split(":")) {
            if (e.isEmpty() || e.equals(SERVICE) || e.equals(SHORT)) continue;
            if (out.length() > 0) out.append(':');
            out.append(e);
        }
        return out.toString();
    }

    /**
     * True when the value only has the characters Deck's own PsSetup.safeValue accepts (letters, digits and . _ / : $ -).
     * The value goes inside single quotes on the TV's shell, so anything else is refused rather than quoted.
     */
    static boolean safe(String v) {
        if (v == null) return false;
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || c == '.' || c == '_' || c == '/' || c == ':' || c == '$' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    /** The shell line that writes the list. Only call it for a value that passed {@link #safe}. */
    static String putCommand(String value) {
        return "settings put secure " + KEY + " '" + value + "'";
    }
}
