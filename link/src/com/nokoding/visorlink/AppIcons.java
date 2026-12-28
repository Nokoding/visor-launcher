package com.nokoding.visorlink;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/** 1.12: turns one launcher entry on and the others off (IconSet). */
final class AppIcons {
    private static final String K_WANTED = "icon_wanted";

    private AppIcons() {}

    private static ComponentName alias(Context c, int i) {
        return new ComponentName(c.getPackageName(), c.getPackageName() + "." + IconSet.ALIASES[i]);
    }

    private static boolean on(Context c, int i) {
        int s = c.getPackageManager().getComponentEnabledSetting(alias(c, i));
        return s == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT ? i == IconSet.DEFAULT : s == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    /** The icon the launcher shows now. */
    static int current(Context c) {
        for (int i = 0; i < IconSet.ALIASES.length; i++) if (on(c, i)) return i;
        return IconSet.DEFAULT;
    }

    /** The icon the user picked, which may still wait for the app to be left. */
    static int wanted(Context c) {
        SharedPreferences sp = Prefs.of(c);
        return sp.contains(K_WANTED) ? IconSet.clamp(sp.getInt(K_WANTED, IconSet.DEFAULT)) : current(c);
    }

    static void pick(Context c, int i) {
        Prefs.of(c).edit().putInt(K_WANTED, IconSet.clamp(i)).apply();
    }

    /** Switches to the picked icon, when there is one waiting. */
    static void apply(Context c) {
        SharedPreferences sp = Prefs.of(c);
        if (!sp.contains(K_WANTED)) return;
        try {
            PackageManager pm = c.getPackageManager();
            for (int[] step : IconSet.plan(sp.getInt(K_WANTED, IconSet.DEFAULT))) {
                if (on(c, step[0]) == (step[1] == 1)) continue;
                pm.setComponentEnabledSetting(alias(c, step[0]),
                        step[1] == 1 ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP);
            }
            sp.edit().remove(K_WANTED).apply();
        } catch (RuntimeException ignored) {
            // the old icon stays, the next time the app is left it is tried again
        }
    }
}
