package com.nokoding.visorlink;

import java.util.Locale;

/**
 * The Discord detection heuristic, all in one class. It is a guess, not a fact: nothing here was
 * checked against a real Discord notification. Starting point from the Deck spec: category message
 * and no channel or server marker in the title means a DM; "mentioned you" in the text or title
 * means a mention.
 */
final class DiscordGuess {
    static final String PKG = "com.discord";

    private DiscordGuess() {}

    static boolean isDiscord(String pkg) {
        return pkg != null && (pkg.equals(PKG) || pkg.startsWith(PKG + "."));
    }

    /** A channel marker: Discord writes server channels as "#channel". */
    static boolean hasChannelMarker(String s) {
        return s != null && s.indexOf('#') >= 0;
    }

    /**
     * Direct message guess. A missing category counts like a message, because Discord's own
     * category is not verified. A group conversation or any '#' in the title or conversation title
     * means a server channel or a group, so not a DM.
     */
    static boolean dm(String category, String title, String conv, boolean isGroup) {
        boolean msg = category == null || category.isEmpty() || NoteRules.CAT_MESSAGE.equals(category);
        if (!msg || isGroup) return false;
        return !hasChannelMarker(title) && !hasChannelMarker(conv);
    }

    /** Mention guess: the phrase "mentioned you" in the title, the conversation title or the text. */
    static boolean mention(String title, String conv, String text) {
        return has(title, "mentioned you") || has(conv, "mentioned you") || has(text, "mentioned you");
    }

    private static boolean has(String s, String what) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(what);
    }
}
