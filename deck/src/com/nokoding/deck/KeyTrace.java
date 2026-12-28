package com.nokoding.deck;

/**
 * 2.28: a short memory of what happened to each key press inside Deck, for INPUT LAB, LOG. One entry per key event
 * (same time, key code and direction), with the key code, scan code and device the system reported and a short note from
 * every Deck handler that looked at it, in order: the overlay service's key filter, the REMAP rules, the card gate, the
 * REMOTE MENU KEY hold timer, Deck's window. One log then says which handler took a key. Pure Java, memory only.
 */
final class KeyTrace {
    static final int MAX = 40, MAX_NOTES = 8;

    private static final class Entry {
        long time; int code, scan, devId; boolean down;
        String dev = "", notes = "";
        int n;
    }

    private static final Entry[] ring = new Entry[MAX];
    private static int head, size;

    private KeyTrace() {}

    static synchronized void clear() { head = 0; size = 0; for (int i = 0; i < MAX; i++) ring[i] = null; }

    /**
     * Adds a note to the entry of a key event, making the entry when it is the first one.
     * @param eventTime the event's own time, which is the same for every handler that sees the event
     */
    static synchronized void note(long eventTime, int code, int scan, String device, int devId, boolean down, String where, String what) {
        Entry e = find(eventTime, code, down);
        if (e == null) {
            e = new Entry();
            e.time = eventTime; e.code = code; e.scan = scan; e.devId = devId; e.down = down;
            e.dev = device == null ? "" : device;
            ring[head] = e;
            head = (head + 1) % MAX;
            if (size < MAX) size++;
        }
        if (e.n < MAX_NOTES) {
            if (e.notes.length() > 0) e.notes += " | ";
            e.notes += where + ": " + what;
            e.n++;
        }
    }

    private static Entry find(long time, int code, boolean down) {
        for (int i = 1; i <= size && i <= 6; i++) {
            Entry e = ring[(head - i + MAX) % MAX];
            if (e != null && e.time == time && e.code == code && e.down == down) return e;
        }
        return null;
    }

    static synchronized int count() { return size; }

    /** The last lines, newest first, at most max. */
    static synchronized String report(int max) {
        StringBuilder b = new StringBuilder("KEY TRACE (NEWEST FIRST: KEY CODE, SCAN CODE, DEVICE, THEN WHO TOOK IT)");
        int shown = 0;
        for (int i = 1; i <= size && shown < max; i++) {
            Entry e = ring[(head - i + MAX) % MAX];
            if (e == null) continue;
            b.append('\n').append(e.down ? "DOWN " : "UP   ").append("KEY ").append(e.code).append(' ').append(InputEvidence.keyName(e.code))
                    .append("  SCAN ").append(e.scan).append("  ").append(e.dev.isEmpty() ? "NO DEVICE" : e.dev.toUpperCase(java.util.Locale.ROOT)).append(" (ID ").append(e.devId).append(")")
                    .append("  ").append(e.notes);
            shown++;
        }
        if (shown == 0) b.append("\nNO KEYS YET");
        return b.toString();
    }
}
