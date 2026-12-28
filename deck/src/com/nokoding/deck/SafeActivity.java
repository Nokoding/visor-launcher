package com.nokoding.deck;

import android.app.Activity;
import android.os.Bundle;

/**
 * 2.40: the SAFE MENU as its own screen, so it opens even when the home screen is broken. Also reachable from a phone:
 * adb shell am start -n com.nokoding.deck/.SafeActivity
 * Exported for that. It changes nothing without a press on the TV.
 */
public final class SafeActivity extends Activity {
    static final String EXTRA_ROLLBACK = "rollback";
    private SafeMenu menu;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        menu = new SafeMenu(this, null);
        if (getIntent() != null && getIntent().getBooleanExtra(EXTRA_ROLLBACK, false)) menu.rollback();
        else menu.main();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (menu == null || !menu.back()) super.onBackPressed();
    }
}
