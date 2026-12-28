package com.nokoding.deck;

import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Build;
import android.service.dreams.DreamService;
import android.util.DisplayMetrics;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;

/**
 * 2.7: Deck's own screensaver. Android calls it a dream. Pick it with the adb commands in
 * docs/screensaver.md (tools/enable-screensaver.sh), or in the TV's own screensaver settings if it
 * has them. The view tree is built when the dream starts and freed when it stops.
 *
 * The dream is interactive on purpose. A non interactive DreamService wakes on every generic motion
 * event, and a gamepad stick that rests a little off centre sends them all the time. Deck's own rules
 * (DreamRules) wake it on any key, any touch, any pointer movement and any gamepad push beyond a small
 * deadzone. The Back key and all others are handled here, so nothing is left to the base class.
 */
public final class DeckDream extends DreamService implements DreamRoot.Host {
    private DreamRoot root;
    private SharedPreferences prefs;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        try {
            prefs = getSharedPreferences("deck", MODE_PRIVATE);
            LinkLog.processStart(this, "SCREENSAVER");   // 2.29
            InputWatch.init(prefs);
            setInteractive(true);
            setFullscreen(true);
            Ui.loadFonts(getAssets());
            initMetrics();
            HomeActivity.themeFromPrefs(prefs);
            root = new DreamRoot(this, prefs, this);
            root.withNotes = true;   // 2.23: notification cards in the scene
            setContentView(root);
        } catch (Throwable t) {
            finish();
        }
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        try {
            if (root != null) root.start();
        } catch (Throwable t) {
            finish();
        }
    }

    @Override
    public void onDreamingStopped() {
        try { if (root != null) root.stop(); } catch (Throwable ignored) {}
        super.onDreamingStopped();
    }

    @Override
    public void onDetachedFromWindow() {
        try { if (root != null) root.stop(); } catch (Throwable ignored) {}
        root = null;
        super.onDetachedFromWindow();
    }

    @Override public void wake() { wakeUp(); }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        InputWatch.key(e, android.os.SystemClock.uptimeMillis());   // 2.23: the last input device, for the surfaces that follow it
        // 2.23: a card in the scene takes its keys first. With the overlay service on, the service already offered the key to the cards.
        NoteHub nh = NoteHub.peek();
        DreamRoot r = root;
        boolean leaving = r != null && r.leaving();   // 2.32: while the screensaver fades out every key belongs to the exit
        if (nh != null && !leaving && PsService.live == null && nh.dreamUp && nh.onKey(e, InputWatch.padKey(e), true, true)) return true;
        // 2.49: on the music screen OK, the arrows and volume act on the music and it stays
        if (r != null && r.musicKey(e)) return true;
        // 2.32: the first wake event plays the exit (the dream fades out), a fresh press during it finishes it at once. Every key is consumed here as before.
        if (r != null && r.wakeKey(e)) r.requestWake(DreamExitPlan.fresh(e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount()));
        return true;
    }

    @Override
    public boolean dispatchKeyShortcutEvent(KeyEvent e) { return dispatchKeyEvent(e); }

    @Override
    public boolean dispatchTouchEvent(MotionEvent e) {
        DreamRoot r = root;
        if (r != null && r.wakeTouch(e)) r.requestWake(e.getActionMasked() == MotionEvent.ACTION_DOWN);
        return true;
    }

    @Override
    public boolean dispatchTrackballEvent(MotionEvent e) { return dispatchGenericMotionEvent(e); }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent e) {
        // 2.40: with a note's flyout open, the hat and the left stick pick its direction instead of waking the screensaver
        NoteHub nh = NoteHub.peek();
        if (nh != null && nh.fly.active) {
            float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
            if (nh.flyStick(Math.abs(hx) > 0.5f ? hx : e.getAxisValue(MotionEvent.AXIS_X), Math.abs(hy) > 0.5f ? hy : e.getAxisValue(MotionEvent.AXIS_Y))) return true;
        }
        DreamRoot r = root;
        if (r != null && r.wakeMotion(e)) r.requestWake(false);
        return true;
    }

    @SuppressWarnings("deprecation")
    private void initMetrics() {
        int w = 1920, hh = 1080;
        try {
            WindowManager m = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (Build.VERSION.SDK_INT >= 30) {
                Rect b = m.getMaximumWindowMetrics().getBounds();
                w = b.width(); hh = b.height();
            } else {
                DisplayMetrics dm = new DisplayMetrics();
                m.getDefaultDisplay().getRealMetrics(dm);
                w = dm.widthPixels; hh = dm.heightPixels;
            }
        } catch (Throwable ignored) {}
        if (w < hh) { int t = w; w = hh; hh = t; }
        Ui.init(w, hh);
    }
}
