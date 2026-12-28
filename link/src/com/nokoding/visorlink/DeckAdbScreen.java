package com.nokoding.visorlink;

import android.widget.LinearLayout;

/** DEVELOPER TOOLS, DECK'S ADB: the adb connection Deck has to its own TV. */
final class DeckAdbScreen extends PageScreen {
    DeckAdbScreen(MainActivity host) { super(host); }

    @Override
    String title() { return "VISOR'S ADB"; }

    @Override
    boolean asksDeck() { return true; }

    @Override
    void fill(LinearLayout col) {
        CutCard top = new CutCard(host, Ui.CYAN);
        top.addView(Ui.text(host, DeveloperScreen.adb(), 14, Ui.TEXT, true));
        col.addView(top);
        col.addView(runs(MsIcon.KEY, "PAIR", "adb.pair"));
        col.addView(runs(MsIcon.WIFI, "CONNECT", "adb.connect"));
        col.addView(runs(MsIcon.OPEN_IN_NEW, "OPEN ADB LAB", "open.adblab"));
    }
}
