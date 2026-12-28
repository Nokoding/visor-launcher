package com.nokoding.deck;

/**
 * 2.46: the AirPlay code's own life. No Android imports.
 *
 * An iPhone asks for a code, closes the connection while its user types, and comes back afterwards. So the code
 * must not hang off the connections (that was the bug: AirSession dropped it with the last one). It ends only when
 * a sender is accepted, when it is dismissed, when a newer code replaces it, or after LIFE_MS.
 *
 * The receiver's process holds the real one. Deck's main process holds a copy that mirrors it, with the time left
 * and the same serial number, so an old press of DISMISS can never remove a newer code.
 */
final class AirCode {
    static final long LIFE_MS = 120_000;

    private String digits = "", who = "";
    private long until;
    private int serial;

    static boolean valid(String d) {
        if (d == null || d.length() != 4) return false;
        for (int i = 0; i < 4; i++) if (d.charAt(i) < '0' || d.charAt(i) > '9') return false;
        return true;
    }

    /** A new code from a sender. It replaces one that was still waiting. */
    boolean show(String d, String name, long now) {
        if (!valid(d)) return false;
        serial++;
        digits = d;
        who = name == null ? "" : name;
        until = now + LIFE_MS;
        return true;
    }

    /** The copy in the other process: what the receiver said, with its serial and the time it has left. */
    boolean copy(String d, String name, int number, long leftMs, long now) {
        if (!valid(d) || leftMs <= 0) return false;
        serial = number;
        digits = d;
        who = name == null ? "" : name;
        until = now + Math.min(leftMs, LIFE_MS);
        return true;
    }

    boolean pending(long now) {
        return !digits.isEmpty() && now < until;
    }

    String digits() {
        return digits;
    }

    String who() {
        return who;
    }

    int serial() {
        return serial;
    }

    long leftMs(long now) {
        return pending(now) ? until - now : 0;
    }

    /** Accepted, dismissed or withdrawn. True when there was a code to end. */
    boolean end() {
        if (digits.isEmpty()) return false;
        digits = "";
        who = "";
        until = 0;
        return true;
    }

    /** As end(), but only for the code with this serial: a late message must not end a newer one. */
    boolean end(int number) {
        return number == serial && end();
    }

    /** True once, when the time has run out. */
    boolean expire(long now) {
        return !digits.isEmpty() && now >= until && end();
    }
}
