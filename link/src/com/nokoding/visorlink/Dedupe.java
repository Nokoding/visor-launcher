package com.nokoding.visorlink;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Drops repeats. Android posts the same notification key again for every update. A key is a repeat
 * when its title and text are unchanged and it was sent less than TTL ago. A removed key is forgotten,
 * so an app that reuses one id for every message still gets each new message through.
 */
final class Dedupe {
    static final long TTL_MS = 5 * 60 * 1000L;
    static final int MAX_KEYS = 200;

    private static final class Seen {
        final String fingerprint;
        final long atMs;
        /** 1.4: it went out with a reply action. */
        final boolean repliable;
        Seen(String f, long t, boolean r) { fingerprint = f; atMs = t; repliable = r; }
    }

    private final Map<String, Seen> seen = new LinkedHashMap<>();

    /** True when this key with this content should be sent now. Records it when it should. */
    synchronized boolean accept(String key, String title, String text, long nowMs) {
        return accept(key, title, text, nowMs, false);
    }

    /** 1.4: an app that adds its reply action in a second post of the same message gets that post through. */
    synchronized boolean accept(String key, String title, String text, long nowMs, boolean repliable) {
        if (key == null || key.isEmpty()) return true;
        String fp = (title == null ? "" : title) + "\n" + (text == null ? "" : text);
        Seen old = seen.get(key);
        if (old != null && old.fingerprint.equals(fp) && nowMs - old.atMs < TTL_MS && nowMs >= old.atMs && (old.repliable || !repliable)) return false;
        seen.remove(key);
        seen.put(key, new Seen(fp, nowMs, repliable));
        trim(nowMs);
        return true;
    }

    synchronized void forget(String key) {
        if (key != null) seen.remove(key);
    }

    synchronized int size() {
        return seen.size();
    }

    private void trim(long nowMs) {
        Iterator<Map.Entry<String, Seen>> it = seen.entrySet().iterator();
        while (seen.size() > MAX_KEYS && it.hasNext()) { it.next(); it.remove(); }
        if (seen.size() > MAX_KEYS / 2) {
            it = seen.entrySet().iterator();
            while (it.hasNext()) if (nowMs - it.next().getValue().atMs >= TTL_MS) it.remove();
        }
    }
}
