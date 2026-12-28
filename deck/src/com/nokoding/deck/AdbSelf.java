package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 2.30: the rule that the adb client only talks to this TV. A host is allowed only when it is one of the TV's own
 * addresses (the Wi-Fi or Ethernet address Android lists for this device) or the loopback address. Anything else is
 * refused before a socket is opened. The Android half passes the list it read from the network interfaces. Pure Java.
 */
final class AdbSelf {
    private AdbSelf() {}

    static final String LOOPBACK = "127.0.0.1";

    static boolean loopback(String host) {
        return host != null && host.trim().startsWith("127.");
    }

    /** True when host is this TV's own address or loopback. own may be empty or null: then only loopback passes. */
    static boolean isOwn(String host, Collection<String> own) {
        if (host == null) return false;
        String h = host.trim();
        if (h.isEmpty()) return false;
        if (loopback(h)) return true;
        if (own == null) return false;
        for (String a : own) if (a != null && a.trim().equals(h)) return true;
        return false;
    }

    /** Null when the host may be used, else the plain reason. The address is clipped so a long text cannot flood the log. */
    static String refusal(String host, Collection<String> own) {
        if (isOwn(host, own)) return null;
        String h = host == null ? "" : host.trim();
        if (h.length() > 24) h = h.substring(0, 24);
        return "REFUSED: " + (h.isEmpty() ? "NO ADDRESS" : h) + " IS NOT THIS TV'S OWN ADDRESS. VISOR ONLY TALKS TO ITS OWN TV.";
    }

    /** The addresses to try, in order: the given own address first, then loopback once as an experiment. */
    static List<String> candidates(String host, Collection<String> own) {
        ArrayList<String> out = new ArrayList<>();
        if (!isOwn(host, own)) return out;
        out.add(host.trim());
        if (!loopback(host)) out.add(LOOPBACK);
        return out;
    }
}
