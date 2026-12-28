package com.nokoding.deck;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 2.35 LOW BATTERY NOTE, the decisions. Pure Java. A controller gets one note at 20 percent or below and one at 10 or
 * below, each once per discharge. A threshold arms again when the level has climbed clearly above it (REARM points, so a
 * pad whose reading wobbles between 20 and 21 does not repeat). A reconnect alone changes nothing: after charging the
 * level is higher and that is what arms it again. No note while the pad says it is charging.
 */
final class BatteryAlert {
    static final int LOW = 20, CRITICAL = 10, REARM = 3, MAX_PADS = 8;
    private static final int SAID_LOW = 1, SAID_CRITICAL = 2;

    private final LinkedHashMap<String, Integer> said = new LinkedHashMap<>();

    /** Percent from Android's 0..1 capacity, or -1 when it cannot be told. */
    static int percent(float capacity) {
        if (capacity != capacity || capacity < 0f || capacity > 1f) return -1;
        return Math.round(capacity * 100f);
    }

    /** The percent to put in a note now, or -1 for no note. */
    int update(String pad, int percent, boolean charging) {
        if (pad == null || percent < 0 || percent > 100) return -1;
        String key = key(pad);
        Integer old = said.get(key);
        int mask = old == null ? 0 : old;
        if (percent >= LOW + REARM) mask &= ~SAID_LOW;
        if (percent >= CRITICAL + REARM) mask &= ~SAID_CRITICAL;
        int out = -1;
        if (!charging) {
            if (percent <= CRITICAL && (mask & SAID_CRITICAL) == 0) { mask |= SAID_LOW | SAID_CRITICAL; out = percent; }
            else if (percent <= LOW && (mask & SAID_LOW) == 0) { mask |= SAID_LOW; out = percent; }
        }
        said.remove(key);
        if (mask != 0) said.put(key, mask);
        while (said.size() > MAX_PADS) said.remove(said.keySet().iterator().next());
        return out;
    }

    static String text(int percent) { return "CONTROLLER BATTERY " + percent + "%, CHARGE IT SOON"; }

    private static String key(String pad) {
        String k = pad.replace(';', '_').replace('=', '_');
        return k.length() > 64 ? k.substring(0, 64) : k;
    }

    /** What has been said, to keep it across a restart of Deck. */
    String save() {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, Integer> e : said.entrySet()) {
            if (b.length() > 0) b.append(';');
            b.append(e.getKey()).append('=').append(e.getValue().intValue());
        }
        return b.toString();
    }

    static BatteryAlert load(String s) {
        BatteryAlert a = new BatteryAlert();
        if (s == null || s.length() > 2000) return a;
        for (String part : s.split(";")) {
            int eq = part.lastIndexOf('=');
            if (eq <= 0 || eq != part.length() - 2) continue;
            int m = part.charAt(eq + 1) - '0';
            if (m >= 1 && m <= 3 && a.said.size() < MAX_PADS) a.said.put(part.substring(0, eq), m);
        }
        return a;
    }
}
