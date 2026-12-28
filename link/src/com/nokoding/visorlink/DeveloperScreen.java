package com.nokoding.visorlink;

import android.widget.LinearLayout;

/** SETTINGS, DEVELOPER TOOLS: the ADB terminal, Deck's own adb and the connection. Nothing else. */
final class DeveloperScreen extends PageScreen {
    DeveloperScreen(MainActivity host) { super(host); }

    @Override
    String title() { return "DEVELOPER TOOLS"; }

    @Override
    boolean asksDeck() { return true; }

    /** Deck's own adb in a few words, from the last GET /steps. */
    static String adb() {
        Steps.Board b = StepHub.board;
        if (b == null) return "NOT READ YET";
        return "ready".equals(b.adb) ? "CONNECTED" : "sleeping".equals(b.adb) ? "PAIRED, WAKES WHEN NEEDED"
                : "wifioff".equals(b.adb) ? "WIRELESS DEBUGGING IS OFF" : "NOT PAIRED";
    }

    @Override
    void fill(LinearLayout col) {
        android.content.SharedPreferences sp = Prefs.of(host);
        boolean tapped = host.getSharedPreferences("visorlink_adb", android.content.Context.MODE_PRIVATE).getBoolean("one_tap", false);
        col.addView(row(MsIcon.TERMINAL, "ADB TERMINAL", tapped ? "CONNECTS WHEN OPENED" : "NOT CONNECTED YET", "adb"));
        col.addView(row(MsIcon.ADB, "VISOR'S ADB", adb(), "deckadb"));
        col.addView(row(MsIcon.LAN, "CONNECTION", "PORT " + Prefs.tvPort(sp) + (Prefs.lowLatency(sp) ? ", LOW LATENCY" : ""), "connection"));
    }
}
