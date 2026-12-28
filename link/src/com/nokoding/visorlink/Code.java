package com.nokoding.visorlink;

/** The 6 digit pairing code the TV shows. Pure Java. */
final class Code {
    static final int LENGTH = 6;

    private Code() {}

    /** Trims the code. Null becomes the empty string. */
    static String normalize(String raw) {
        return raw == null ? "" : raw.trim();
    }

    /** True for exactly 6 ASCII digits (after trimming). */
    static boolean valid(String raw) {
        String s = normalize(raw);
        if (s.length() != LENGTH) return false;
        for (int i = 0; i < LENGTH; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }
}
