package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.os.Build;

/**
 * The Wi-Fi lock that keeps the phone's Wi-Fi out of power save, so a note leaves without waiting for the radio to wake. It is held
 * only while a TV is paired, the link service runs and the SETTINGS switch LOW LATENCY is on. It costs battery.
 * Android 14 and later replace the old high performance lock with the low latency lock, and that one works only while the app is in
 * the foreground with the screen on (Android's Wi-Fi low latency documentation). So on Android 14 and later this lock does little
 * for a note that arrives with the screen off. On Android 9 to 13 the high performance lock holds with the screen off too.
 * Holding any Wi-Fi lock needs the WAKE_LOCK permission, a normal permission with no prompt.
 */
final class LowLatency {
    private static WifiManager.WifiLock lock;

    private LowLatency() {}

    /** True when the lock should be held for these preferences. */
    static boolean wanted(SharedPreferences sp) {
        return Prefs.lowLatency(sp) && Prefs.token(sp) != null;
    }

    static synchronized boolean held() {
        return lock != null && lock.isHeld();
    }

    /** Takes or drops the lock to match want. Never throws. */
    @SuppressWarnings("deprecation") // WIFI_MODE_FULL_HIGH_PERF is the one that works with the screen off before Android 14
    static synchronized void update(Context c, boolean want) {
        if (!want) {
            release();
            return;
        }
        if (held()) return;
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return;
            int mode = Build.VERSION.SDK_INT >= 34 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            lock = wm.createWifiLock(mode, "visorlink-note");
            lock.setReferenceCounted(false);
            lock.acquire();
        } catch (RuntimeException e) {
            lock = null; // a phone that refuses the lock still sends notes, just without it
        }
    }

    static synchronized void release() {
        if (lock != null) {
            try {
                if (lock.isHeld()) lock.release();
            } catch (RuntimeException ignored) {
                // already released
            }
            lock = null;
        }
    }
}
