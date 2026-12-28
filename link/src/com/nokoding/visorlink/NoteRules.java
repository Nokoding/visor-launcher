package com.nokoding.visorlink;

import java.util.Set;

/** Decides whether a phone notification goes to the TV, and which flags it carries. Pure Java. */
final class NoteRules {
    static final String CAT_MESSAGE = "msg";
    static final String CAT_CALL = "call";
    static final String CAT_ALARM = "alarm";

    private NoteRules() {}

    /** The user's choices from the screen. */
    static final class Config {
        Set<String> apps = new java.util.HashSet<>();
        boolean discordOnlyDmMention = true;
        boolean skipWhileScreenOn = true;
        boolean onlyOnWifi = true;
        /** 1.3: FORWARD NOTIFICATIONS and DO NOT DISTURB. */
        boolean forward = true;
        boolean dnd;
        AppRules rules = new AppRules();
    }

    /** What the phone is doing right now. */
    static final class Env {
        String ownPkg = "";
        boolean screenOn;
        boolean onWifi;
        /** Wall clock, for MUTE FOR 1 HOUR. */
        long nowMs;
    }

    static final class Decision {
        boolean send;
        /** Why it was dropped, or "ok". For tests and debugging only. */
        String reason = "";
        boolean dm;
        boolean mention;
        boolean persistent;
        /** A phone call notification. The TV plays the CALL slot of the active preset for it (docs/packs-protocol.md). */
        boolean call;
    }

    private static Decision no(String reason) {
        Decision d = new Decision();
        d.reason = reason;
        return d;
    }

    static boolean isSystemPackage(String pkg) {
        return "android".equals(pkg) || "com.android.systemui".equals(pkg);
    }

    /** Categories that are never mirrored: media, progress bars, system and service chatter. */
    static boolean quietCategory(String c) {
        if (c == null) return false;
        return c.equals("transport") || c.equals("progress") || c.equals("sys") || c.equals("service")
                || c.equals("status") || c.equals("err");
    }

    static Decision decide(NoteInput n, Config c, Env e) {
        if (n == null) return no("null");
        if (n.pkg == null || n.pkg.isEmpty()) return no("no package");
        if (n.pkg.equals(e.ownPkg)) return no("own");
        if (isSystemPackage(n.pkg)) return no("system");
        if (n.ongoing) return no("ongoing");
        if (n.groupSummary) return no("group summary");
        if (quietCategory(n.category)) return no("category");
        if (!c.forward) return no("forwarding off");
        if (c.dnd) return no("do not disturb");
        if (!c.apps.contains(n.pkg)) return no("app not ticked");
        if (c.rules.muted(n.pkg, e.nowMs)) return no("muted");
        if (blank(n.title) && blank(n.text)) return no("empty");
        if (c.skipWhileScreenOn && e.screenOn) return no("screen on");
        if (c.onlyOnWifi && !e.onWifi) return no("not on wifi");

        Decision d = new Decision();
        boolean discord = DiscordGuess.isDiscord(n.pkg);
        if (discord) {
            d.dm = DiscordGuess.dm(n.category, n.title, n.conv, n.isGroup);
        } else {
            d.dm = CAT_MESSAGE.equals(n.category) && !n.isGroup;
        }
        d.mention = DiscordGuess.mention(n.title, n.conv, n.text);
        if (c.rules.mode(n.pkg, c.discordOnlyDmMention) == AppRules.DM_MENTION && !d.dm && !d.mention
                && !CAT_CALL.equals(n.category) && !CAT_ALARM.equals(n.category)) {
            return no(discord ? "discord not dm or mention" : "not dm or mention");
        }
        d.call = CAT_CALL.equals(n.category);
        d.persistent = d.call || CAT_ALARM.equals(n.category) || c.rules.keep(n.pkg);
        d.send = true;
        d.reason = "ok";
        return d;
    }

    private static boolean blank(String s) {
        return s == null || s.trim().isEmpty();
    }
}
