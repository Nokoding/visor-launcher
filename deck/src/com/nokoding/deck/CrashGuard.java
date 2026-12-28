package com.nokoding.deck;

/**
 * 2.40: two crashes at start in a row open the SAFE MENU instead of the home screen. A crash counts when it happens in the
 * first START_MS after the home screen was created. Living past that clears the count, and so does a new version. Pure Java.
 */
final class CrashGuard {
    private CrashGuard() {}

    static final long START_MS = 15000;
    static final int LIMIT = 2;

    /** The count that still applies: a count made by another version is forgotten. */
    static int current(int stored, long storedCode, long code) { return storedCode == code && stored > 0 ? stored : 0; }

    /** The count after a crash, aliveMs after the home screen was created. */
    static int afterCrash(int count, long aliveMs) { return aliveMs >= 0 && aliveMs < START_MS ? count + 1 : count; }

    static boolean safe(int count) { return count >= LIMIT; }
}
