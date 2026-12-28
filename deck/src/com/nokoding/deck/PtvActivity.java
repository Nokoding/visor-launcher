package com.nokoding.deck;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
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
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.63 PLAY ON TV: the card. Three faces: may this play over what is in front, which player, and where to get one when
 * there is none. It lies see through on top, so a mirror or a game below is only paused. The question about ending what is
 * in front counts only keys from a real remote or gamepad (TvAdbKeyRule), and NOT NOW has the focus. Not exported,
 * private build only. Not run on a TV.
 */
public final class PtvActivity extends Activity {
    private static final int UP = 19, DOWN = 20;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<View> rows = new ArrayList<>();
    private final List<Runnable> picks = new ArrayList<>();
    private PtvServe serve;
    private TvAdbKeyRule rule;
    private View card;
    private TextView left;
    private ScrollView scroll;
    private int id, at, h;
    private boolean answered, reduce, strict, store, hubHeld;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            // 2.67: the store hint goes when its phone takes it back, is gone, or asks for something else
            if (store) {
                if (!serve.desk.storeUp(id, SystemClock.elapsedRealtime())) leave();
                else main.postDelayed(this, 500);
                return;
            }
            PtvDesk.Req r = serve.desk.card(id, SystemClock.elapsedRealtime());
            if (r == null) { leave(); return; }
            left.setText(TvAdbText.left(r.until - SystemClock.elapsedRealtime()));
            main.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        PlayDoor door = PlayDoors.get();
        if (!(door instanceof PtvServe)) { finish(); return; }
        serve = (PtvServe) door;
        reduce = getSharedPreferences("deck", Context.MODE_PRIVATE).getBoolean("reduce", false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setTurnScreenOn(true);
        build();
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        if (serve != null) build();
    }

    @SuppressWarnings("deprecation")
    private void build() {
        main.removeCallbacks(tick);
        if (card != null) card.animate().cancel();   // so a leaving card does not finish the new one
        left = null;
        rows.clear();
        picks.clear();
        answered = false;
        at = 0;
        store = getIntent().getBooleanExtra(PtvServe.EXTRA_STORE, false);
        id = getIntent().getIntExtra(PtvServe.EXTRA_ID, -1);
        PtvDesk.Req r = store ? null : serve.desk.card(id, SystemClock.elapsedRealtime());
        if (!store && r == null) { finish(); return; }

        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        int w = m.widthPixels;
        h = m.heightPixels;
        Ui.init(w, h);
        Ui.loadFonts(getAssets());

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor((Ui.T.bg0 & 0x00FFFFFF) | 0xD8000000);
        root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(h / 40, h / 40, h / 40, h / 40);   // room for the focused row, which grows a little
        col.setClipChildren(false);
        col.setClipToPadding(false);
        strict = r != null && r.state.equals(PtvDesk.ASKING);
        if (store) stores(col);
        else if (strict) question(col, r);
        else choice(col, r);
        left = text("", h * 0.024f, Ui.T.text);
        col.addView(left);
        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(col);
        root.addView(scroll, new FrameLayout.LayoutParams(w * 6 / 10, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        card = col;
        setContentView(root);
        if (!reduce) {
            card.setAlpha(0f);
            card.setTranslationY(h / 40f);
            card.animate().alpha(1f).translationY(0f).setDuration(220);
        }
        rule = new TvAdbKeyRule(SystemClock.uptimeMillis());
        select(0);
        tick.run();
        if (!store && hasWindowFocus()) serve.desk.seen(id);
    }

    private void question(LinearLayout col, PtvDesk.Req r) {
        col.addView(text("PLAY A VIDEO FROM " + r.name.toUpperCase(java.util.Locale.ROOT) + "?", h * 0.052f, Ui.T.a));
        col.addView(text(r.why.equals("game") ? "A game is in front. It goes to the background."
                : r.why.equals("call") ? "A call is going on." : "Something is being cast. Playing ends the cast.", h * 0.03f, Ui.T.text));
        row(col, null, "NOT NOW", () -> serve.desk.cancel(id, SystemClock.elapsedRealtime()), false);
        row(col, null, "PLAY IT", () -> {
            // true: no player is picked yet, the same card goes on to the list
            if (serve.desk.agree(id, this, SystemClock.elapsedRealtime())) build();
        }, false);
    }

    private void choice(LinearLayout col, PtvDesk.Req r) {
        boolean site = r.item.site != null;
        col.addView(text(r.test ? "PLAY TEST. WHICH PLAYER?" : site ? "OPEN WITH WHICH APP?" : "PLAY WITH WHICH PLAYER?", h * 0.052f, Ui.T.a));
        String kept = site ? serve.chosenSite(r.item.site.name) : serve.chosen();
        col.addView(text(r.test || PtvDesk.ASK_EVERY.equals(kept) ? "OK picks, Back cancels."
                : "Visor remembers it. Change it in Setup under PHONE LINK.", h * 0.03f, Ui.T.text));
        for (PtvList.App a : r.list) {
            row(col, icon(a.pkg), !site && serve.failed(a.pkg) ? a.name + " (FAILED PLAY TEST)" : a.name,
                    () -> serve.desk.pick(id, a.pkg, this, SystemClock.elapsedRealtime()), true);
        }
    }

    private void stores(LinearLayout col) {
        col.addView(text("NO VIDEO PLAYER ON THIS TV", h * 0.052f, Ui.T.a));
        col.addView(text("Install VLC, then send the video again.", h * 0.03f, Ui.T.text));
        row(col, null, "NOT NOW", () -> serve.desk.storeClosed(id), true);
        final int shown = id;
        new Thread(() -> {
            final List<StoreList.Store> found = StoreFinder.find(getApplicationContext(), PtvList.VLC);
            main.post(() -> {
                if (isFinishing() || !store || answered || shown != id) return;
                for (StoreList.Store s : found) {
                    Drawable d = icon(s.pkg);
                    row(col, d, s.label, () -> {
                        Intent i = s.cls.isEmpty() ? StoreFinder.launch(this, s.pkg) : StoreFinder.market(PtvList.VLC).setClassName(s.pkg, s.cls);
                        if (i == null) return;
                        try {
                            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                        } catch (RuntimeException ignored) {
                            // that store would not open
                        }
                    }, true);
                }
                select(at);
            });
        }, "deck-play-stores").start();
    }

    private Drawable icon(String pkg) {
        try {
            return getPackageManager().getApplicationIcon(pkg);
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return null;
        }
    }

    private void row(LinearLayout col, Drawable icon, String label, Runnable pick, boolean clickable) {
        final int n = rows.size();
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER);
        line.setPadding(h / 50, h / 80, h / 50, h / 80);
        if (icon != null) {
            ImageView v = new ImageView(this);
            v.setImageDrawable(icon);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(h / 18, h / 18);
            p.setMarginEnd(h / 50);
            line.addView(v, p);
        }
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, h * 0.032f);
        t.setTextColor(Ui.T.text);
        line.addView(t);
        // a phone's mouse may click a player, never the question about ending something
        if (clickable) line.setOnClickListener(v -> run(n));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = h / 70;
        // stores arrive after the card is up: they go above the last line
        col.addView(line, left != null && left.getParent() == col ? col.indexOfChild(left) : col.getChildCount(), p);
        rows.add(line);
        picks.add(pick);
    }

