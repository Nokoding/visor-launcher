package com.nokoding.visorlink;

/**
 * The TV address the sender uses, kept in memory so a send never looks anything up. The address is a literal IPv4 text (a typed
 * name is turned into one once, by the caller). It is refreshed only when a send failed or the phone's network changed, or when
 * it has not answered for MAX_AGE_MS (then in the background, never in front of a note). A refresh is tried at most once per
 * COOLDOWN_MS so a TV that is simply off does not start a search for every note. Pure Java, the caller passes the clock.
 */
final class AddressCache {
    static final long MAX_AGE_MS = 10 * 60 * 1000L;
    static final long COOLDOWN_MS = 15 * 1000L;

    /** An address and port. */
    static final class Addr {
        final String ip;
        final int port;
        Addr(String ip, int port) { this.ip = ip; this.port = port; }
        boolean same(Addr o) { return o != null && ip.equals(o.ip) && port == o.port; }
        @Override public String toString() { return ip + ":" + port; }
    }

    private String paired = "";
    private int pairedPort;
    private Addr addr;
    private long confirmedAt;
    private boolean stale;
    private long lastRefreshAt = Long.MIN_VALUE / 2;
    private long refreshes;

    /**
     * Tells the cache what the pairing says (the host text and port stored at pairing). When they differ from what the cache was
     * built from, the cache starts over from them: a new pairing, or a typed name. ip is the literal address for that host, or
     * null when it could not be worked out (then the cache stays empty).
     */
    synchronized void follow(String host, int port, String ip, long nowMs) {
        if (host == null) host = "";
        if (host.equals(paired) && port == pairedPort && addr != null) return;
        paired = host;
        pairedPort = port;
        if (ip == null || ip.isEmpty()) {
            addr = null;
            return;
        }
        addr = new Addr(ip, port);
        confirmedAt = nowMs;
        stale = false;
    }

    /** True when the cache would build itself from this host and port, so the caller must call follow. */
    synchronized boolean needsFollow(String host, int port) {
        return addr == null || !(host == null ? "" : host).equals(paired) || port != pairedPort;
    }

    /** The address to use right now, or null when there is none. Never blocks. */
    synchronized Addr current() {
        return addr;
    }

    /** A send or a ping got an answer from this address. */
    synchronized void confirm(long nowMs) {
        confirmedAt = nowMs;
        stale = false;
    }

    /** A send found nobody at this address. */
    synchronized void failed(long nowMs) {
        stale = true;
    }

    /** The phone's network changed: the address may be wrong now. */
    synchronized void networkChanged(long nowMs) {
        stale = true;
    }

    /** A search found the TV here. The address used from now on. */
    synchronized void refreshed(String ip, int port, long nowMs) {
        addr = new Addr(ip, port);
        paired = ip;            // the caller stores the new address in the pairing, so follow() sees the same text
        pairedPort = port;
        confirmedAt = nowMs;
        stale = false;
        refreshes++;
    }

    synchronized boolean isStale() {
        return stale;
    }

    /** True when the address is stale, or has not been confirmed for MAX_AGE_MS, and the cooldown since the last try is over. */
    synchronized boolean shouldRefresh(long nowMs) {
        if (addr == null) return false;
        boolean old = nowMs - confirmedAt > MAX_AGE_MS;
        if (!stale && !old) return false;
        return nowMs - lastRefreshAt >= COOLDOWN_MS;
    }

    /** Call when a refresh starts, so shouldRefresh stays false for the cooldown. */
    synchronized void refreshStarted(long nowMs) {
        lastRefreshAt = nowMs;
    }

    synchronized long refreshCount() {
        return refreshes;
    }

    /** Forgets everything (unpaired). */
    synchronized void clear() {
        paired = "";
        pairedPort = 0;
        addr = null;
        stale = false;
    }
}
