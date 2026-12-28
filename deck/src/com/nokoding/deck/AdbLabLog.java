package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Locale;

/**
 * 2.27 ADB LAB: the log the lab writes while it watches the Wireless debugging screens. Memory only, never saved,
 * gone when Deck restarts. Bounded, so a long session cannot grow it. An identical line that comes again right after
 * itself (the poll reads the same screen every 700 ms) is counted, not repeated. Thread safe: the accessibility
 * service writes it and Setup reads it. Pure Java.
 */
final class AdbLabLog {
    static final int MAX_LINES = 80, MAX_CHARS = 240;

    private final ArrayList<String> text = new ArrayList<>();
    private final ArrayList<Long> at = new ArrayList<>();
    private final ArrayList<Integer> times = new ArrayList<>();
    private long t0 = -1;

    /** Adds a line. now is a millisecond clock, only differences matter. */
    synchronized void add(long now, String line) {
        if (line == null) return;
        String l = line.replace('\n', ' ').trim();
        if (l.isEmpty()) return;
        if (l.length() > MAX_CHARS) l = l.substring(0, MAX_CHARS - 3) + "...";
        if (t0 < 0) t0 = now;
        int n = text.size();
        if (n > 0 && text.get(n - 1).equals(l)) { times.set(n - 1, times.get(n - 1) + 1); return; }
        text.add(l);
        at.add(now);
        times.add(1);
        while (text.size() > MAX_LINES) { text.remove(0); at.remove(0); times.remove(0); }
    }

    synchronized int size() { return text.size(); }

    synchronized void clear() {
        text.clear();
        at.clear();
        times.clear();
        t0 = -1;
    }

    /** Lines as shown, newest first: "T+12.3 text" and " (X3)" when it repeated. */
    synchronized ArrayList<String> newestFirst() {
        ArrayList<String> out = new ArrayList<>();
        for (int i = text.size() - 1; i >= 0; i--) out.add(format(i));
        return out;
    }

    /** The same lines oldest first, for copying out. */
    synchronized ArrayList<String> oldestFirst() {
        ArrayList<String> out = new ArrayList<>();
        for (int i = 0; i < text.size(); i++) out.add(format(i));
        return out;
    }

    private String format(int i) {
        long d = Math.max(0, at.get(i) - Math.max(0, t0));
        String s = String.format(Locale.ROOT, "T+%d.%d  %s", d / 1000, (d % 1000) / 100, text.get(i));
        int n = times.get(i);
        return n > 1 ? s + "  (X" + n + ")" : s;
    }
}
