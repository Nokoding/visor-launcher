package com.nokoding.visorlink;

/** 1.9: the TV asked for a Spotify sign in. Handled once, and forgotten after two minutes. In memory only. Pure Java. */
final class SpotAsk {
    static final long KEEP_MS = 120_000;
    static final SpotAsk APP = new SpotAsk();

    private long at;
    private boolean waiting;

    synchronized void arrived(long now) {
        at = now;
        waiting = true;
    }

    synchronized boolean pending(long now) { return waiting && now - at < KEEP_MS; }

    /** True once for each ask that is still fresh. */
    synchronized boolean take(long now) {
        boolean yes = pending(now);
        waiting = false;
        return yes;
    }
}
