package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.List;

/**
 * The LATENCY line on the LINK screen. Keeps the last 10 sends (the time from the notification listener callback to the TV's
 * HTTP answer) and the last ping round trip. Pure Java, thread safe, the caller gives the numbers.
 */
final class LatencyStats {
    static final int KEEP = 10;
    /** Up to this many milliseconds a send is called FAST, up to SLOW_MS it is OK, above that SLOW. */
    static final long FAST_MS = 150, SLOW_MS = 500;

    /** One send. ms is the whole time from the callback to the answer, including a wait in the queue and any retry. */
    static final class Sample {
        final long ms;
        final boolean ok;
        final boolean retried;
        Sample(long ms, boolean ok, boolean retried) { this.ms = ms; this.ok = ok; this.retried = retried; }
    }

    private final List<Sample> samples = new ArrayList<Sample>();
    private long pingMs = -1, pingConnectMs = -1, pingAtMs;
    private boolean pingOk;
    private long total;

    synchronized void add(long ms, boolean ok, boolean retried) {
        samples.add(new Sample(Math.max(0, ms), ok, retried));
        if (samples.size() > KEEP) samples.remove(0);
        total++;
    }

    /** The newest sample first. */
    synchronized List<Sample> last() {
        List<Sample> out = new ArrayList<Sample>(samples);
        java.util.Collections.reverse(out);
        return out;
    }

    synchronized int count() {
        return samples.size();
    }

    /** How many sends were recorded since the app started, not capped at 10. */
    synchronized long totalSends() {
        return total;
    }

    /** The number of answered sends among the kept ones. */
    synchronized int okCount() {
        int n = 0;
        for (Sample s : samples) if (s.ok) n++;
        return n;
    }

    /** Average of the answered sends, or -1 when there is none. */
    synchronized long avgMs() {
        long sum = 0;
        int n = 0;
        for (Sample s : samples) if (s.ok) { sum += s.ms; n++; }
        return n == 0 ? -1 : Math.round(sum / (double) n);
    }

    synchronized long bestMs() {
        long b = -1;
        for (Sample s : samples) if (s.ok && (b < 0 || s.ms < b)) b = s.ms;
        return b;
    }

    synchronized long worstMs() {
        long w = -1;
        for (Sample s : samples) if (s.ok && s.ms > w) w = s.ms;
        return w;
    }

    /** A ping finished. ms is the whole round trip, connectMs the part spent making the connection, or -1 when an open connection was reused. */
    synchronized void ping(long ms, long connectMs, boolean ok, long atMs) {
        pingOk = ok;
        pingMs = ok ? Math.max(0, ms) : -1;
        pingConnectMs = ok && connectMs >= 0 ? connectMs : -1;
        pingAtMs = atMs;
    }

    synchronized long pingConnectMs() {
        return pingConnectMs;
    }

    /** "PING 6 MS (CONNECT 2 MS)", "PING FAILED" or "PING NOT RUN". */
    synchronized String pingLine() {
        if (pingAtMs == 0) return "PING NOT RUN YET";
        if (!pingOk) return "PING FAILED";
        return "PING " + time(pingMs) + (pingConnectMs >= 0 ? "  (CONNECT " + time(pingConnectMs) + ")" : "  (CONNECTION REUSED)");
    }

    /** The last ping in ms, or -1 when there was none or it failed. */
    synchronized long pingMs() {
        return pingMs;
    }

    synchronized boolean pingFailed() {
        return pingAtMs != 0 && !pingOk;
    }

    synchronized long pingAt() {
        return pingAtMs;
    }

    synchronized void clear() {
        samples.clear();
        pingMs = -1;
        pingConnectMs = -1;
        pingAtMs = 0;
        pingOk = false;
        total = 0;
    }

    /** FAST, OK or SLOW for a time in ms. */
    static String grade(long ms) {
        if (ms < 0) return "NONE";
        if (ms <= FAST_MS) return "FAST";
        if (ms <= SLOW_MS) return "OK";
        return "SLOW";
    }

    /** "38 MS", "1.2 S" or "NONE". */
    static String time(long ms) {
        if (ms < 0) return "NONE";
        if (ms < 1000) return ms + " MS";
        long tenths = Math.round(ms / 100.0);
        return (tenths / 10) + "." + (tenths % 10) + " S";
    }

    /** The newest sends on one line, newest first, a failed one as X: "38 41 X 120". Empty text when there is none. */
    synchronized String strip() {
        StringBuilder b = new StringBuilder();
        for (int i = samples.size() - 1; i >= 0; i--) {
            Sample s = samples.get(i);
            if (b.length() > 0) b.append("  ");
            b.append(s.ok ? String.valueOf(s.ms) : "X");
            if (s.ok && s.retried) b.append("R");
        }
        return b.toString();
    }

    /** "AVG 52 MS  BEST 31  WORST 120  FAST", or a plain words when there is nothing yet. */
    synchronized String summary() {
        if (samples.isEmpty()) return "NO SENDS YET. TAP SEND TEST.";
        if (avgMs() < 0) return "THE LAST " + samples.size() + " SENDS FAILED";
        return "AVG " + time(avgMs()) + "  BEST " + bestMs() + "  WORST " + worstMs() + "  " + grade(avgMs());
    }
}
