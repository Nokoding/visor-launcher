package com.nokoding.visorlink;

import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.view.View;
import android.widget.LinearLayout;

import java.util.HashSet;
import java.util.Set;

/** PER-APP RULES, one app: forward, DM AND MENTION ONLY, KEEP and MUTE FOR 1 HOUR. NOT tried on a phone. */
final class AppRuleScreen extends Screen {
    private final SharedPreferences sp;
    private final String pkg;
    private GlowButton mute;

    AppRuleScreen(MainActivity host, String pkg) {
        super(host);
        this.pkg = pkg;
        sp = Prefs.of(host);
    }

    private String label() {
        try {
            PackageManager pm = host.getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    @Override
    String title() {
        return label().toUpperCase(java.util.Locale.ROOT);
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        CutCard card = new CutCard(host, Ui.PINK);
        Set<String> apps = sp.getStringSet(Prefs.K_APPS, null);
        card.addView(new ToggleRow(host, "FORWARD", "THIS APP'S NOTES GO TO THE TV", apps != null && apps.contains(pkg), new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) { AppsScreen.setApp(sp, pkg, on); }
        }));
        boolean dm = Prefs.rules(sp).mode(pkg, sp.getBoolean(Prefs.K_DISCORD_ONLY, true)) == AppRules.DM_MENTION;
        card.addView(new ToggleRow(host, "DM AND MENTION ONLY", "A GUESS FROM THE NOTIFICATION, NOT FROM THE APP", dm, new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                AppRules r = Prefs.rules(sp);
                r.setMode(pkg, on ? AppRules.DM_MENTION : AppRules.ALL);
                Prefs.saveRules(sp, r);
            }
        }));
        card.addView(new ToggleRow(host, "KEEP", "THE TV KEEPS THESE NOTES UNTIL YOU CLEAR THEM", Prefs.rules(sp).keep(pkg), new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) {
                AppRules r = Prefs.rules(sp);
                r.setKeep(pkg, on);
                Prefs.saveRules(sp, r);
            }
        }));
        col.addView(card);
        mute = Ui.button(host, "", GlowButton.QUIET, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleMute(); }
        });
        col.addView(mute);
        showMute();
        return page(col);
    }

    @Override
    void onResume() {
        showMute();
    }

    private void showMute() {
        if (mute != null) Anim.swap(mute, Prefs.rules(sp).muted(pkg, System.currentTimeMillis()) ? "UNMUTE" : "MUTE FOR 1 HOUR");
    }

    private void toggleMute() {
        AppRules r = Prefs.rules(sp);
        long now = System.currentTimeMillis();
        if (r.muted(pkg, now)) r.unmute(pkg); else r.mute(pkg, now);
        Prefs.saveRules(sp, r);
        showMute();
    }
}
