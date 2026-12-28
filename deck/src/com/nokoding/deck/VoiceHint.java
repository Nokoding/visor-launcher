package com.nokoding.deck;

/**
 * 2.43: the mic hint on a repliable note's flyout. It is there the whole time the flyout is open (2.38 to 2.42 swapped it
 * with the direction hint every 3 seconds, so the first 3 seconds showed no mic at all). Since 2.43.2 the line is plain
 * text, HOLD OK TO REPLY. The mic icon stays in the listening panel, its key lines and on collapsed cards. Pure Java.
 */
final class VoiceHint {
    /** 2.41: the key lines of the listening panel. {@link #ICON} is where the mic icon is drawn. */
    static final char ICON = '\u0001';

    private VoiceHint() {}

    /** The flyout hint. learnedName is null for the default REPLY KEY (hold OK), ok is the button's name. */
    static String line(String learnedName, String ok) { return "HOLD " + (learnedName == null ? ok : learnedName) + " TO REPLY"; }

    static String reviewKeys(int learned, String ok) {
        if (learned <= 0) return ok + " SENDS   HOLD " + ok + " REDOES   BACK CANCELS";
        return ok + " SENDS   " + ICON + " AGAIN REDOES   BACK CANCELS";
    }

    static String retryKeys(int learned, String ok) {
        return "HOLD " + (learned <= 0 ? ok : String.valueOf(ICON)) + " TO TRY AGAIN   BACK CLOSES";
    }
}
