package com.nokoding.visorlink;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.List;
import java.util.Set;

/** 1.15: the live words of rows that more than one page shows. */
final class SettingsRows {
    private SettingsRows() {}

    static String tv(SharedPreferences sp) {
        if (Prefs.token(sp) == null) return "NOT PAIRED";
        String name = Prefs.tvName(sp).isEmpty() ? Prefs.tvHost(sp) : Prefs.tvName(sp);
        String r = sp.getString(Prefs.K_RESULT, "");
        return name + (LinkResult.good(r) ? ", CONNECTED" : LinkResult.unreachable(r) ? ", NOT CONNECTED" : "");
    }

    static String notifications(Context c, SharedPreferences sp) {
        android.app.NotificationManager nm = (android.app.NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        boolean access = nm != null && nm.isNotificationListenerAccessGranted(new android.content.ComponentName(c, LinkService.class));
        Set<String> apps = sp.getStringSet(Prefs.K_APPS, null);
        return Menus.notifications(access, Prefs.forward(sp), Prefs.dnd(sp), apps == null ? 0 : apps.size());
    }

    static String packs(Context c) {
        int n = new PackLibrary(new File(c.getFilesDir(), "packs")).list().size();
        return n == 0 ? "NONE ON THIS PHONE YET" : n + (n == 1 ? " PRESET" : " PRESETS") + " ON THIS PHONE";
    }

    static String diagnostics(Context c) {
        String[] names = {"MOUSE AND KEYBOARD", "PLAY ON TV", "IPHONE AND IPAD ALERTS"};
        long[] at = new long[names.length];
        boolean[] ok = new boolean[names.length];
        for (int i = 0; i < names.length; i++) {
            StepHub.Kept k = StepHub.kept(c, Menus.CHECKS[i]);
            if (k == null || k.running) continue;
            at[i] = Math.max(1, k.at);
            ok[i] = k.ok;
        }
        return Menus.diagnostics(names, at, ok);
    }

    /** The setup lines Deck lists, or Deck 2.65's own when it has not answered yet. */
    static final String[] LINES = {"secure", "listener", "screenon", "mic", "bluetooth", "install", "usage", "restricted", "idle", "bg", "bucket", "overlay"};

    static String setup(Context c) {
        List<Steps.Step> listed = StepHub.board == null ? null : StepHub.board.group(Steps.SETUP);
        int lines = 0, ran = 0, done = 0;
        if (listed == null || listed.isEmpty()) {
            for (String l : LINES) {
                StepHub.Kept k = StepHub.kept(c, "setup." + l);
                lines++;
                if (k != null) { ran++; if (k.ok) done++; }
            }
        } else {
            for (Steps.Step s : listed) {
                if ("setup.all".equals(s.id)) continue;
                StepHub.Kept k = StepHub.kept(c, s.id);
                lines++;
                if (k != null) { ran++; if (k.ok) done++; }
            }
        }
        return Menus.setup(lines, ran, done);
    }
}
