package com.nokoding.visorlink;

import android.content.SharedPreferences;
import android.widget.LinearLayout;

/** SETTINGS: a list of pages, each row with its state (docs/specs/menus.md). */
final class AdvancedScreen extends PageScreen {
    AdvancedScreen(MainActivity host) {
        super(host);
    }

    @Override
    String title() {
        return "SETTINGS";
    }

    @Override
    boolean asksDeck() {
        return true;
    }

    @Override
    void fill(LinearLayout col) {
        SharedPreferences sp = Prefs.of(host);
        col.addView(row(MsIcon.TV, "YOUR TV", SettingsRows.tv(sp), "yourtv"));
        col.addView(row(MsIcon.NOTIFICATIONS, "NOTIFICATIONS", SettingsRows.notifications(host, sp), "notifications"));
        col.addView(row(MsIcon.TASK_ALT, "VISOR SETUP", SettingsRows.setup(host), "decksetup"));
        col.addView(row(MsIcon.MONITOR_HEART, "DIAGNOSTICS", SettingsRows.diagnostics(host), "diagnostics"));
        col.addView(row(MsIcon.APPS, "APP ICON", IconSet.NAMES[AppIcons.current(host)], "icon"));
        col.addView(row(MsIcon.PALETTE, "APPEARANCE", Prefs.animations(sp) ? "EFFECTS ON" : "EFFECTS REDUCED", "appearance"));
        UpdateLines up = Updater.lines(host);
        col.addView(row(MsIcon.UPDATE, "UPDATES", up.home(), "updates"));
        col.addView(row(MsIcon.INFO, "ABOUT", "VERSION " + Updater.installedName(host), "about"));
        Steps.Board b = StepHub.board;
        col.addView(row(MsIcon.CODE, "DEVELOPER TOOLS", b == null ? "TV PORT " + Prefs.tvPort(sp) : "ready".equals(b.adb) ? "VISOR'S ADB CONNECTED"
                : "unpaired".equals(b.adb) ? "VISOR'S ADB NOT SET UP" : "VISOR'S ADB NOT CONNECTED", "developer"));
    }
}
