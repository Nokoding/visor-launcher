package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 2.23: the per app notification rules, saved in two plain strings. Pure Java.
 *
 * Rules: "pkg=N pkg=N ...", N is the wake rule (0 NEVER WAKE, 1 DM AND MENTION ONLY, 2 ALWAYS WAKE) plus 4 when
 * the app is on the KEEP list (its notes never time out). An app with no entry has NoteModel.defaultRule.
 * Mutes: "pkg=untilMs ...", the wall clock time a mute ends. Bad input never throws: a bad entry is skipped,
 * and a string that is too long reads as empty.
 */
final class NoteRules {
    static final int MAX_LEN = 12000, MAX_ENTRIES = 150;
    static final long MUTE_MS = NoteModel.HOUR_MS;

    private final HashMap<String, Integer> rule = new HashMap<>();
    private final HashMap<String, Long> mute = new HashMap<>();

    static boolean plainPkg(String s) {
        if (s == null || s.isEmpty() || s.length() > 200) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '.' || c == '_';
            if (!ok) return false;
        }
        return true;
    }

    static NoteRules load(String rules, String mutes) {
        NoteRules r = new NoteRules();
        if (rules != null && rules.length() <= MAX_LEN) {
            for (String part : rules.trim().split(" ")) {
                int eq = part.indexOf('=');
                if (eq <= 0 || r.rule.size() >= MAX_ENTRIES) continue;
                String pkg = part.substring(0, eq);
                if (!plainPkg(pkg)) continue;
                try {
                    int v = Integer.parseInt(part.substring(eq + 1));
                    if (v < 0 || v > 6 || (v & 3) == 3) continue;   // rule 0..2 plus 4 for KEEP
                    r.rule.put(pkg, v);
                } catch (NumberFormatException skip) {
                    // a bad entry is skipped
                }
            }
        }
        if (mutes != null && mutes.length() <= MAX_LEN) {
            for (String part : mutes.trim().split(" ")) {
                int eq = part.indexOf('=');
                if (eq <= 0 || r.mute.size() >= MAX_ENTRIES) continue;
                String pkg = part.substring(0, eq);
                if (!plainPkg(pkg)) continue;
                try {
                    long until = Long.parseLong(part.substring(eq + 1));
                    if (until > 0) r.mute.put(pkg, until);
                } catch (NumberFormatException skip) {
                    // a bad entry is skipped
                }
            }
        }
        return r;
    }

    private static String join(Map<String, ?> m) {
        List<String> keys = new ArrayList<>(m.keySet());
        Collections.sort(keys);
        StringBuilder b = new StringBuilder();
        for (String k : keys) {
            if (b.length() > 0) b.append(' ');
            b.append(k).append('=').append(m.get(k));
        }
        return b.toString();
    }

    String saveRules() { return join(rule); }

    /** Saves the mutes that have not ended yet. */
    String saveMutes(long wallNow) {
        HashMap<String, Long> live = new HashMap<>();
        for (Map.Entry<String, Long> e : mute.entrySet()) if (e.getValue() > wallNow) live.put(e.getKey(), e.getValue());
        return join(live);
    }

    /** The wake rule: the saved one, or the default for the app. */
    int rule(String pkg) {
        Integer v = rule.get(pkg);
        return v == null ? NoteModel.defaultRule(pkg) : (v & 3);
    }

    boolean keep(String pkg) {
        Integer v = rule.get(pkg);
        return v != null && (v & 4) != 0;
    }

    /** True when the app has a saved entry (it was changed from the default). */
    boolean changed(String pkg) { return rule.containsKey(pkg); }

    void setRule(String pkg, int wake) {
        if (!plainPkg(pkg) || wake < 0 || wake > 2) return;
        put(pkg, wake, keep(pkg));
    }

    void setKeep(String pkg, boolean keep) {
        if (!plainPkg(pkg)) return;
        put(pkg, rule(pkg), keep);
    }

    private void put(String pkg, int wake, boolean keep) {
        if (rule.size() >= MAX_ENTRIES && !rule.containsKey(pkg)) return;
        if (wake == NoteModel.defaultRule(pkg) && !keep) rule.remove(pkg);   // back to the default: nothing to store
        else rule.put(pkg, wake | (keep ? 4 : 0));
    }

    void mute(String pkg, long wallNow) {
        if (!plainPkg(pkg) || (mute.size() >= MAX_ENTRIES && !mute.containsKey(pkg))) return;
        mute.put(pkg, wallNow + MUTE_MS);
    }

    void unmute(String pkg) { mute.remove(pkg); }

    boolean muted(String pkg, long wallNow) {
        Long u = mute.get(pkg);
        return u != null && wallNow < u;
    }

    /** Every package with a saved rule or a live mute, sorted. */
    List<String> packages(long wallNow) {
        ArrayList<String> out = new ArrayList<>(rule.keySet());
        for (Map.Entry<String, Long> e : mute.entrySet()) if (e.getValue() > wallNow && !out.contains(e.getKey())) out.add(e.getKey());
        Collections.sort(out);
        return out;
    }
}
