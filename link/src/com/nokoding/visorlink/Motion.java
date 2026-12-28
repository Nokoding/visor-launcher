package com.nokoding.visorlink;

/**
 * The reduce motion decision and the animation timings. Pure Java. An animation runs only when the Settings switch ANIMATIONS
 * is on, the system animator scale is above zero and the system says animators are enabled (battery saver can turn them off).
 * Every animation lasts at most MAX_MS of real time, whatever the system scale does to it.
 */
final class Motion {
    static final long MAX_MS = 300;
    static final long TAB_MS = 220, CARD_MS = 200, PRESS_MS = 90, FLASH_MS = 160, CHIP_MS = 240, DETAIL_MS = 220, SPLASH_MS = 280;
    /** The gap between two cards sliding in, and the most a card ever waits. */
    static final long STAGGER_MS = 35, STAGGER_MAX_MS = 140;

    private Motion() {}

    /** True when animations should run. A scale that is not a number counts as zero. */
    static boolean enabled(float systemScale, boolean appSwitch, boolean systemEnabled) {
        if (!appSwitch || !systemEnabled) return false;
        if (Float.isNaN(systemScale) || Float.isInfinite(systemScale)) return false;
        return systemScale > 0f;
    }

    /**
     * The duration to give an animator. The system multiplies it by its animator scale, so the number given here is cut to
     * keep the real time at or under MAX_MS. 0 when animations are off.
     */
    static long duration(long wantedMs, float systemScale, boolean on) {
        if (!on || wantedMs <= 0 || Float.isNaN(systemScale) || systemScale <= 0f) return 0;
        long capped = Math.min(wantedMs, MAX_MS);
        if (systemScale > 1f) capped = Math.min(capped, (long) Math.floor(MAX_MS / systemScale));
        return Math.max(0, capped);
    }

    /** The start delay of card number index (0 for the first). Zero when animations are off. */
    static long stagger(int index, boolean on) {
        if (!on || index <= 0) return 0;
        return Math.min(STAGGER_MS * index, STAGGER_MAX_MS);
    }

    /** Total real time one staggered card needs: its delay plus its duration. Always under MAX_MS plus the stagger cap. */
    static long finishesBy(int index, long wantedMs, float systemScale, boolean on) {
        return stagger(index, on) + duration(wantedMs, systemScale, on);
    }
}
