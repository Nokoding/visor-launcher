package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Random;

/**
 * 2.23 Visor Link pairing, pure Java. The TV keeps a list of paired devices and a short pairing window.
 *
 * The window: PAIR NEW DEVICE opens it for WINDOW_MS with a fresh 6 digit code. A phone sends the code to
 * POST /pair and gets a token (32 random bytes, 64 hex characters) made by the TV, one per device. The TV
 * stores only the SHA-256 of the token, so a copy of the saved list cannot send notes. More than MAX_WRONG
 * wrong codes close the window. Every later request carries the token in X-Visor-Token and is looked up by
 * its hash. Removing a device makes its token unknown (401).
 *
 * Saved as lines "id TAB name TAB hash TAB pairedMs TAB lastSeenMs", one device a line. A bad line is skipped.
 */
final class PairBook {
    static final long WINDOW_MS = 120_000;
    static final int MAX_WRONG = 5, MAX_DEVICES = 12, MAX_NAME = 40, MAX_SAVED = 6000;
    static final int OK = 200, FORBIDDEN = 403, TOO_MANY = 429, FULL = 409, BAD = 400;

    static final class Device {
        String id = "", name = "", hash = "";
        long pairedAt, lastSeen;
    }

    static final class Result {
        int status;
        String token = "", id = "";
    }

    final ArrayList<Device> devices = new ArrayList<>();
    private String code = "";
    private long openUntil;
    private int wrong;

    // ------------------------------------------------------------------ the window

    /** Opens the pairing window and returns its code. */
    String open(long now, Random r) {
        code = NoteLink.newCode(r);
        openUntil = now + WINDOW_MS;
        wrong = 0;
        return code;
    }

    void close() { code = ""; openUntil = 0; wrong = 0; }

    boolean isOpen(long now) { return !code.isEmpty() && now < openUntil; }

    String code() { return code; }

    long remainingMs(long now) { return isOpen(now) ? openUntil - now : 0; }

    int wrongTries() { return wrong; }

    // ------------------------------------------------------------------ pairing

    /**
     * One POST /pair. Works only while the window is open. A wrong code is 403, the one after MAX_WRONG wrong
     * ones is 429 and closes the window. A good code makes a device with a new token and closes the window.
     */
    Result pair(String tryCode, String name, long wallNow, long now, Random r) {
        Result res = new Result();
        if (!isOpen(now)) { res.status = FORBIDDEN; return res; }
        if (!NoteLink.validCode(tryCode) || !NoteLink.constantTimeEquals(tryCode, code)) {
            wrong++;
            if (wrong > MAX_WRONG) { close(); res.status = TOO_MANY; } else res.status = FORBIDDEN;
            return res;
        }
        if (devices.size() >= MAX_DEVICES) { res.status = FULL; return res; }
        Device d = new Device();
        d.id = NoteLink.newId(r);
        d.name = deviceName(name);
        String token = NoteLink.newToken(r);
        d.hash = NoteLink.sha256Hex(token);
        d.pairedAt = wallNow;
        d.lastSeen = 0;
        devices.add(d);
        close();
        res.status = OK;
        res.token = token;
        res.id = d.id;
        return res;
    }

    static String deviceName(String n) {
        String s = NoteModel.clean(n, MAX_NAME).replace('\t', ' ');
        return s.isEmpty() ? "Phone" : s;
    }

    // ------------------------------------------------------------------ requests

    /** The device that owns this token, or null. Looks at every device so the time does not tell which one matched. Marks it seen. */
    Device auth(String token, long wallNow) {
        if (!NoteLink.validToken(token)) return null;
        String h = NoteLink.sha256Hex(token);
        Device hit = null;
        for (Device d : devices) if (NoteLink.constantTimeEquals(h, d.hash)) hit = d;
        if (hit != null) hit.lastSeen = wallNow;
        return hit;
    }

    boolean remove(String id) {
        for (int i = 0; i < devices.size(); i++) if (devices.get(i).id.equals(id)) { devices.remove(i); return true; }
        return false;
    }

    void removeAll() { devices.clear(); }

    // ------------------------------------------------------------------ saving

    String save() {
        StringBuilder b = new StringBuilder();
        for (Device d : devices) {
            if (b.length() > 0) b.append('\n');
            b.append(d.id).append('\t').append(d.name).append('\t').append(d.hash).append('\t').append(d.pairedAt).append('\t').append(d.lastSeen);
        }
        return b.toString();
    }

    static PairBook load(String s) {
        PairBook p = new PairBook();
        if (s == null || s.isEmpty() || s.length() > MAX_SAVED) return p;
        for (String line : s.split("\n")) {
            String[] f = line.split("\t", -1);
            if (f.length != 5 || p.devices.size() >= MAX_DEVICES) continue;
            try {
                if (!NoteLink.isHex(f[0], 8) || !NoteLink.isHex(f[2], 64)) continue;
                Device d = new Device();
                d.id = f[0];
                d.name = deviceName(f[1]);
                d.hash = f[2];
                d.pairedAt = Long.parseLong(f[3]);
                d.lastSeen = Long.parseLong(f[4]);
                p.devices.add(d);
            } catch (NumberFormatException ignored) {
                // skip the line
            }
        }
        return p;
    }

    /** "3 DAYS AGO" style text for the list, from two wall clock times. */
    static String ago(long then, long now) {
        if (then <= 0) return "NEVER";
        long s = Math.max(0, (now - then) / 1000);
        if (s < 60) return "JUST NOW";
        if (s < 3600) return (s / 60) + " MIN AGO";
        if (s < 86400) return (s / 3600) + " H AGO";
        long d = s / 86400;
        return d + (d == 1 ? " DAY AGO" : " DAYS AGO");
    }
}
