package com.nokoding.visorlink;

/**
 * The pairing token the TV hands out. It is 64 lowercase hex characters (32 random bytes made by
 * the TV). The phone stores it as is and sends it in the X-Visor-Token header. The phone never
 * derives or hashes anything. Pure Java, no Android classes.
 */
final class Token {
    static final String HEADER = "X-Visor-Token";
    static final int LENGTH = 64;

    private Token() {}

    /** True for exactly 64 lowercase hex characters. */
    static boolean valid(String t) {
        if (t == null || t.length() != LENGTH) return false;
        for (int i = 0; i < LENGTH; i++) {
            char c = t.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) return false;
        }
        return true;
    }

    /** The value for the X-Visor-Token header, or null when the stored token is missing or malformed. */
    static String headerValue(String stored) {
        return valid(stored) ? stored : null;
    }
}
