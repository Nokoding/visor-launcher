package com.nokoding.deck;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.55: the card that asks before a paired phone may sign this TV in to Spotify, with the check code the phone shows too.
 * As with the phone ADB card only a real remote or gamepad answers it. Not exported. Not run on a TV.
 */
public final class SpotAskActivity extends Activity {
    static final String EXTRA_ID = "request";
    private static final String UNCHECKED = "Use the remote or a gamepad to answer";

    private final Handler main = new Handler(Looper.getMainLooper());
    private SpotServe serve;
    private String id = "";
    private TvAdbKeyRule rule;
    private TextView hint;
    private boolean answered;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (serve.card(id) == null) { leave(); return; }
            main.postDelayed(this, 500);
        }
    };

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        PhoneAdbDoor door = PhoneAdbDoors.spot();
        id = getIntent().getStringExtra(EXTRA_ID);
        String[] c = door instanceof SpotServe && id != null ? ((SpotServe) door).card(id) : null;
        if (c == null) { finish(); return; }
        serve = (SpotServe) door;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setTurnScreenOn(true);
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.T.bg0));
        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        int w = m.widthPixels, h = m.heightPixels;
        Ui.init(w, h);
        Ui.loadFonts(getAssets());

        LinearLayout root = new LinearLayout(this);
        root.setGravity(Gravity.CENTER);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        GradientDrawable box = new GradientDrawable();
        box.setColor(SpotArt.DARK_BOTTOM);
        box.setStroke(Math.max(2, h / 360), SpotArt.GREEN);
        box.setCornerRadius(h * 0.012f);
        col.setBackground(box);
        col.setPadding(w / 24, h / 20, w / 24, h / 20);
        TextView q = text("SIGN IN TO SPOTIFY?", h * 0.05f, SpotArt.GREEN);
        q.setTypeface(Ui.HEAD);
        col.addView(q);
        col.addView(text(c[1] + " wants to put a Spotify sign in on this TV", h * 0.03f, SpotArt.TEXT));
        col.addView(text("CHECK CODE  " + c[0], h * 0.042f, SpotArt.TEXT));
        col.addView(text("The phone must show the same code", h * 0.028f, SpotArt.DIM));
        col.addView(text("OK ALLOWS    BACK REFUSES", h * 0.034f, SpotArt.GREEN));
        hint = text("", h * 0.028f, SpotArt.TEXT);
        col.addView(hint);
        root.addView(col, new LinearLayout.LayoutParams(w * 7 / 10, LinearLayout.LayoutParams.WRAP_CONTENT));
        setContentView(root);
        rule = new TvAdbKeyRule(SystemClock.uptimeMillis());
        tick.run();
    }

    private TextView text(String s, float px, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, (int) (px * 0.45f), 0, 0);
        return t;
    }

    @Override
    protected void onStart() {
        super.onStart();
        // while the question is up, no note card or wake scene may cover it
        if (serve != null) NoteHub.get(this).asking = true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (serve == null) return;
        NoteHub.get(this).asking = false;
        if (!answered && !isChangingConfigurations()) {
            serve.refuse(id);
            leave();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (!TvAdbKeyRule.ok(k) && !TvAdbKeyRule.back(k)) return super.dispatchKeyEvent(e);
        if (answered || rule == null) return true;
        InputDevice d = e.getDevice();
        boolean trusted = TvAdbKeyRule.trusted(d != null, e.getDeviceId(), d != null && d.isVirtual(),
                d != null && Build.VERSION.SDK_INT >= 29 && d.isExternal(), d == null ? null : d.getName());
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        int what = rule.key(k, down, down && e.getRepeatCount() == 0, e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled(),
                e.getDeviceId(), trusted, SystemClock.uptimeMillis());
        if (what == TvAdbKeyRule.UNTRUSTED) hint.setText(UNCHECKED);
        if (what == TvAdbKeyRule.ALLOW) {
            serve.accept(id);
            leave();
        } else if (what == TvAdbKeyRule.REFUSE) {
            serve.refuse(id);
            leave();
        }
        return true;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // only a checked key answers, see dispatchKeyEvent
    }

    @SuppressWarnings("deprecation")
    private void leave() {
        answered = true;
        main.removeCallbacks(tick);
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
