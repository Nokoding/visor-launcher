package com.nokoding.deck;

import java.security.SecureRandom;
import java.util.Base64;

/**
 * 2.53: the names, the password, the command line and the short lines between Deck and its helper (TvAdbHelper). Pure
 * Java. The command line carries a port and a one time token only. The password goes through the socket.
 */
final class TvAdbWire {
    private TvAdbWire() {}

    static String hex(SecureRandom rnd, int bytes) {
        byte[] b = new byte[bytes];
        rnd.nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    static String serviceName(SecureRandom rnd) { return "deck-" + hex(rnd, 6); }

    /** 192 random bits as text. */
    static String password(SecureRandom rnd) {
        byte[] b = new byte[24];
        rnd.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    static String command(String apk, int port, String token) {
        if (apk == null || !apk.matches("[A-Za-z0-9_./~=+-]+") || port <= 0 || port > 65535) return null;
        if (token == null || !token.matches("[0-9a-f]{16,64}")) return null;
        return "trap '' HUP; CLASSPATH=" + apk + " app_process /system/bin com.nokoding.deck.TvAdbHelper " + port + " " + token
                + " </dev/null >/dev/null 2>&1 & echo started";
    }

    /** The mDNS name Android announces the pairing under. A clash makes Android add " (2)". */
    static boolean sameService(String found, String wanted) {
        return found != null && wanted != null && !wanted.isEmpty() && (found.equals(wanted) || found.startsWith(wanted + " ("));
    }

    static String pairLine(String service, String password, String fingerprint) { return "PAIR " + service + " " + password + " " + fingerprint; }

    static String unpairLine(String fingerprint) { return "UNPAIR " + fingerprint; }

    /** The connect port in "OPEN 37123 0", or 0. */
    static int openPort(String line) {
        String[] p = line == null ? new String[0] : line.split(" ");
        return p.length == 3 && "OPEN".equals(p[0]) ? port(p[1]) : 0;
    }

    /** True when Android already listed the key before the pairing window opened. */
    static boolean openKnown(String line) { return line != null && line.startsWith("OPEN ") && line.endsWith(" 1"); }

    /** 2.59.2: IAdbManager.getAdbWirelessPort, the tenth call since Android 11. Reading service.adb.tls.port is refused to the shell. */
    static final String PORT_CALL = "service call adb 10";
    static final String WIFI_CALL = "settings get global adb_wifi_enabled";
    /** No port was found, but nothing says Wireless debugging is off. */
    static final int PORT_UNKNOWN = -2;

    /** The port in "Result: Parcel(00000000 00009c4f '....')", or 0. The first word is the exception code. */
    static int parcelPort(String s) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("Parcel\\(\\s*0{8}\\s+([0-9a-fA-F]{8})\\b").matcher(s == null ? "" : s);
        if (!m.find()) return 0;
        long p = Long.parseLong(m.group(1), 16);
        return p > 0 && p < 65536 ? (int) p : 0;
    }

    /** The port of Deck's own connection "host:port", or 0. 5555 is the old way without TLS, no use to a paired phone. */
    static int ownPort(String where) {
        int i = where == null ? -1 : where.lastIndexOf(':');
        int p = i < 0 ? 0 : port(where.substring(i + 1));
        return p == 5555 ? 0 : p;
    }

    /** What an empty search means: 0 (off) only when Android itself says off. */
    static int noPort(String wifiEnabled) { return wifiEnabled != null && "0".equals(wifiEnabled.trim()) ? 0 : PORT_UNKNOWN; }

    static int port(String s) {
        try {
            int p = Integer.parseInt(s == null ? "" : s.trim());
            return p > 0 && p < 65536 ? p : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
