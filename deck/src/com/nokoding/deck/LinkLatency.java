package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;

/**
 * 2.29: the TV side latency of a phone note. The receiver calls begin() when a connection arrives, the hub adds a stage when
 * the note is parsed and when the main thread picks it up, and NoteView calls finish() when the card is drawn. The numbers are
 * milliseconds on the TV's own clock. There is no clock sync with the phone, so the time the phone and the Wi-Fi took is not in
 * here. The last 20 finished notes are kept. Pure Java.
 */
final class LinkLatency {
    static final int KEEP = 20, PENDING_MAX = 32;

    /** One finished note. */
    static final class Sample {
        final long totalMs;
        final String stages;
        final boolean woke;
        Sample(long totalMs, String stages, boolean woke) { this.totalMs = totalMs; this.stages = stages; this.woke = woke; }
    }

    private static final class Mark {
        final long start;
        final StringBuilder stages = new StringBuilder();
        long lastAt;
        boolean woke;
        Mark(long start) { this.start = start; this.lastAt = start; }
    }

    private final LinkedHashMap<String, Mark> pending = new LinkedHashMap<>();
    private final Sample[] done = new Sample[KEEP];
    private int next, count;

    /** A request arrived. Starts the clock for the note id. The oldest unfinished marks are dropped past PENDING_MAX. */
    synchronized void begin(String id, long atMs) {
        if (id == null) return;
        pending.remove(id);
        pending.put(id, new Mark(atMs));
        while (pending.size() > PENDING_MAX) {
            String first = pending.keySet().iterator().next();
            pending.remove(first);
        }
    }

    /** Names the time since the last stage, for example PARSE or QUEUE. No effect for an unknown id. */
    synchronized void stage(String id, String name, long atMs) {
        Mark m = pending.get(id);
        if (m != null) stageNoLock(m, name, atMs);
    }

    /** The wake scene (the TV was asleep) is part of this note. */
    synchronized void markWoke(String id) {
        Mark m = pending.get(id);
        if (m != null) m.woke = true;
    }

    /** The note will not be drawn (it went to the list only). Forgets the mark without a sample. */
    synchronized void drop(String id) {
        if (id != null) pending.remove(id);
    }

    synchronized boolean hasPending() { return !pending.isEmpty(); }

    synchronized boolean isPending(String id) { return id != null && pending.containsKey(id); }

    /** The card was drawn. Moves the note to the finished list. Returns the sample, or null for an unknown id. */
    synchronized Sample finish(String id, long atMs) {
        Mark m = pending.remove(id);
        if (m == null) return null;
        long total = Math.max(0, atMs - m.start);
        stageNoLock(m, "DRAW", atMs);
        Sample s = new Sample(total, m.stages.toString(), m.woke);
        done[next] = s;
        next = (next + 1) % KEEP;
        if (count < KEEP) count++;
        return s;
    }

    private static void stageNoLock(Mark m, String name, long atMs) {
        if (m.stages.length() > 0) m.stages.append(' ');
        m.stages.append(name).append(' ').append(Math.max(0, atMs - m.lastAt));
        m.lastAt = atMs;
    }

    synchronized int count() { return count; }

    /** The finished samples, newest first. */
    synchronized ArrayList<Sample> recent() {
        ArrayList<Sample> out = new ArrayList<>();
        for (int i = 1; i <= count; i++) out.add(done[(next - i + KEEP * 2) % KEEP]);
        return out;
    }

    synchronized long last() {
        return count == 0 ? -1 : done[(next - 1 + KEEP) % KEEP].totalMs;
    }

    private long[] sorted() {
        long[] v = new long[count];
        for (int i = 0; i < count; i++) v[i] = done[(next - 1 - i + KEEP * 2) % KEEP].totalMs;
        Arrays.sort(v);
        return v;
    }

    synchronized long min() { return count == 0 ? -1 : sorted()[0]; }

    synchronized long max() { return count == 0 ? -1 : sorted()[count - 1]; }

    /** The middle value. For an even count the lower of the two middle values. */
    synchronized long median() { return count == 0 ? -1 : sorted()[(count - 1) / 2]; }

    /** The LATENCY line: the last note, the median, the best and the worst of the last 20. */
    synchronized String line() {
        if (count == 0) return "NO NOTE FROM THE PHONE SINCE THE LAST START";
        return "LAST " + last() + " MS  MEDIAN " + median() + " MS  BEST " + min() + " MS  WORST " + max() + " MS  OF " + count + " NOTES";
    }

    /** One finished note as a line. */
    static String sampleLine(Sample s) {
        return s.totalMs + " MS  " + (s.woke ? "WAKE" : "TOAST") + "  " + s.stages;
    }

    synchronized void clear() {
        pending.clear();
        Arrays.fill(done, null);
        next = 0;
        count = 0;
    }
}
