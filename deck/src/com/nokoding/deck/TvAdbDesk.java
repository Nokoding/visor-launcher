package com.nokoding.deck;

/**
 * 2.53: the one request of a phone that asks to run commands on this TV, and the limits. Pure Java, the clock comes in
 * with every call. One request at a time. A request moves CHECKING, ASKING (the card), OPENING, READY (the pairing window
 * is open), then ends DONE, REFUSED or FAILED. Only allow() leaves ASKING towards a pairing, and only the card on the TV
 * calls it: no route does.
 */
final class TvAdbDesk {
    static final int CHECKING = 0, ASKING = 1, OPENING = 2, READY = 3, DONE = 4, REFUSED = 5, FAILED = 6;
    static final long CHECK_MS = 40_000, CARD_MS = 60_000, OPEN_MS = 30_000, WINDOW_MS = 60_000, KEEP_MS = 120_000;
    /** After two refusals, no card for ten minutes. */
    static final int REFUSALS = 2;
    static final long BLOCK_MS = 10 * 60_000, QUIET_MS = 30_000;

    static final class Request {
        final String id, deviceId, name;
        final TvAdbKey key;
        int state = CHECKING;
        long until, ended;
        /** One word for why it failed, see TvAdbText. */
        String why = "";
        int pairPort, connectPort;
        String service = "", secret = "";

        private Request(String id, String deviceId, String name, TvAdbKey key) {
            this.id = id;
            this.deviceId = deviceId;
            this.name = name;
            this.key = key;
        }

        boolean over() { return state >= DONE; }
    }

    private Request current;
    private int refusals;
    private long blockedUntil, quietUntil;

    /** Seconds a new request still has to wait, 0 for none. */
    synchronized int waitSeconds(long now) {
        long left = Math.max(blockedUntil, quietUntil) - now;
        return left <= 0 ? 0 : (int) ((left + 999) / 1000);
    }

    synchronized boolean blocked(long now) { return now < blockedUntil; }

    /** The current request, after its time limits have been applied. Null when there is none. */
    synchronized Request current(long now) {
        tick(now);
        return current;
    }

    /** True while a request is open, so that only one runs at a time. */
    synchronized boolean busy(long now) {
        tick(now);
        return current != null && !current.over();
    }

    /**
     * A new request, or the running one when the same phone asks again with the same key (a lost answer).
     * Null when another one runs or the wait is on.
     */
    synchronized Request begin(String id, String deviceId, String name, TvAdbKey key, long now) {
        tick(now);
        Request r = current;
        if (r != null && !r.over()) return r.deviceId.equals(deviceId) && r.key.fingerprint.equals(key.fingerprint) && r.state < READY ? r : null;
        if (waitSeconds(now) > 0) return null;
        current = new Request(id, deviceId, name, key);
        current.until = now + CHECK_MS;
        return current;
    }

    /** The request with this id, for the phone that made it only. */
    synchronized Request find(String id, String deviceId, long now) {
        tick(now);
        return current != null && current.id.equals(id) && current.deviceId.equals(deviceId) ? current : null;
    }

    private Request in(String id, int state, long now) {
        tick(now);
        return current != null && current.id.equals(id) && current.state == state ? current : null;
    }

    synchronized boolean asking(String id, long now) {
        Request r = in(id, CHECKING, now);
        if (r == null) return false;
        r.state = ASKING;
        r.until = now + CARD_MS;
        return true;
    }

    /** OK on the card. */
    synchronized Request allow(String id, long now) {
        Request r = in(id, ASKING, now);
        if (r == null) return null;
        r.state = OPENING;
        r.until = now + OPEN_MS;
        refusals = 0;
        return r;
    }

    /** Back on the card. */
    synchronized boolean refuse(String id, long now) {
        Request r = in(id, ASKING, now);
        if (r == null) return false;
        end(r, REFUSED, "", now);
        if (++refusals >= REFUSALS) {
            refusals = 0;
            blockedUntil = now + BLOCK_MS;
        }
        return true;
    }

    /** The card went away without an answer (Home, another screen). Not a refusal, but no new card right away. */
    synchronized boolean cardGone(String id, long now) {
        Request r = in(id, ASKING, now);
        if (r == null) return false;
        end(r, FAILED, "closed", now);
        quietUntil = now + QUIET_MS;
        return true;
    }

    synchronized boolean ready(String id, int pairPort, int connectPort, String service, String secret, long now) {
        Request r = in(id, OPENING, now);
        if (r == null) return false;
        r.state = READY;
        r.until = now + WINDOW_MS;
        r.pairPort = pairPort;
        r.connectPort = connectPort;
        r.service = service;
        r.secret = secret;
        return true;
    }

    /** The pairing succeeded (the phone said so, or Android lists the key). */
    synchronized boolean paired(String id, long now) {
        Request r = in(id, READY, now);
        if (r == null) return false;
        end(r, DONE, "", now);
        return true;
    }

    synchronized boolean fail(String id, String why, long now) {
        tick(now);
        Request r = current;
        if (r == null || !r.id.equals(id) || r.over()) return false;
        end(r, FAILED, why, now);
        return true;
    }

    /** The user forgot this phone: whatever it has open ends. */
    synchronized void forget(String fingerprint, long now) {
        Request r = current;
        if (r != null && !r.over() && r.key.fingerprint.equals(fingerprint)) end(r, FAILED, "forgotten", now);
    }

    private void end(Request r, int state, String why, long now) {
        r.state = state;
        r.why = why;
        r.ended = now;
        r.secret = "";
    }

    private void tick(long now) {
        Request r = current;
        if (r == null) return;
        if (r.over()) {
            if (now - r.ended > KEEP_MS) current = null;
            return;
        }
        if (now < r.until) return;
        if (r.state == ASKING) quietUntil = r.until + QUIET_MS;
        end(r, FAILED, r.state == ASKING ? "noanswer" : r.state == READY ? "window" : "slow", r.until);
    }
}
