package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1.3: the per app rules on the phone, with Deck's names: DM AND MENTION ONLY, MUTE FOR 1 HOUR and KEEP. Saved in one plain
 * string, "pkg=mode,keep,mutedUntil ...". Pure Java. Bad entries are skipped.
 */
final class AppRules {
    static final int DEFAULT = 0, ALL = 1, DM_MENTION = 2;
    static final long MUTE_MS = 3_600_000L;
    static final int MAX_LEN = 20000;

    private static final class Rule {
        int mode;
        boolean keep;
        long muteUntil;
    }

    private final HashMap<String, Rule> rules = new HashMap<String, Rule>();

    static AppRules load(String s) {
        AppRules out = new AppRules();
        if (s == null || s.length() > MAX_LEN) return out;
        for (String part : s.split(" ")) {
            int eq = part.indexOf('=');
            if (eq <= 0) continue;
            String[] v = part.substring(eq + 1).split(",");
            if (v.length != 3) continue;
            try {
                Rule r = new Rule();
                r.mode = Integer.parseInt(v[0]);
                if (r.mode < DEFAULT || r.mode > DM_MENTION) continue;
                r.keep = "1".equals(v[1]);
                r.muteUntil = Math.max(0, Long.parseLong(v[2]));
                out.rules.put(part.substring(0, eq), r);
            } catch (NumberFormatException skip) {
                // a bad entry is skipped
            }
        }
        return out;
    }

    String save(long now) {
        List<String> keys = new ArrayList<String>(rules.keySet());
        Collections.sort(keys);
        StringBuilder b = new StringBuilder();
        for (String k : keys) {
            Rule r = rules.get(k);
            long mute = r.muteUntil > now ? r.muteUntil : 0;
            if (r.mode == DEFAULT && !r.keep && mute == 0) continue;
            if (b.length() > 0) b.append(' ');
            b.append(k).append('=').append(r.mode).append(',').append(r.keep ? 1 : 0).append(',').append(mute);
        }
        return b.toString();
    }

    private Rule edit(String pkg) {
        Rule r = rules.get(pkg);
        if (r == null) {
            r = new Rule();
            rules.put(pkg, r);
        }
        return r;
    }

    /** ALL or DM_MENTION. With no saved choice Discord follows discordDefaultDm and every other app sends all. */
    int mode(String pkg, boolean discordDefaultDm) {
        Rule r = rules.get(pkg);
        if (r != null && r.mode != DEFAULT) return r.mode;
        return discordDefaultDm && DiscordGuess.isDiscord(pkg) ? DM_MENTION : ALL;
    }

    boolean keep(String pkg) {
        Rule r = rules.get(pkg);
        return r != null && r.keep;
    }

    boolean muted(String pkg, long now) {
        Rule r = rules.get(pkg);
        return r != null && now < r.muteUntil;
    }

    void setMode(String pkg, int mode) { edit(pkg).mode = mode; }

    void setKeep(String pkg, boolean keep) { edit(pkg).keep = keep; }

    void mute(String pkg, long now) { edit(pkg).muteUntil = now + MUTE_MS; }

    void unmute(String pkg) { edit(pkg).muteUntil = 0; }

    Map<String, String> summaries(long now, boolean discordDefaultDm) {
        Map<String, String> out = new HashMap<String, String>();
        for (String k : rules.keySet()) out.put(k, summary(k, now, discordDefaultDm));
        return out;
    }

    String summary(String pkg, long now, boolean discordDefaultDm) {
        String s = mode(pkg, discordDefaultDm) == DM_MENTION ? "DM AND MENTION ONLY" : "ALL NOTES";
        if (keep(pkg)) s += ", KEEP";
        if (muted(pkg, now)) s += ", MUTED";
        return s;
    }
}
