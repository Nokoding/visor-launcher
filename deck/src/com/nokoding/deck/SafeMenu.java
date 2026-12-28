package com.nokoding.deck;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 2.40: the SAFE MENU. Plain framework widgets only, so it works when Deck's own drawing code is the thing that broke.
 * Shown by SafeActivity (the emergency key, the ROLL BACK row) and by HomeActivity after crashes at start.
 */
final class SafeMenu {
    private static final int BG = 0xFF07040D, PINK = 0xFFFF2E97, PURPLE = 0xFFA855F7, PANEL = 0xFF170A2C, TEXT = 0xFFF4EEFF, DIM = 0xFFA99DC6;

    private final Activity a;
    private final Runnable reset;
    private LinearLayout box;
    private boolean confirming, busy, rollbackScreen;

    /** reset is the CLEAR ALL SETTINGS action of the crash screen, or null to leave it out. */
    SafeMenu(Activity a, Runnable reset) {
        this.a = a;
        this.reset = reset;
    }

    private int dp(float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics());
    }

    private void page(String title, String words) {
        box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(dp(48), dp(24), dp(48), dp(24));
        ScrollView sv = new ScrollView(a);
        sv.setBackgroundColor(BG);
        sv.setFillViewport(true);
        sv.addView(box);
        text(title, 24, PINK);
        if (words != null) text(words, 13, DIM);
        a.setContentView(sv);
        boolean reduce = false;
        try { reduce = a.getSharedPreferences("deck", Activity.MODE_PRIVATE).getBoolean("reduce", false); } catch (Throwable ignored) {}
        if (!reduce) {
            box.setAlpha(0f);
            box.setTranslationY(dp(12));
            box.animate().alpha(1f).translationY(0f).setDuration(220).start();
        }
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(a);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(8);
        box.addView(t, p);
        return t;
    }

    private static GradientDrawable shape(int fill, int edge) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setStroke(3, edge);
        g.setCornerRadius(8);
        return g;
    }

    private Button button(String label, final Runnable run) {
        Button b = new Button(a);
        b.setText(label);
        b.setTextColor(Color.WHITE);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, shape(PURPLE, PINK));
        bg.addState(new int[]{}, shape(PANEL, PURPLE));
        b.setBackground(bg);
        b.setFocusable(true);
        b.setFocusableInTouchMode(true);
        b.setOnClickListener(v -> run.run());
        // a gamepad's A on boxes that send no fallback key
        b.setOnKeyListener((v, code, e) -> {
            if (code != android.view.KeyEvent.KEYCODE_BUTTON_A) return false;
            if (e.getAction() == android.view.KeyEvent.ACTION_UP) run.run();
            return true;
        });
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(360), ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(10);
        box.addView(b, p);
        return b;
    }

    private static void focus(View v) { v.post(v::requestFocus); }

    /** True when Back was used to leave the ROLL BACK page. */
    boolean back() {
        if (busy) return true;
        if (!rollbackScreen) return false;
        main();
        return true;
    }

    void main() {
        rollbackScreen = false;
        confirming = false;
        page("SAFE MENU", null);
        Button first = button("ROLL BACK", this::rollback);
        button("OPEN ANDROID SETTINGS", () -> start(new Intent(Settings.ACTION_SETTINGS)));
        button("OPEN GOOGLE TV HOME", this::stockHome);
        button("NORMAL COLORS", () -> NightHost.normalColors(a, result -> say(result == NightHost.OK
                ? "NIGHT LIGHT IS OFF AND THE COLORS ARE NORMAL."
                : "NIGHT LIGHT IS OFF. IF THE COLORS STAY WARM, RESTART THE TV BOX.")));
        button("RESTART VISOR", this::restart);
        if (reset != null) button("CLEAR ALL SETTINGS", reset);
        focus(first);
    }

    void rollback() {
        rollbackScreen = true;
        confirming = false;
        UpdateService u = UpdateService.get(a);
        String prev = u.previousFile();
        page("ROLL BACK", "YOU HAVE " + u.installedName() + ". " + (prev.isEmpty() ? "NO OLDER APK IS KEPT YET." : "KEPT: " + KeepApks.version(prev) + ".")
                + " VISOR ASKS ANDROID TO PUT THE VERSION BEFORE THE LAST UPDATE BACK. SETTINGS STAY. AUTO INSTALL IS TURNED OFF.");
        final Button[] go = new Button[1];
        go[0] = button("ROLL BACK", () -> {
            if (busy) return;
            if (!confirming) {
                confirming = true;
                // Deck is English only
                //noinspection SetTextI18n
                go[0].setText("PRESS AGAIN TO CONFIRM");
                return;
            }
            busy = true;
            // Deck is English only
            //noinspection SetTextI18n
            go[0].setText("WORKING...");
            u.rollBack((result, words) -> {
                busy = false;
                if (a.isFinishing() || a.isDestroyed()) return;
                if (result == RollbackPlan.DONE) page("ROLLING BACK", words);
                else commands(words);
            });
        });
        button("SHOW PHONE COMMANDS", () -> commands("VISOR SAVED YOUR SETTINGS TO files/backup."));
        focus(button("CANCEL", this::main));
    }

    private void commands(String why) {
        rollbackScreen = true;
        UpdateService u = UpdateService.get(a);
        u.exportSettings();
        page("ROLL BACK BY PHONE", why);
        TextView t = text(RollbackPlan.manual(u.previousFile()), 13, TEXT);
        t.setTypeface(android.graphics.Typeface.MONOSPACE);
        t.setGravity(Gravity.START);
        focus(button("BACK", this::main));
    }

    private void start(Intent i) {
        try { a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Throwable t) { say("ANDROID COULD NOT OPEN THAT SCREEN."); }
    }

    private void stockHome() {
        try {
            Intent i = a.getPackageManager().getLeanbackLaunchIntentForPackage(HomeActivity.STOCK_HOME);
            if (i == null) i = a.getPackageManager().getLaunchIntentForPackage(HomeActivity.STOCK_HOME);
            if (i == null) i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(HomeActivity.STOCK_HOME);
            a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable t) {
            say("GOOGLE TV HOME IS TURNED OFF. FROM A PHONE: adb shell pm enable " + HomeActivity.STOCK_HOME);
        }
    }

    private void say(String s) { android.widget.Toast.makeText(a, s, android.widget.Toast.LENGTH_LONG).show(); }

    private void restart() {
        // the process may end right after, so the write must be on disk
        //noinspection ApplySharedPref
        a.getSharedPreferences("deck", Activity.MODE_PRIVATE).edit().putInt("crashN", 0).commit();
        a.startActivity(new Intent(a, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
