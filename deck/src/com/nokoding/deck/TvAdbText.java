package com.nokoding.deck;

/** 2.53: the words of the one tap: the card, the reasons a phone is told, the LINK LOG lines. Pure Java. */
final class TvAdbText {
    private TvAdbText() {}

    static final int NAME_MAX = 30;

    /** Letters, digits and a few signs only, so a name cannot add lines or pretend to be part of the question. */
    static String name(String raw) {
        StringBuilder b = new StringBuilder();
        String s = raw == null ? "" : raw;
        for (int i = 0; i < s.length() && b.length() < NAME_MAX; i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '_' || c == '.' || c == '\'') b.append(c);
        }
        String out = b.toString().trim();
        return out.isEmpty() ? "A PHONE" : out;
    }

    static String question(String name) { return "LET " + name.toUpperCase(java.util.Locale.ROOT) + " RUN COMMANDS ON THIS TV?"; }

    static final String WHAT = "It could install and remove apps, change settings and read files.";
    static final String KEYS = "OK on the remote allows. Back refuses.";
    static final String UNCHECKED = "Visor cannot check that press. Use the TV box's own remote or a paired gamepad.";

    static String code(String code) { return "The phone must show this code: " + code; }

    /** The plain reason behind a word of TvAdbDesk.why. */
    static String reason(String why) {
        switch (why) {
            case "noadb": return "VISOR HAS NO ADB CONNECTION. ON THE TV: ADB LAB, START PAIRING";
            case "wifioff": return "WIRELESS DEBUGGING IS OFF ON THE TV. TURN IT ON, THEN ADB LAB, CONNECT";
            case "noport": return "THE TV COULD NOT FIND ITS WIRELESS DEBUGGING PORT. TURN WIRELESS DEBUGGING OFF AND ON, THEN TRY AGAIN";
            case "nocheck": return "THIS TV IS TOO OLD TO CHECK WHO PRESSES OK. PAIR BY HAND";
            case "nocard": return "THE TV COULD NOT SHOW THE QUESTION. WAKE IT, PRESS HOME AND TRY AGAIN";
            case "closed": return "THE QUESTION WAS CLOSED ON THE TV";
            case "noanswer": return "NOBODY ANSWERED ON THE TV";
            case "helper": return "THE TV COULD NOT OPEN PAIRING. TRY AGAIN, OR PAIR BY HAND";
            case "window": return "THE PAIRING TIME RAN OUT";
            case "pairfail": return "THE PHONE COULD NOT PAIR";
            case "forgotten": return "THIS PHONE WAS JUST FORGOTTEN ON THE TV";
            case "unpaired": return "THIS PHONE IS NO LONGER PAIRED WITH VISOR";
            default: return "THE TV TOOK TOO LONG";
        }
    }

    /** One LINK LOG line. Callers pass only a step and a cleaned name or a reason word: never a password, key or token. */
    static String log(String step, String detail) { return "PHONE ADB: " + step + (detail == null || detail.isEmpty() ? "" : "  " + detail); }

    /** The countdown line under the question. */
    static String left(long ms) { return ((ms + 999) / 1000) + " seconds left"; }
}
