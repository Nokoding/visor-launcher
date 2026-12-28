package com.nokoding.deck;

import java.util.Locale;

/**
 * 2.23: the Discord guess, all of it in this one class so it can be tuned in one place once the user has read
 * the raw fields in NOTIFICATION LAB. UNVERIFIED: Discord has no clean notification format to rely on and nothing
 * here has been checked against a real Discord notification. Pure Java.
 *
 * DM: the notification looks like a chat message (category message or none), it is not a group conversation, and
 * neither the title nor the conversation title carries a server or channel marker (a '#'). Mention: the title,
 * the conversation title or the text says "mentioned you".
 */
final class DiscordGuess {
    private DiscordGuess() {}

    static final String MENTION_PHRASE = "mentioned you";

    static boolean isDiscord(String pkg) { return pkg != null && (pkg.equals(NoteModel.DISCORD) || pkg.startsWith(NoteModel.DISCORD + ".")); }

    private static boolean marker(String s) { return s != null && s.indexOf('#') >= 0; }

    static boolean dm(String category, String title, String convTitle, boolean group) {
        if (category != null && !category.isEmpty() && !"msg".equals(category) && !"message".equals(category)) return false;
        if (group) return false;
        return !marker(title) && !marker(convTitle);
    }

    static boolean mention(String title, String convTitle, String text) {
        return has(title) || has(convTitle) || has(text);
    }

    private static boolean has(String s) { return s != null && s.toLowerCase(Locale.ROOT).contains(MENTION_PHRASE); }

    /** The guess for any app other than Discord: a chat message that is not a group counts as a DM. */
    static boolean dmGeneric(String category, boolean group) {
        return ("msg".equals(category) || "message".equals(category)) && !group;
    }
}
