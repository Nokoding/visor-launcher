package com.nokoding.visorlink;

import android.view.View;
import android.widget.LinearLayout;

/** SETTINGS, APPEARANCE. */
final class AppearanceScreen extends Screen {
    AppearanceScreen(MainActivity host) {
        super(host);
    }

    @Override
    String title() {
        return "APPEARANCE";
    }

    @Override
    protected View build() {
        LinearLayout col = newColumn();
        CutCard card = new CutCard(host, Ui.CYAN);
        card.addView(new ToggleRow(host, MsIcon.ANIMATION, "REDUCE EFFECTS", "ON. SCREENS DO NOT ANIMATE", "OFF", !Prefs.animations(Prefs.of(host)), new CyberSwitch.Listener() {
            @Override public void onChanged(boolean on) { Prefs.of(host).edit().putBoolean(Prefs.K_ANIMATIONS, !on).apply(); }
        }));
        col.addView(card);
        return page(col);
    }
}
