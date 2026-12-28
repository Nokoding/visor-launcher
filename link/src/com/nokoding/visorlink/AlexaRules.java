package com.nokoding.visorlink;

/** 1.11: does this notification go to the Echo? Pure Java. The TV's rules are separate: the Echo works without a TV. */
final class AlexaRules {
    private AlexaRules() {}

    static final class Config {
        boolean on, ready, onlyDm = true, screenOff = true, wifiOnly = true, quiet;
        int quietFrom = 23 * 60, quietTo = 8 * 60;
        AlexaPeople people = new AlexaPeople();
    }

    /** Minutes of the day. The end is not included, and the same start and end is no quiet time. */
    static boolean quiet(int from, int to, int now) {
        return from < to ? now >= from && now < to : from > to && (now >= from || now < to);
    }

    static boolean message(NoteInput n) {
        return n != null && DiscordGuess.isDiscord(n.pkg) && !n.ongoing && !n.groupSummary && !NoteRules.quietCategory(n.category)
                && !NoteRules.CAT_CALL.equals(n.category) && n.text != null && !n.text.trim().isEmpty();
    }

    /** "ok", or why not. The reasons hold no names, so they may go into the log. */
    static String decide(NoteInput n, Config c, boolean dnd, boolean screenOn, boolean wifi, int minute) {
        if (!c.on) return "off";
        if (!c.ready) return "not set up";
        if (!message(n)) return "not a message";
        if (dnd) return "do not disturb";
        if (c.screenOff && screenOn) return "screen on";
        if (c.wifiOnly && !wifi) return "not on wifi";
        if (c.quiet && quiet(c.quietFrom, c.quietTo, minute)) return "quiet hours";
        if (c.onlyDm && !DiscordGuess.dm(n.category, n.title, n.conv, n.isGroup) && !DiscordGuess.mention(n.title, n.conv, n.text)) return "not a dm or mention";
        if (!c.people.allows(AlexaSpeech.person(n.title))) return "person not wanted";
        return "ok";
    }
}