    private void select(int n) {
        if (rows.isEmpty()) return;
        at = Math.max(0, Math.min(rows.size() - 1, n));
        for (int i = 0; i < rows.size(); i++) {
            View v = rows.get(i);
            GradientDrawable box = new GradientDrawable();
            box.setColor(Ui.T.bg0);
            box.setStroke(Math.max(1, h / (i == at ? 270 : 540)), i == at ? Ui.T.a : (Ui.T.text & 0x00FFFFFF) | 0x50000000);
            box.setCornerRadius(h * 0.008f);
            v.setBackground(box);
            float s = i == at ? 1.03f : 1f;
            if (reduce) {
                v.setScaleX(s);
                v.setScaleY(s);
            } else v.animate().scaleX(s).scaleY(s).setDuration(150);
        }
        View v = rows.get(at);
        v.post(() -> v.requestRectangleOnScreen(new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight())));
    }

    private void run(int n) {
        if (answered || n >= picks.size()) return;
        Runnable pick = picks.get(n);
        answered = true;
        pick.run();
        // PLAY IT may have built the list of players in place, and build() starts it unanswered
        if (answered) leave();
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
        if (focus && serve != null && !store) serve.desk.seen(id);
    }

    @Override
    protected void onStart() {
        super.onStart();
        // while the question is up, no note card or wake scene may cover it
        if (serve != null) {
            NoteHub.get(this).asking = true;
            hubHeld = true;
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (hubHeld) NoteHub.get(this).asking = false;
        hubHeld = false;
        if (serve != null && !answered && !isChangingConfigurations()) {
            answered = true;
            main.removeCallbacks(tick);
            if (!store) serve.desk.cancel(id, SystemClock.elapsedRealtime());   // left with Home
            else serve.desk.storeClosed(id);
            finish();
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (k == UP || k == DOWN) {
            if (down && !answered) select(at + (k == UP ? -1 : 1));
            return true;
        }
        if (!TvAdbKeyRule.ok(k) && !TvAdbKeyRule.back(k)) return super.dispatchKeyEvent(e);
        if (answered || rule == null) return true;
        InputDevice d = e.getDevice();
        boolean trusted = !strict || TvAdbKeyRule.trusted(d != null, e.getDeviceId(), d != null && d.isVirtual(),
                d != null && Build.VERSION.SDK_INT >= 29 && d.isExternal(), d == null ? null : d.getName());
        int what = rule.key(k, down, down && e.getRepeatCount() == 0, e.getAction() == KeyEvent.ACTION_UP && !e.isCanceled(),
                e.getDeviceId(), trusted, SystemClock.uptimeMillis());
        if (what == TvAdbKeyRule.UNTRUSTED) left.setText(TvAdbText.UNCHECKED);
        if (what == TvAdbKeyRule.ALLOW) run(at);
        else if (what == TvAdbKeyRule.REFUSE) {
            answered = true;
            if (!store) serve.desk.cancel(id, SystemClock.elapsedRealtime());
            else serve.desk.storeClosed(id);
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
