package com.nokoding.visorlink;

import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** UPDATES: CHECK NOW, INSTALL NOW, AUTO CHECK, CHECK EVERY HOUR, PREVIOUS VERSION. NOT tried on a phone. */
final class UpdatesScreen extends Screen {
    private final SharedPreferences sp;
    private TextView heading, detail, news, checked, statusLine, previous;
    private GlowButton check, install, more, allow;
    private boolean allNews;
    private ScanView scan;

    UpdatesScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    @Override
    String title() {
        return "UPDATES";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        // 1: what runs now, always first
        CutCard mine = new CutCard(host, Ui.CYAN);
        mine.addView(Ui.label(host, "INSTALLED", 11, Ui.CYAN));
        TextView version = Ui.label(host, "VISOR LINK " + Updater.installedName(host), 18, Ui.TEXT);
        version.setPadding(0, Ui.dp(host, 6), 0, 0);
        mine.addView(version);
        col.addView(mine, Ui.matchWrap(host, 4));

        // 2: the new version, or that there is none
        android.widget.FrameLayout box = new android.widget.FrameLayout(host);
        CutCard hero = new CutCard(host, Ui.PINK);
        heading = Ui.label(host, "", 18, Ui.PINK);
        hero.addView(heading);
        detail = text(hero, 12, Ui.CYAN);
        news = text(hero, 12, Ui.TEXT);
        more = tall(Ui.button(host, "SHOW MORE", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) {
                allNews = !allNews;
                show();
            }
        }));
        hero.addView(more);
        install = tall(Ui.button(host, "DOWNLOAD AND INSTALL", GlowButton.PRIMARY, new View.OnClickListener() {
            @Override public void onClick(View v) { install(); }
        }));
        hero.addView(install);
        checked = text(hero, 12, Ui.DIM);
        statusLine = text(hero, 12, Ui.DIM);
        box.addView(hero);
        scan = new ScanView(host);
        box.addView(scan, new android.widget.FrameLayout.LayoutParams(-1, -1));
        col.addView(box, Ui.matchWrap(host, 10));

        allow = Ui.button(host, "ALLOW INSTALLS", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { openAllow(); }
        });
        col.addView(allow);
        check = tall(Ui.button(host, "CHECK NOW", GlowButton.CYAN, new View.OnClickListener() {
            @Override public void onClick(View v) { Updater.checkNow(host); }
        }));
        col.addView(check);

        CutCard auto = new CutCard(host, Ui.PURPLE);
        final ToggleRow hourly = new ToggleRow(host, "CHECK EVERY HOUR", "INSTEAD OF ONCE A DAY. ANDROID MAY DELAY IT WHILE THE PHONE SLEEPS", Prefs.checkHourly(sp), new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                sp.edit().putBoolean(Prefs.K_CHECK_HOURLY, on).apply();
                Updater.schedule(host);
            }
        });
        hourly.setVisibility(Prefs.autoCheck(sp) ? View.VISIBLE : View.GONE);
        auto.addView(new ToggleRow(host, "AUTO CHECK", "LOOKS BY ITSELF AND TELLS YOU ABOUT A NEW VERSION", Prefs.autoCheck(sp), new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                sp.edit().putBoolean(Prefs.K_AUTO_CHECK, on).apply();
                Updater.schedule(host);
                Anim.visible(hourly, on);
            }
        }));
        auto.addView(hourly);
        col.addView(auto);

        CutCard old = new CutCard(host, Ui.CYAN);
        previous = Ui.text(host, "", 12, Ui.DIM, false);
        old.addView(previous);
        old.addView(Ui.button(host, "SAVE TO DOWNLOADS", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { Anim.swap(previous, Updater.savePrevious(host)); }
        }));
        old.addView(Ui.help(host, "TO GO BACK, SAVE IT, UNINSTALL VISOR LINK, THEN OPEN THE SAVED FILE"), Ui.matchWrap(host, 6));
        col.addView(old);
        col.addView(Ui.help(host, "UPDATES COME FROM THE PUBLIC RELEASES OF NOKODING/VISOR-LAUNCHER ON GITHUB. NO ACCOUNT IS NEEDED."), Ui.matchWrap(host, 8));
        return page(col);
    }

    @Override
    void onResume() {
        Updater.listener = new Runnable() {
            @Override public void run() { show(); }
        };
        String p = Updater.previous(host);
        previous.setText("PREVIOUS VERSION: " + (p.isEmpty() ? "NONE KEPT YET" : p + " KEPT"));
        show();
    }

    @Override
    void onPause() {
        Updater.listener = null;
        scan.stop();
    }

    private TextView text(CutCard card, int sp, int color) {
        TextView t = Ui.text(host, "", sp, color, false);
        t.setPadding(0, Ui.dp(host, 8), 0, 0);
        card.addView(t);
        return t;
    }

    private GlowButton tall(GlowButton b) {
        b.getLayoutParams().height = LinearLayout.LayoutParams.WRAP_CONTENT;
        b.setMinHeight(Ui.dp(host, 52));
        return b;
    }

    private static void put(TextView t, String words) {
        t.setText(words);
        t.setVisibility(words.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void show() {
        UpdateLines up = Updater.lines(host);
        heading.setText(up.heading());
        String about = "";
        java.util.List<String> lines = new java.util.ArrayList<String>();
        if (up.waiting()) {
            about = UpdateLines.sizeAndDate(sp.getLong(Prefs.K_UP_SIZE, 0), sp.getString(Prefs.K_UP_DATE, ""));
            if (!up.behindLine().isEmpty()) about += (about.isEmpty() ? "" : "\n") + up.behindLine();
            lines = UpdateLines.notes(sp.getString(Prefs.K_UP_NOTES, ""));
        }
        put(detail, about);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < lines.size() && (allNews || i < UpdateLines.SHORT_NOTES); i++) b.append(i > 0 ? "\n" : "").append(lines.get(i));
        put(news, b.toString());
        more.setVisibility(lines.size() > UpdateLines.SHORT_NOTES ? View.VISIBLE : View.GONE);
        more.setText(allNews ? "SHOW LESS" : "SHOW MORE");
        put(checked, up.checked());
        String s = Updater.status;
        put(statusLine, s);
        statusLine.setTextColor(Updater.failed ? Ui.BAD : Ui.DIM);
        check.setEnabled(!Updater.busy);
        install.setVisibility(up.waiting() ? View.VISIBLE : View.GONE);
        install.setText(up.button());
        install.setEnabled(up.buttonWorks() && (up.state == UpdateLines.CONFIRM || (!Updater.busy && Updater.canInstall(host))));
        Anim.visible(allow, !Updater.canInstall(host));
        if (Updater.busy) scan.start(); else scan.stop();
    }

    private void install() {
        if (Updater.phase == UpdateLines.CONFIRM) Updater.confirm(host);
        else Updater.downloadAndInstall(host);
    }

    private void openAllow() {
        try {
            host.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + host.getPackageName())));
        } catch (RuntimeException e) {
            Anim.swap(statusLine, "OPEN ANDROID SETTINGS → APPS → SPECIAL ACCESS → INSTALL UNKNOWN APPS.");
        }
    }
}
