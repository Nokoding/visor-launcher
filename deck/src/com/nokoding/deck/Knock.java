package com.nokoding.deck;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Predicate;

/**
 * 2.57 the knock: when to tap a paired phone on the shoulder, and what the Spotify tile says meanwhile. A knock is one tiny
 * UDP packet with a fixed magic and version, nothing else. The phone answers by asking over its token checked link. All of
 * it is in memory only. Pure Java, the caller passes the clock and holds the lock.
 */
final class Knock {
    static final int PORT = 8766;
    static final byte[] PACKET = {'V', 'L', 'K', 'N', 1};
    static final long EVERY_MS = 1500, FOR_MS = 60_000, ITEM_AFTER_MS = 2000, ITEM_FOR_MS = 10_000, ASK_MS = 120_000, QUIET_MS = 10_000;
    private static final int MAX_PHONES = 16;
    /** What the signed out tile says. */
    static final int IDLE = 0, CHECK = 1, FINISH = 2, NO_ANSWER = 3, PAIR_FIRST = 4, LINK_OFF = 5, OLD_LINK = 6;
    /** The first Visor Link that can sign in when the TV asks. */
    static final String NEEDS_LINK = "1.9";

    private static final class Ring {
        long next, until;
    }

    /** Which addresses may be knocked at: private ones. Tests let 127.0.0.1 in. */
    private final Predicate<byte[]> home;
    private final HashMap<String, InetAddress> at = new HashMap<>();
    private final HashMap<String, String> versions = new HashMap<>();
    private final LinkedHashMap<String, Ring> ringing = new LinkedHashMap<>();
    /** The last OK on the signed out tile: IDLE, CHECK (asking a phone), PAIR_FIRST or LINK_OFF. */
    private int kind = IDLE;
    private String askDevice = "", askName = "";
    private long pressedAt;
    private boolean taken;

    Knock(Predicate<byte[]> home) { this.home = home; }

    void seen(String device, InetAddress from) {
        if (device == null || from == null || !home.test(from.getAddress())) return;
        if (at.size() >= MAX_PHONES && !at.containsKey(device)) at.clear();
        at.put(device, from);
    }

    boolean known(String device) { return at.containsKey(device); }

    /** The header as sent: digits and dots, 12 characters at most. Anything else counts as none. */
    void version(String device, String header) {
        if (device == null) return;
        if (versions.size() >= MAX_PHONES && !versions.containsKey(device)) versions.clear();
        versions.put(device, header != null && header.matches("[0-9.]{1,12}") ? header : "");
    }

    String versionOf(String device) { return versions.get(device); }

    /** Heard from, and what it said is older than needed. A phone not heard from is not called old. */
    static boolean older(String version, String needed) {
        return version != null && UpdateModel.compareVersions(version, needed) < 0;
    }

    /** OK on the tile. device is null when no phone is paired. Starts over each time. */
    void press(boolean linkOn, String device, String name, long now) {
        clear();
        pressedAt = now;
        if (device == null) kind = PAIR_FIRST;
        else if (!linkOn) kind = LINK_OFF;
        else {
            kind = CHECK;
            askDevice = device;
            askName = name == null ? "" : name;
            Ring r = new Ring();
            r.next = now;
            r.until = now + FOR_MS;
            ringing.put(device, r);
        }
    }

    /** With the phone OK would knock at: one that is too old says so instead of what it could never do. */
    int state(long now, String target) {
        int s = state(now);
        String who = kind == CHECK && s != IDLE ? askDevice : target;
        return (s == IDLE || s == CHECK || s == NO_ANSWER) && older(versions.get(who), NEEDS_LINK) ? OLD_LINK : s;
    }

    int state(long now) {
        if (kind == IDLE || now - pressedAt >= ASK_MS) return IDLE;
        if (kind != CHECK) return kind;
        if (taken) return FINISH;
        return now - pressedAt >= QUIET_MS ? NO_ANSWER : CHECK;
    }

    String phone() { return askName; }

    /** Signed in: forget the ask. */
    void clear() {
        if (kind == CHECK) ringing.remove(askDevice);
        kind = IDLE;
        askDevice = askName = "";
        taken = false;
    }

    /** GET /replies from this phone. True once per OK press, for the phone that was knocked and can read it. */
    boolean take(String device, boolean understands, long now) {
        ringing.remove(device);
        if (!understands || kind != CHECK || taken || !askDevice.equals(device) || now - pressedAt >= ASK_MS) return false;
        taken = true;
        return true;
    }

    /** A reply or an open request waits. Knocks only if the phone has not polled by then, for ten seconds at most. */
    void waits(String device, long now) {
        if (device == null || device.isEmpty()) return;
        Ring r = ringing.get(device);
        if (r == null) {
            if (ringing.size() >= MAX_PHONES) return;
            r = new Ring();
            r.next = now + ITEM_AFTER_MS;
            ringing.put(device, r);
        }
        r.until = Math.max(r.until, now + ITEM_FOR_MS);
    }

    /** The addresses to knock at now. */
    List<InetAddress> due(long now) {
        List<InetAddress> out = new ArrayList<>();
        for (Iterator<java.util.Map.Entry<String, Ring>> i = ringing.entrySet().iterator(); i.hasNext(); ) {
            java.util.Map.Entry<String, Ring> e = i.next();
            Ring r = e.getValue();
            if (now >= r.until) i.remove();
            else if (now >= r.next) {
                InetAddress to = at.get(e.getKey());
                if (to != null) out.add(to);
                r.next = now + EVERY_MS;
            }
        }
        return out;
    }

    /** Milliseconds until due() has something to do, -1 when nobody is being knocked. */
    long nextIn(long now) {
        long best = -1;
        for (Ring r : ringing.values()) {
            long in = Math.max(0, Math.min(r.next, r.until) - now);
            if (best < 0 || in < best) best = in;
        }
        return best;
    }

    void stop() { ringing.clear(); }

    /** The body of GET /replies with the ask added. Phones that do not know "asks" ignore it. */
    static String withAsk(String replies) {
        return replies.substring(0, replies.length() - 1) + ",\"asks\":[\"spotify\"]}";
    }
}
