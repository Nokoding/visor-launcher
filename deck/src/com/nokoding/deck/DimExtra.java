package com.nokoding.deck;

import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;

/**
 * 2.31: the two optional methods that use Android's own colour display service instead of the overlay, through
 * Settings.Secure. Deck holds WRITE_SECURE_SETTINGS after the adb grant, so it may write them.
 *
 * - Extra Dim: reduce_bright_colors_activated (0 or 1) and reduce_bright_colors_level (strength 0 to 100). It dims
 *   the panel's colours below the minimum brightness, and costs no overlay window.
 * - Night Display: night_display_activated (0 or 1) and night_display_color_temperature (Kelvin).
 *
 * UNVERIFIED on the onn box: nobody has run this on a TV. A Google TV build may have no such feature, may ignore the
 * values, or may keep them for good. So every write is read back, and a mismatch or an error counts as a failure and
 * the caller goes back to the overlay. Extra Dim's own reboot reset (reduce_bright_colors_persist_across_reboots) is
 * left alone, so a reboot clears it unless the user changed that.
 */
final class DimExtra {
    private DimExtra() {}

    static final String EXTRA_ON = "reduce_bright_colors_activated", EXTRA_LEVEL = "reduce_bright_colors_level";
    static final String NIGHT_ON = "night_display_activated", NIGHT_TEMP = "night_display_color_temperature";

    private static boolean put(ContentResolver cr, String key, int v) {
        try {
            if (!Settings.Secure.putInt(cr, key, v)) return false;
            return Settings.Secure.getInt(cr, key, Integer.MIN_VALUE) == v;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Writes the Extra Dim strength and turns it on (or off at 0). @return true when both values read back. */
    static boolean setExtra(Context c, int strength) {
        try {
            ContentResolver cr = c.getContentResolver();
            if (strength <= 0) return put(cr, EXTRA_ON, 0);
            int s = strength > 100 ? 100 : strength;
            return put(cr, EXTRA_LEVEL, s) && put(cr, EXTRA_ON, 1);
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean extraOn(Context c) {
        try { return Settings.Secure.getInt(c.getContentResolver(), EXTRA_ON, 0) == 1; } catch (Throwable t) { return false; }
    }

    /** Is the setting there and writable? Turns nothing on: it writes the value it already has. */
    static boolean probeExtra(Context c) {
        try {
            ContentResolver cr = c.getContentResolver();
            int lv = Settings.Secure.getInt(cr, EXTRA_LEVEL, 50);
            return put(cr, EXTRA_LEVEL, lv < 0 ? 0 : (lv > 100 ? 100 : lv));
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean setNightDisplay(Context c, boolean on, int kelvin) {
        try {
            ContentResolver cr = c.getContentResolver();
            if (!on) return put(cr, NIGHT_ON, 0);
            return put(cr, NIGHT_TEMP, kelvin) && put(cr, NIGHT_ON, 1);
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean nightDisplayOn(Context c) {
        try { return Settings.Secure.getInt(c.getContentResolver(), NIGHT_ON, 0) == 1; } catch (Throwable t) { return false; }
    }
}
