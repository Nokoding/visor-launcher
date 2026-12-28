package com.nokoding.deck;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * 2.59 night light: the Android half that switches the real colour, on one worker thread so the calls keep their order.
 *
 * Whoever turned the colour on turns it off. A matrix Deck set is remembered with the box's boot count: it stays in
 * SurfaceFlinger when Deck restarts and is gone after a reboot. Night Display is remembered as 2.31 did (K_NIGHT_OWNED).
 * Not run on a TV.
 */
final class NightHost {
    private NightHost() {}

    static final int OK = 0, NO_ADB = 1, REFUSED = 2;

    interface Done { void done(int result); }

    private static Handler worker;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static synchronized Handler worker() {
        if (worker == null) {
            HandlerThread t = new HandlerThread("deck-night");
            t.start();
            worker = new Handler(t.getLooper());
        }
        return worker;
    }

    static void post(Runnable r) { worker().post(r); }

    static void drop(Runnable r) { if (r != null) worker().removeCallbacks(r); }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("deck", Context.MODE_PRIVATE); }

    /** True when Deck has paired with the TV's adb before. The public build never has. */
    static boolean adb(Context c) { return AdbAutoConnect.paired(c); }

    static boolean secure(Context c) {
        try { return c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED; }
        catch (Throwable t) { return false; }
    }

    private static int boot(Context c) {
        try { return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -2); }
        catch (Throwable t) { return -2; }
    }

    static boolean matrixOwned(Context c) { return prefs(c).getInt(DimConfig.K_MATRIX_BOOT, -1) == boot(c); }

    private static void own(Context c, boolean on) {
        SharedPreferences.Editor e = prefs(c).edit();
        if (on) e.putInt(DimConfig.K_MATRIX_BOOT, boot(c)); else e.remove(DimConfig.K_MATRIX_BOOT);
        e.apply();
    }

    /** The GPU switch Deck set since the box started, or 0. A restart clears both. */
    static int gpuOwned(Context c) { return prefs(c).getInt(DimConfig.K_GPU_BOOT, -1) == boot(c) ? prefs(c).getInt(DimConfig.K_GPU, 0) : 0; }

    /** 2.60: the GPU way fix on, or every one Deck set off (FIX_NONE). Call on the worker only. */
    static int gpu(Context c, int fix) {
        int had = gpuOwned(c);
        if (had == 0 && fix == NightLadder.FIX_NONE) return OK;
        if (!AdbAutoConnect.ensure(c)) return NO_ADB;
        if (had != 0 && had != fix) {
            if (!gpuSend(had, false)) return AdbBridges.get().connected() ? REFUSED : NO_ADB;
            prefs(c).edit().remove(DimConfig.K_GPU_BOOT).remove(DimConfig.K_GPU).apply();
        }
        if (fix == NightLadder.FIX_NONE) return OK;
        prefs(c).edit().putInt(DimConfig.K_GPU, fix).putInt(DimConfig.K_GPU_BOOT, boot(c)).apply();   // before the call, as own() does
        if (gpuSend(fix, true)) return OK;
        if (!AdbBridges.get().connected()) return NO_ADB;
        if (had != fix) prefs(c).edit().remove(DimConfig.K_GPU_BOOT).remove(DimConfig.K_GPU).apply();
        return REFUSED;
    }

    private static boolean gpuSend(int fix, boolean on) {
        AdbResult r = AdbBridges.shell(NightLadder.gpuCommand(fix, on));
        return r.isOk() && NightLadder.gpuTaken(fix, on, r.text);
    }

    static boolean displayOwned(Context c) { return prefs(c).getBoolean(DimConfig.K_NIGHT_OWNED, false); }

    /** The box's own night light is on and Deck did not switch it on. */
    static boolean boxOwn(Context c) { return !displayOwned(c) && DimExtra.nightDisplayOn(c); }

    /**
     * Sends a line of matrix calls. One retry a second later, then it counts as failed. reset is true when the line ends
     * on the normal colours. Call on the worker only.
     */
    static int matrix(Context c, String cmd, int calls, boolean reset) {
        if (cmd == null) return REFUSED;
        boolean had = matrixOwned(c);
        for (int t = 0; t < 2; t++) {
            if (!AdbAutoConnect.ensure(c)) return NO_ADB;
            own(c, true);   // before the call, so a death half way still gets undone
            AdbResult r = AdbBridges.nightColor(cmd);
            if (r.isOk() && NightColor.accepted(r.text, calls)) {
                if (reset) own(c, false);
                return OK;
            }
            if (t == 0) SystemClock.sleep(1000);
        }
        if (!AdbBridges.get().connected()) return NO_ADB;
        if (!had) own(c, false);   // SurfaceFlinger never took one, so there is nothing to undo
        return REFUSED;
    }

    /** Night Display on at a temperature, or off. fadeFrom above 0 steps the temperature there over about 2 seconds. */
    static int display(Context c, boolean on, int kelvin, int fadeFrom) {
        for (int t = 0; t < 2; t++) {
            boolean ok;
            if (!on) {
                ok = DimExtra.setNightDisplay(c, false, 0);
                if (ok) prefs(c).edit().putBoolean(DimConfig.K_NIGHT_OWNED, false).apply();
            } else {
                prefs(c).edit().putBoolean(DimConfig.K_NIGHT_OWNED, true).apply();
                ok = true;
                for (int i = 1; fadeFrom > 0 && i < 10 && ok; i++) {
                    ok = DimExtra.setNightDisplay(c, true, Math.round(fadeFrom + (kelvin - fadeFrom) * i / 10f));
                    SystemClock.sleep(200);
                }
                ok = ok && DimExtra.setNightDisplay(c, true, kelvin);
            }
            if (ok) return OK;
            if (t == 0) SystemClock.sleep(1000);
        }
        return REFUSED;
    }

    static void answer(final Done d, final int result) {
        if (d != null) MAIN.post(() -> { try { d.done(result); } catch (Throwable ignored) {} });
    }

    /** EMERGENCY SAFE MENU, NORMAL COLORS: night light off and every colour Deck may have set taken back. */
    static void normalColors(Context c, final Done d) {
        final Context app = c.getApplicationContext();
        prefs(app).edit().putBoolean(DimConfig.K_NIGHT, false).putBoolean(DimConfig.K_BY_HAND, true).apply();
        try { DimHub h = DimHub.peek(); if (h != null && h.started()) { h.testEnd(-1); h.setNight(false, false); } } catch (Throwable ignored) {}
        post(() -> {
            int res = OK;
            try {
                if (displayOwned(app)) res = display(app, false, 0, 0);
                if (adb(app)) { int m = matrix(app, NightColor.RESET, 1, true); if (matrixOwned(app)) res = m; }
                else if (matrixOwned(app)) res = NO_ADB;
                int g = gpu(app, NightLadder.FIX_NONE);
                if (res == OK) res = g;
            } catch (Throwable t) {
                res = REFUSED;
            }
            answer(d, res);
        });
    }
}
