package com.nokoding.visorlink;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** PER-APP RULES: tick the apps whose notifications go to the TV. RULES opens one app's screen. The stored set is the 1.1 one. */
final class AppsScreen extends Screen {
    private final SharedPreferences sp;
    private LinearLayout appList;
    private TextView appsStatus;
    private boolean alive = true;
    private final Map<String, CheckBox> boxes = new LinkedHashMap<>();

    AppsScreen(MainActivity host) {
        super(host);
        sp = Prefs.of(host);
    }

    private static final class AppRow {
        final String pkg;
        final String label;
        AppRow(String p, String l) { pkg = p; label = l; }
    }

    @Override
    String title() {
        return "PER-APP RULES";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        appsStatus = Ui.text(host, "LOADING APPS", 14, Ui.DIM, false);
        col.addView(appsStatus);
        appList = new LinearLayout(host);
        appList.setOrientation(LinearLayout.VERTICAL);
        col.addView(appList, Ui.matchWrap(host, 8));
        load(host, new Done() {
            @Override public void onRows(List<AppRow> rows) { if (alive) showApps(rows); }
        });
        return page(col);
    }

    @Override
    void onDestroy() {
        alive = false;
    }

    private interface Done {
        void onRows(List<AppRow> rows);
    }

    /**
     * Run once when the app starts: on the first run only Discord is ticked, and only when it is installed. The list screen used
     * to do this when it opened, and it opened at start. Now the list is a detail screen, so the shell calls this at start.
     */
    static void firstRun(final MainActivity a) {
        final SharedPreferences sp = Prefs.of(a);
        if (sp.getBoolean(Prefs.K_APPS_SET, false)) return;
        load(a, new Done() {
            @Override public void onRows(List<AppRow> rows) {
                tickDefaults(sp, rows);
            }
        });
    }

    private static void tickDefaults(SharedPreferences sp, List<AppRow> rows) {
        if (sp.getBoolean(Prefs.K_APPS_SET, false)) return;
        Set<String> chosen = new HashSet<>();
        Set<String> stored = sp.getStringSet(Prefs.K_APPS, null);
        if (stored != null) chosen.addAll(stored);
        for (AppRow r : rows) if (DiscordGuess.isDiscord(r.pkg)) chosen.add(r.pkg);
        sp.edit().putStringSet(Prefs.K_APPS, new HashSet<String>(chosen)).putBoolean(Prefs.K_APPS_SET, true).apply();
    }

    private static void load(final MainActivity a, final Done done) {
        final PackageManager pm = a.getPackageManager();
        new Thread(new Runnable() {
            @Override public void run() {
                Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> found = pm.queryIntentActivities(i, 0);
                Map<String, AppRow> byPkg = new LinkedHashMap<>();
                for (ResolveInfo ri : found) {
                    String pkg = ri.activityInfo.packageName;
                    if (pkg.equals(a.getPackageName()) || byPkg.containsKey(pkg)) continue;
                    byPkg.put(pkg, new AppRow(pkg, String.valueOf(ri.loadLabel(pm))));
                }
                final List<AppRow> rows = new ArrayList<>(byPkg.values());
                Collections.sort(rows, new Comparator<AppRow>() {
                    @Override public int compare(AppRow x, AppRow y) { return x.label.compareToIgnoreCase(y.label); }
                });
                a.runOnUiThread(new Runnable() { @Override public void run() { done.onRows(rows); } });
            }
        }, "visorlink-apps").start();
    }

    private void showApps(List<AppRow> rows) {
        tickDefaults(sp, rows);
        Set<String> chosen = new HashSet<>();
        Set<String> stored = sp.getStringSet(Prefs.K_APPS, null);
        if (stored != null) chosen.addAll(stored);
        appList.removeAllViews();
        appsStatus.setText(rows.isEmpty() ? "NO APPS FOUND" : "TICK AN APP TO FORWARD IT, OR TAP RULES FOR MORE");
        for (final AppRow r : rows) {
            CheckBox cb = new CheckBox(host);
            cb.setText(r.label);
            cb.setTextSize(16);
            cb.setTextColor(Ui.TEXT);
            cb.setTypeface(Ui.COND);
            cb.setButtonTintList(ColorStateList.valueOf(Ui.CYAN));
            cb.setPadding(Ui.dp(host, 8), Ui.dp(host, 10), 0, Ui.dp(host, 10));
            cb.setChecked(chosen.contains(r.pkg));
            cb.setGravity(Gravity.CENTER_VERTICAL);
            cb.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
                @Override public void onCheckedChanged(CompoundButton v, boolean on) { setApp(sp, r.pkg, on); }
            });
            LinearLayout row = Ui.row(host);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(cb, new LinearLayout.LayoutParams(0, -2, 1f));
            GlowButton more = Ui.cell(host, "RULES", GlowButton.QUIET, new View.OnClickListener() {
                @Override public void onClick(View v) { host.openDetail("app:" + r.pkg); }
            });
            more.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(host, 76), Ui.dp(host, 40)));
            row.addView(more);
            appList.addView(row);
            boxes.put(r.pkg, cb);
        }
    }

    /** A tick changed on an app's own screen shows here on the way back. */
    @Override
    void onResume() {
        Set<String> stored = sp.getStringSet(Prefs.K_APPS, null);
        for (Map.Entry<String, CheckBox> e : boxes.entrySet()) e.getValue().setChecked(stored != null && stored.contains(e.getKey()));
    }

    static void setApp(SharedPreferences sp, String pkg, boolean on) {
        Set<String> s = new HashSet<>();
        Set<String> stored = sp.getStringSet(Prefs.K_APPS, null);
        if (stored != null) s.addAll(stored);
        if (on) s.add(pkg); else s.remove(pkg);
        sp.edit().putStringSet(Prefs.K_APPS, s).apply();
    }

}
