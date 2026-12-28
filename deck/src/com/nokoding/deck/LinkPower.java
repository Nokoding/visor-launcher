package com.nokoding.deck;

import android.app.AppOpsManager;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.PowerManager;
import android.view.Display;

/**
 * 2.29: reads the power state of the box for the LINK LOG. Every question is asked alone, so one that this Android cannot answer
 * shows as a question mark and the others still work. Read only. Nothing is changed here.
 */
final class LinkPower {
    private LinkPower() {}

    private static int yn(boolean b) { return b ? 1 : 0; }

    /** The power line for the log. sleptMs is the CPU deep sleep time since the last check, or a negative number when not known. */
    static String line(Context c, long sleptMs) {
        int doze = -1, light = -1, saver = -1, lps = -1, lpsEx = -1, batt = -1, bucket = -1, inter = -1;
        PowerManager pm = null;
        try { pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE); } catch (Throwable ignored) {}
        if (pm != null) {
            try { doze = yn(pm.isDeviceIdleMode()); } catch (Throwable ignored) {}
            try { if (Build.VERSION.SDK_INT >= 33) light = yn(pm.isDeviceLightIdleMode()); } catch (Throwable ignored) {}
            try { saver = yn(pm.isPowerSaveMode()); } catch (Throwable ignored) {}
            try { if (Build.VERSION.SDK_INT >= 34) lps = yn(pm.isLowPowerStandbyEnabled()); } catch (Throwable ignored) {}
            try { if (Build.VERSION.SDK_INT >= 34) lpsEx = yn(pm.isExemptFromLowPowerStandby()); } catch (Throwable ignored) {}
            try { batt = yn(pm.isIgnoringBatteryOptimizations(c.getPackageName())); } catch (Throwable ignored) {}
            try { inter = yn(pm.isInteractive()); } catch (Throwable ignored) {}
        }
        try {
            UsageStatsManager us = (UsageStatsManager) c.getSystemService(Context.USAGE_STATS_SERVICE);
            if (us != null) bucket = us.getAppStandbyBucket();
        } catch (Throwable ignored) {}
        return LinkLogFmt.power(doze, light, saver, lps, lpsEx, batt, bucket, inter, sleptMs);
    }

    /** True when Low Power Standby is on, false when off or not known. */
    static boolean lowPowerStandby(Context c) {
        try {
            if (Build.VERSION.SDK_INT < 34) return false;
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isLowPowerStandbyEnabled();
        } catch (Throwable t) {
            return false;
        }
    }

    /** The display state of the main display (Display.STATE_*), 0 when not known. */
    static int displayState(Context c) {
        try {
            DisplayManager dm = (DisplayManager) c.getSystemService(Context.DISPLAY_SERVICE);
            Display d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
            return d == null ? 0 : d.getState();
        } catch (Throwable t) {
            return 0;
        }
    }

    /** The mode of the TURN_SCREEN_ON appop as a name: ALLOW, IGNORE, DENY, DEFAULT, FOREGROUND or UNKNOWN. */
    @SuppressWarnings("deprecation")
    static String turnScreenOnAppop(Context c) {
        try {
            AppOpsManager ao = (AppOpsManager) c.getSystemService(Context.APP_OPS_SERVICE);
            if (ao == null) return "UNKNOWN";
            int uid = c.getApplicationInfo().uid;
            int mode = Build.VERSION.SDK_INT >= 29
                    ? ao.unsafeCheckOpNoThrow("android:turn_screen_on", uid, c.getPackageName())
                    : ao.checkOpNoThrow("android:turn_screen_on", uid, c.getPackageName());
            return WakeVerify.modeName(mode);
        } catch (Throwable t) {
            return "UNKNOWN";
        }
    }
}
