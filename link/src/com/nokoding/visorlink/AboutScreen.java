package com.nokoding.visorlink;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.view.View;
import android.widget.LinearLayout;

/** Detail of SETTINGS: ABOUT (version and what the app does and does not do) or LICENCES. Plain text, no network. */
final class AboutScreen extends Screen {
    private final boolean licences;

    AboutScreen(MainActivity host, boolean licences) {
        super(host);
        this.licences = licences;
    }

    @Override
    String title() {
        return licences ? "LICENCES" : "ABOUT";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        if (licences) licences(col); else about(col);
        return page(col);
    }

    private String version() {
        try {
            PackageInfo pi = host.getPackageManager().getPackageInfo(host.getPackageName(), 0);
            return pi.versionName == null ? "?" : pi.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private void about(LinearLayout col) {
        CutCard top = new CutCard(host, Ui.PINK);
        top.addView(Ui.label(host, "VISOR LINK " + version(), 18, Ui.PINK));
        top.addView(Ui.help(host, "THE PHONE COMPANION OF VISOR LAUNCHER ON YOUR TV. IT SHOWS YOUR PHONE'S NOTIFICATIONS ON THE TV, SENDS VOICE REPLIES FROM THE TV BACK, AND CARRIES PACKS AND ADB COMMANDS TO IT."), Ui.matchWrap(host, 8));
        col.addView(top);

        CutCard does = new CutCard(host, Ui.CYAN);
        does.addView(Ui.label(host, "WHAT IT DOES", 14, Ui.TEXT));
        does.addView(Ui.help(host, "READS NOTIFICATIONS ONLY FROM THE APPS YOU TICK, AND ONLY AFTER YOU ALLOW NOTIFICATION ACCESS. SENDS THEM TO THE ONE TV YOU PAIRED, OVER YOUR HOME NETWORK. THE UPDATE CHECK ASKS GITHUB FOR THE PUBLIC RELEASES. IT IS ON AT FIRST, AND UPDATES HAS THE SWITCH. IF YOU SET THEM UP, SPOTIFY IS ASKED FOR A SIGN IN, AND ALEXA GETS THE NAME AND TEXT OF DISCORD MESSAGES THROUGH VOICE MONKEY. PLAY ON TV OPENS THE LINKS YOU SHARE AND THE SITES YOU BROWSE. A VOICE REPLY IS HANDED TO THE APP THE NOTE CAME FROM. WITH PHONE MUSIC ON, THE SONG THAT PLAYS AND ITS COVER GO TO THE TV AND NOWHERE ELSE. THE BROWSER IS ANDROID SYSTEM WEBVIEW WITH SAFE BROWSING ON. ITS COOKIES, RECENT SITES AND FAVORITES STAY ON THIS PHONE. THERE IS NO ACCOUNT, NO ANALYTICS AND NO ADS."), Ui.matchWrap(host, 6));
        col.addView(does);

        CutCard plain = new CutCard(host, Ui.PURPLE);
        plain.addView(Ui.label(host, "PLAIN HTTP", 14, Ui.TEXT));
        plain.addView(Ui.help(host, "THE TV SPEAKS PLAIN HTTP ON YOUR HOME NETWORK. THE PAIRING CODE KEEPS OTHER DEVICES FROM POSTING TO IT, BUT ANYONE ON THE SAME WI-FI CAN READ WHAT IS SENT. APART FROM GITHUB, SPOTIFY, VOICE MONKEY AND THE SITES YOU OPEN IN THE BROWSER, THE APP ONLY TALKS TO HOME NETWORK ADDRESSES."), Ui.matchWrap(host, 6));
        col.addView(plain);

        CutCard token = new CutCard(host, Ui.PINK);
        token.addView(Ui.label(host, "SAVED TOKENS", 14, Ui.TEXT));
        token.addView(Ui.help(host, "THE VOICE MONKEY TOKEN, IF YOU ADD ONE FOR ALEXA, IS ENCRYPTED WITH A KEY HELD BY THE ANDROID KEYSTORE. BACKUP IS OFF AND THE TOKEN IS NEVER LOGGED."), Ui.matchWrap(host, 6));
        col.addView(token);

        col.addView(CutCard.nav(host, "LICENCES", "WHAT IS INSIDE THE APP", new Runnable() {
            @Override public void run() { host.openDetail("licences"); }
        }));
    }

    private void licences(LinearLayout col) {
        CutCard own = new CutCard(host, Ui.PINK);
        own.addView(Ui.label(host, "THIS APP", 14, Ui.TEXT));
        own.addView(Ui.help(host, "VISOR LINK IS FREE SOFTWARE UNDER THE GNU GENERAL PUBLIC LICENSE VERSION 3, WITH NO WARRANTY. THE SOURCE IS AT github.com/Nokoding/visor-launcher. IT IS WRITTEN IN PLAIN ANDROID JAVA. IT USES NO LIBRARIES, NO ANDROIDX AND NO FONTS FROM ANYONE ELSE. THE BUTTON ICONS ARE GOOGLE'S MATERIAL SYMBOLS ROUNDED, APACHE LICENSE 2.0. THE AD BLOCK LIST IS A SHORT ONE WRITTEN BY HAND, NO FILTER LIST IS COPIED. THE LOOK FOLLOWS VISOR LAUNCHER'S THEME."), Ui.matchWrap(host, 6));
        col.addView(own);

        CutCard adb = new CutCard(host, Ui.PURPLE);
        adb.addView(Ui.label(host, "THE ADB CLIENT", 14, Ui.TEXT));
        adb.addView(Ui.help(host, "WRITTEN FROM SCRATCH. THE PAIRING ALGORITHM FOLLOWS BORINGSSL'S spake25519.cc AND THE ADB PROTOCOL FOLLOWS AOSP, BOTH APACHE 2.0. THE IDEAS ARE THEIRS, THE CODE IS NOT COPIED."), Ui.matchWrap(host, 6));
        col.addView(adb);

        CutCard none = new CutCard(host, Ui.CYAN);
        none.addView(Ui.label(host, "OTHER CODE", 14, Ui.TEXT));
        none.addView(Ui.help(host, "NO OTHER LIBRARY IS INSIDE THE APP. THE MATERIAL SYMBOLS LICENCE IS AT apache.org/licenses/LICENSE-2.0."), Ui.matchWrap(host, 6));
        col.addView(none);
    }
}
