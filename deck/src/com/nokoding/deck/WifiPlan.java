package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 2.47: the pure half of the Wi Fi name and the network list: reading what `cmd wifi` prints and building the join
 * command. The formats are the ones of Android 14's WifiShellCommand.
 */
final class WifiPlan {
    private WifiPlan() {}

    static final String STATUS = "cmd wifi status", SCAN = "cmd wifi start-scan", RESULTS = "cmd wifi list-scan-results",
            SAVED = "cmd wifi list-networks";
    static final int MAX_ROWS = 8;

    /** How a network is secured, as far as joining goes. OTHER (WEP, company networks) is left to Android's own page. */
    static final String OPEN = "open", OWE = "owe", WPA2 = "wpa2", WPA3 = "wpa3", OTHER = "other";

    static final class Net {
        final String ssid, type;
        final int rssi;
        final boolean saved, current;

        Net(String ssid, String type, int rssi, boolean saved, boolean current) {
            this.ssid = ssid;
            this.type = type;
            this.rssi = rssi;
            this.saved = saved;
            this.current = current;
        }
    }

    /** The connected network's name from `cmd wifi status`, or null when it is not there. */
    static String connected(String status) {
        if (status == null) return null;
        final String head = "Wifi is connected to ";
        for (String line : status.split("\n")) {
            if (!line.startsWith(head)) continue;
            String s = line.substring(head.length());
            if (s.endsWith("\r")) s = s.substring(0, s.length() - 1);
            if (s.length() > 1 && s.startsWith("\"") && s.endsWith("\"")) s = s.substring(1, s.length() - 1);
            return s.isEmpty() || s.equals("<unknown ssid>") ? null : s;
        }
        return null;
    }

    private static final Pattern SCAN_LINE = Pattern.compile(
            "^\\s*(?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}\\s+\\d+\\s+(-?\\d+)(?:\\([^)]*\\))?\\s+(?:>?\\d+\\.\\d+|_+\\?_+)\\s{4}(.*)$");

    static String typeOf(String flags) {
        if (flags.contains("EAP") || flags.contains("WAPI")) return OTHER;
        if (flags.contains("PSK")) return WPA2;
        if (flags.contains("SAE")) return WPA3;
        if (flags.contains("WEP")) return OTHER;
        if (flags.contains("OWE") && !flags.contains("OWE_TRANSITION")) return OWE;
        return OPEN;
    }

