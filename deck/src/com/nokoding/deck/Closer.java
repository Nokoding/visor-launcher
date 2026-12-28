package com.nokoding.deck;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 2.35's real close, shared since 2.36 by the control center, performance mode, EXIT GAME and Setup's CLOSE BACKGROUND
 * NOW. The decisions are CloseAll (pure and tested). With Deck's adb client connected, or reconnectable, the running
 * apps are force stopped and counted by a second process list. Without it Android is only asked to drop background
 * processes and no number is claimed. Everything runs on a worker thread and the answer comes on the main thread.
 */
final class Closer {
    private Closer() {}

    interface Done { void line(String text); }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean closing;

    static boolean busy() { return closing; }

    static String homePkg(Context c) {
        try {
            ResolveInfo ri = c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
            return ri == null || ri.activityInfo == null ? null : ri.activityInfo.packageName;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Closes every other app. keep is the app that must stay (the one in front or the game), may be null. Deck, the home
     * app, the protect list and the parts the box needs always stay. @return false when a close already runs.
     */
    static synchronized boolean all(Context c, SharedPreferences p, String keep, Done done) {
        if (closing) return false;
        closing = true;
        final Context app = c.getApplicationContext();
        final String self = app.getPackageName();
        final Set<String> protect = TaskList.withDefaults(TaskList.parseProtect(p.getString(CcHost.PREF_PROTECT, "")), self, homePkg(app), keep);
        worker("deck-close-all", () -> {
            String out = "CLOSE FAILED";
            try {
                protect.addAll(inUse(app));
                List<String> all = PerfRunner.candidates(app, p);
                CloseAll.Apps apps = pkg -> appOf(app, pkg);
                boolean adb = AdbAutoConnect.ensure(app);
                Set<String> running = adb ? CloseAll.running(AdbBridges.shell(CloseAll.PS)) : null;
                if (running != null) {
                    protect.addAll(CloseAll.front(AdbBridges.shell(CloseAll.FRONT)));
                    out = CloseAll.stop(CloseAll.targets(all, running, keep, self, protect, apps), AdbBridges::shell, SystemClock::sleep).line();
                } else {
                    int n = 0;
                    for (String pkg : CloseAll.targets(all, null, keep, self, protect, apps)) if (TaskSource.kill(app, pkg)) n++;
                    out = n == 0 ? CloseAll.NOTHING : (adb ? CloseAll.LIGHT_NO_LIST : CloseAll.LIGHT);
                }
            } catch (Throwable t) {
                out = "CLOSE FAILED";
            } finally {
                closing = false;
                answer(done, out);
            }
        });
        return true;
    }

    /** One app the user (or EXIT GAME) picked, so the protect list does not apply. @return false when a close already runs. */
    static synchronized boolean one(Context c, String pkg, String name, Done done) {
        if (closing) return false;
        closing = true;
        final Context app = c.getApplicationContext();
        worker("deck-close-one", () -> {
            String out = "CLOSE FAILED";
            try {
                if (!AdbAutoConnect.ensure(app)) {
                    out = TaskSource.kill(app, pkg) ? CloseAll.LIGHT : "ANDROID REFUSED";
                } else if (!CloseAll.closable(pkg, appOf(app, pkg)) || inUse(app).contains(pkg)) {
                    out = "THE BOX NEEDS " + name + ", NOT STOPPED";
                } else {
                    Set<String> running = CloseAll.running(AdbBridges.shell(CloseAll.PS));
                    if (running == null) {
                        out = TaskSource.kill(app, pkg) ? CloseAll.LIGHT_NO_LIST : "ANDROID REFUSED";
                    } else if (!running.contains(pkg)) {
                        out = name + " WAS NOT RUNNING";
                    } else {
                        CloseAll.Result r = CloseAll.stop(java.util.Collections.singletonList(pkg), AdbBridges::shell, SystemClock::sleep);
                        out = r.closed < 0 ? r.line() : (r.still > 0 ? name + " IS STILL RUNNING" : "CLOSED " + name);
                    }
                }
            } catch (Throwable t) {
                out = "CLOSE FAILED";
            } finally {
                closing = false;
                answer(done, out);
            }
        });
        return true;
    }

    private static void answer(Done d, String text) {
        MeterPlan.closed();   // 2.40: the meters read again now instead of in 5 seconds
        if (d != null) MAIN.post(() -> d.line(text));
    }

    static void worker(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    private static CloseAll.App appOf(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            int f = pm.getApplicationInfo(pkg, 0).flags;
            return new CloseAll.App((f & ApplicationInfo.FLAG_SYSTEM) != 0, (f & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0,
                    pm.getLeanbackLaunchIntentForPackage(pkg) != null || pm.getLaunchIntentForPackage(pkg) != null);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The keyboard, accessibility services, notification readers and the screensaver: a force stop would switch them off. */
    private static Set<String> inUse(Context c) {
        HashSet<String> out = new HashSet<>();
        for (String key : new String[]{"default_input_method", "enabled_accessibility_services", "enabled_notification_listeners",
                "screensaver_components"}) {
            try {
                String v = Settings.Secure.getString(c.getContentResolver(), key);
                if (v == null) continue;
                for (String part : v.split("[:,]")) {
                    int slash = part.indexOf('/');
                    String pkg = slash >= 0 ? part.substring(0, slash) : part;
                    if (KillCmd.validPackage(pkg)) out.add(pkg);
                }
            } catch (Throwable ignored) {
                // Android does not let an app read this one
            }
        }
        return out;
    }
}
