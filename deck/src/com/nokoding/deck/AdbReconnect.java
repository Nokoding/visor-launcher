package com.nokoding.deck;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.36: the quiet reconnect of Deck's own adb client, the decisions. Pure Java. Only when Deck has paired before (it
 * holds a key and a connection that worked), only a few tries, and a pause after a run that failed. The port Android
 * gives Wireless debugging changes after a restart, so a saved port can be stale and then this fails, which is logged.
 */
final class AdbReconnect {
    private AdbReconnect() {}

    static final int MAX_TRIES = 3;
    static final long PAUSE_MS = 1500, COOLDOWN_MS = 60_000;

    interface Connector { AdbResult connect(String host, int port); }
    interface Log { void line(String s); }

    /** True when a reconnect makes sense at all. */
    static boolean paired(boolean available, boolean hasKey, String saved) {
        return available && hasKey && port(saved) > 0;
    }

    static String host(String saved) {
        int i = saved == null ? -1 : saved.lastIndexOf(':');
        return i <= 0 ? "" : saved.substring(0, i);
    }

    static int port(String saved) {
        int i = saved == null ? -1 : saved.lastIndexOf(':');
        if (i <= 0 || i == saved.length() - 1) return 0;
        try {
            int p = Integer.parseInt(saved.substring(i + 1));
            return p > 0 && p < 65536 ? p : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The addresses to try: the saved one, then this TV's address now if the router gave it a new one. */
    static List<String> hosts(String saved, String now) {
        ArrayList<String> out = new ArrayList<>();
        String h = host(saved);
        if (!h.isEmpty()) out.add(h);
        if (now != null && !now.isEmpty() && !out.contains(now)) out.add(now);
        return out;
    }

    /** True when the last failed run is long enough ago. failedAt 0 means never. */
    static boolean cooledDown(long failedAt, long now) { return failedAt == 0 || now - failedAt >= COOLDOWN_MS || now < failedAt; }

    /** At most MAX_TRIES connect calls in total. Logs one line with the outcome. @return true when connected. */
    static boolean run(String saved, String nowAddress, Connector c, CloseAll.Pause pause, Log log) {
        List<String> hosts = hosts(saved, nowAddress);
        int port = port(saved);
        if (hosts.isEmpty() || port <= 0) return false;
        AdbResult last = null;
        for (int i = 0; i < MAX_TRIES; i++) {
            last = c.connect(hosts.get(i % hosts.size()), port);
            if (last != null && last.isOk()) {
                log.line("ADB RECONNECT: CONNECTED ON TRY " + (i + 1));
                return true;
            }
            if (i < MAX_TRIES - 1) pause.sleep(PAUSE_MS);
        }
        log.line("ADB RECONNECT: GAVE UP AFTER " + MAX_TRIES + " TRIES. " + (last == null ? "NO ANSWER" : last.line()));
        return false;
    }
}
