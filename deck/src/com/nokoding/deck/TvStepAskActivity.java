package com.nokoding.deck;

import android.app.Activity;
import android.content.Context;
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
 * 2.65: the card "LET (phone) RUN CHECKS AND SETUP ON THIS TV?", the same rules as the 2.53 card: only keys from a real remote or gamepad
 * answer it (TvAdbKeyRule), nothing to tap, no route answers it. Not exported. Private build only. Not run on a TV.
 */
public final class TvStepAskActivity extends Activity {
    static final String EXTRA_ID = "request";

    private final Handler main = new Handler(Looper.getMainLooper());
    private TvStepServe serve;
    private String id = "";
    private TvAdbKeyRule rule;
    private TextView hint, left;
    private View card;
    private boolean answered, reduce;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            TvStepDesk.Ask a = asking();
            if (a == null) { leave(); return; }
            left.setText(TvAdbText.left(Math.max(0, a.until - serve.now())));
            main.postDelayed(this, 500);
        }
    };

    /** The question this card shows, while it still waits. */
    private TvStepDesk.Ask asking() {
        TvStepDesk.Ask a = serve.desk.current(serve.now());
        return a != null && a.id.equals(id) && TvStepDesk.WAITING.equals(a.state) ? a : null;
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        StepDoor door = StepDoor.get();
        id = getIntent().getStringExtra(EXTRA_ID);
        if (!(door instanceof TvStepServe) || id == null) { finish(); return; }
        serve = (TvStepServe) door;
        TvStepDesk.Ask a = asking();
        if (a == null) { finish(); return; }
        reduce = getSharedPreferences("deck", Context.MODE_PRIVATE).getBoolean("reduce", false);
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
        box.setColor(Ui.T.bg0);
        box.setStroke(Math.max(2, h / 360), Ui.T.a);
        box.setCornerRadius(h * 0.012f);
        col.setBackground(box);
        col.setPadding(w / 24, h / 20, w / 24, h / 20);
        TextView q = text("LET " + a.name + " RUN CHECKS AND SETUP ON THIS TV?", h * 0.05f, Ui.T.a);
        q.setTypeface(Ui.HEAD);
        col.addView(q);
        col.addView(text("It can set Visor up, run checks, take a picture of this TV and make a report. Only from Visor's own list.", h * 0.03f, Ui.T.text));
        col.addView(text(TvAdbText.code(a.code), h * 0.034f, Ui.T.text));
        col.addView(text(TvAdbText.KEYS, h * 0.034f, Ui.T.a));
        hint = text("", h * 0.028f, Ui.T.text);
        col.addView(hint);
        left = text("", h * 0.024f, Ui.T.text);
        col.addView(left);
        root.addView(col, new LinearLayout.LayoutParams(w * 7 / 10, LinearLayout.LayoutParams.WRAP_CONTENT));
        card = col;
        setContentView(root);
        if (!reduce) {
            card.setAlpha(0f);
            card.setTranslationY(h / 40f);
            card.animate().alpha(1f).translationY(0f).setDuration(220);
        }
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
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (focus && serve != null) serve.shown(id);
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
            answered = true;
            main.removeCallbacks(tick);
            serve.desk.lost(id, "nocard", serve.now());
            finish();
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
        if (what == TvAdbKeyRule.UNTRUSTED) hint.setText(TvAdbText.UNCHECKED);
        if (what == TvAdbKeyRule.ALLOW) {
            answered = true;
            serve.permit(id);
            leave();
        } else if (what == TvAdbKeyRule.REFUSE) {
            answered = true;
            serve.refuse(id);
            leave();
        }
        return true;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // only a checked key answers, see dispatchKeyEvent. Home always leaves
    }

    @SuppressWarnings("deprecation")
    private void leave() {
        answered = true;
        main.removeCallbacks(tick);
        Runnable end = () -> {
            finish();
            overridePendingTransition(0, 0);
        };
        if (reduce || card == null) end.run();
        else card.animate().alpha(0f).translationY(-card.getHeight() / 8f).setDuration(180).withEndAction(end);
    }

    @Override
    protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