    /** Name to type and signal, the strongest of each name. Hidden networks are left out. */
    static Map<String, Net> scan(String results) {
        Map<String, Net> out = new LinkedHashMap<>();
        if (results == null) return out;
        for (String raw : results.split("\n")) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            Matcher m = SCAN_LINE.matcher(line);
            if (!m.matches()) continue;
            String rest = m.group(2);
            int cut = rest.lastIndexOf("  [");
            String ssid = stripEnd(cut < 0 ? rest : rest.substring(0, cut));
            String flags = cut < 0 ? "" : rest.substring(cut + 2);
            if (ssid.isEmpty()) continue;
            int rssi;
            try { rssi = Integer.parseInt(m.group(1)); } catch (NumberFormatException e) { continue; }
            Net old = out.get(ssid);
            if (old == null || rssi > old.rssi) out.put(ssid, new Net(ssid, typeOf(flags), rssi, false, false));
        }
        return out;
    }

    /** The saved names from `cmd wifi list-networks`. */
    static List<String> saved(String list) {
        ArrayList<String> out = new ArrayList<>();
        if (list == null) return out;
        for (String raw : list.split("\n")) {
            String line = raw.endsWith("\r") ? raw.substring(0, raw.length() - 1) : raw;
            // "%-12d %-32s %-4s": the name starts at column 13 and the security type is the last word
            if (line.length() < 15 || !Character.isDigit(line.charAt(0)) || line.charAt(12) != ' ') continue;
            String rest = stripEnd(line.substring(13));
            int sp = rest.lastIndexOf(' ');
            if (sp < 0) continue;
            String ssid = stripEnd(rest.substring(0, sp));
            if (!ssid.isEmpty() && !out.contains(ssid)) out.add(ssid);
        }
        return out;
    }

    private static String stripEnd(String s) {
        int n = s.length();
        while (n > 0 && s.charAt(n - 1) == ' ') n--;
        return s.substring(0, n);
    }

    /** The rows of the list: the connected network first, then saved ones, then the rest, each by signal. */
    static List<Net> rows(Map<String, Net> scan, List<String> saved, String current) {
        ArrayList<Net> out = new ArrayList<>();
        for (Net n : scan.values()) out.add(new Net(n.ssid, n.type, n.rssi, saved.contains(n.ssid), n.ssid.equals(current)));
        Collections.sort(out, (a, b) -> {
            if (a.current != b.current) return a.current ? -1 : 1;
            if (a.saved != b.saved) return a.saved ? -1 : 1;
            return b.rssi - a.rssi;
        });
        return out.size() > MAX_ROWS ? new ArrayList<>(out.subList(0, MAX_ROWS)) : out;
    }

    static String signal(int rssi) { return rssi >= -55 ? "STRONG" : (rssi >= -66 ? "GOOD" : (rssi >= -77 ? "FAIR" : "WEAK")); }

    /** What a row says at its right. */
    static String detail(Net n) {
        if (n.current) return "CONNECTED  " + signal(n.rssi);
        return (n.saved ? "SAVED  " : "") + (n.type.equals(OPEN) || n.type.equals(OWE) ? "OPEN  " : "LOCK  ") + signal(n.rssi);
    }

    // ---- joining

    /** What OK on a row does. */
    static final int NOTHING = 0, JOIN = 1, ASK_PASSWORD = 2, ANDROID_PAGE = 3;

    /**
     * A saved locked network is left to Android's page: joining it over adb needs the password again, and a mistyped one
     * would replace the good one that is saved.
     */
    static int plan(Net n) {
        if (n.current) return NOTHING;
        if (n.type.equals(OPEN) || n.type.equals(OWE)) return JOIN;
        if (n.saved || n.type.equals(OTHER)) return ANDROID_PAGE;
        return ASK_PASSWORD;
    }

    /** One word for the shell: everything inside single quotes is taken as it is, and a quote is closed, escaped, reopened. */
    static String quote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    /** A control character (a new line, a NUL) has no place in a name or a password. */
    static boolean plain(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) < 32 || s.charAt(i) == 127) return false;
        return true;
    }

    /** True when this can be a WPA password: 8 to 63 characters, or 64 hex digits. */
    static boolean passwordOk(String p) {
        if (!plain(p)) return false;
        if (p.length() >= 8 && p.length() <= 63) return true;
        return p.length() == 64 && p.matches("[0-9a-fA-F]+");
    }

    /** The join command, or null when the name, type or password cannot be used. The result holds the password: never log it. */
    static String join(String ssid, String type, String password) {
        if (!plain(ssid) || ssid.isEmpty() || ssid.length() > 32) return null;
        if (OPEN.equals(type) || OWE.equals(type)) return "cmd wifi connect-network " + quote(ssid) + " " + type;
        if ((WPA2.equals(type) || WPA3.equals(type)) && passwordOk(password))
            return "cmd wifi connect-network " + quote(ssid) + " " + type + " " + quote(password);
        return null;
    }

    static final int STARTED = 0, REFUSED = 1, FAILED = 2, UNSURE = 3;

    /** What the output of a join means. ok is false when the command itself did not come back (the link may be gone). */
    static int outcome(boolean ok, String out) {
        String s = out == null ? "" : out;
        if (s.contains("does not have access")) return REFUSED;
        if (s.contains("Connection initiated")) return STARTED;
        if (s.contains("Connection failed") || s.contains("Exception") || s.contains("Unknown command")) return FAILED;
        return ok && s.trim().isEmpty() ? STARTED : UNSURE;
    }
}
