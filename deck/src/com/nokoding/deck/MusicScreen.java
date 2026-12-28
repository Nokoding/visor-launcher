package com.nokoding.deck;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.util.HashSet;

/**
 * 2.49 MUSIC SCREEN AFTER: the music screen over another app, in the PS menu service's overlay. Android may never
 * start a screensaver while a music app keeps the screen on, so Deck opens the same screen after a while without a key.
 * No activity is started, so leaving it is back in the same app with the music still playing. MusicGate has the rules:
 * never over a video, a game, a prompt, a note scene or a cast picture, never while the remote is in use.
 */
final class MusicScreen {
    private static final long CHECK_MS = 5000, UP_CHECK_MS = 1000;

    private final PsService svc;
    private final SharedPreferences prefs;
    private final Handler h = new Handler(Looper.getMainLooper());
    private FrameLayout window;
    private MusicView view;
    private boolean leaving;
    /** When someone last used the remote, a pad or the TV's apps. */
    private long lastUse = SystemClock.uptimeMillis();
    /** Keys whose press was taken: their repeats and release are taken too. */
    private final HashSet<Integer> taken = new HashSet<>();
    private int hatHeld;

    MusicScreen(PsService svc, SharedPreferences prefs) {
        this.svc = svc;
        this.prefs = prefs;
    }

    void start() {
        if (!MusicHub.available(svc)) return;
        MusicHub.get(svc).start();
        h.removeCallbacks(tick);
        h.postDelayed(tick, CHECK_MS);
    }

    boolean up() { return view != null && !leaving; }

    /** A key, a stick, an app change or the screen coming on. */
    void use() { lastUse = SystemClock.uptimeMillis(); }

    // ------------------------------------------------------------------ open and close

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            try { check(); } catch (Throwable t) { close(false); }
            h.postDelayed(this, up() ? UP_CHECK_MS : CHECK_MS);
        }
    };

    private void check() {
        boolean enabled = prefs.getBoolean(MusicGate.P_ON, true);
        int after = prefs.getInt(MusicGate.P_AFTER, MusicGate.AFTER_DEFAULT);
        if (up()) {
            if (MusicGate.blocked(look(enabled, after))) close(true);
            return;
        }
        long need = MusicGate.afterMs(after);
        // nothing is read while it cannot open anyway
        if (view != null || !enabled || need == 0 || SystemClock.uptimeMillis() - lastUse < need) return;
        MusicHub.get(svc).refresh();
        if (MusicGate.open(look(true, after))) open();
    }

    private MusicGate.Over look(boolean enabled, int after) {
        MusicHub hub = MusicHub.get(svc);
        MusicGate.Over o = new MusicGate.Over();
        o.enabled = enabled;
        o.after = after;
        o.idleMs = SystemClock.uptimeMillis() - lastUse;
        PowerManager pm = (PowerManager) svc.getSystemService(Context.POWER_SERVICE);
        o.screenOn = pm == null || pm.isInteractive();
        o.playing = hub.playing();
        o.dreaming = svc.dreaming();
        NoteHub nh = NoteHub.peek();
        HomeActivity home = HomeActivity.front;
        o.prompt = svc.promptUp() || home != null && home.musicBlocked();
        o.noteScene = nh != null && (nh.sceneUp || nh.dreamUp);
        o.noteCards = nh != null && nh.showing();
        o.codeCard = CodeBoard.showing();
        o.castPicture = CastState.NOW.on && !hub.airPlaying();
        // AirPlay sound has Deck's own card in front: the app behind it says nothing
        boolean cast = CastState.NOW.castScreen();
        String fg = svc.fgPackage();
        boolean own = home != null || cast;
        o.frontUnknown = !own && fg == null;
        o.game = !own && fg != null && (svc.gameInFront() || PsService.isGame(svc.getPackageManager(), fg));
        o.video = hub.videoPlaying() || !own && hub.videoApp(fg);
        return o;
    }

    private void open() {
        try {
            Ui.loadFonts(svc.getAssets());
            svc.initMetrics();
            HomeActivity.themeFromPrefs(prefs);
            FrameLayout w = new FrameLayout(svc);
            MusicView v = new MusicView(svc, prefs);
            w.addView(v, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            w.setOnClickListener(x -> { use(); close(true); });   // a tap or a mouse click leaves
            w.setAlpha(0f);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT);
            lp.setTitle("Visor music screen");
            manager().addView(w, lp);
            window = w;
            view = v;
            leaving = false;
            hatHeld = 0;
            svc.dimRaise();
            svc.musicSticks(true);
            v.start();
            MusicHub hub = MusicHub.get(svc);
            hub.add(changed);
            if (hub.takeAirWanted()) AirControl.event(svc, AirControl.EVENT_ASK, null);
            changed.run();
            if (view != v || leaving) return;   // nothing to show after all
            boolean reduce = prefs.getBoolean("reduce", false);
            w.animate().alpha(1f).setDuration(reduce ? MusicLook.REDUCE_MS : MusicLook.OPEN_MS).start();
            LinkLog.get(svc).add(LinkLogFmt.K_NOTE, "MUSIC SCREEN OPENED OVER AN APP");
        } catch (Throwable t) {
            close(false);
        }
    }

    private final Runnable changed = new Runnable() {
        @Override public void run() {
            if (view == null || leaving) return;
            MusicHub.Now n = MusicHub.get(svc).now();
            if (n == null) { close(true); return; }   // paused or stopped for 5 minutes
            view.show(n);
            // music on a phone does not keep the TV awake: its own screensaver and sleep go on as usual
            window.setKeepScreenOn(n.playing && !n.phone);
        }
    };

    /** Fades out (or goes at once). Keys stop belonging to it straight away. */
    void close(boolean animate) {
        final FrameLayout w = window;
        if (w == null) return;
        MusicHub.get(svc).remove(changed);
        svc.musicSticks(false);
        if (animate && !leaving) {
            leaving = true;
            w.setKeepScreenOn(false);
            w.animate().cancel();
            long ms = prefs.getBoolean("reduce", false) ? MusicLook.REDUCE_MS : MusicLook.CLOSE_MS;
            w.animate().alpha(0f).setDuration(ms).start();
            h.postDelayed(remove, ms + 20);
            return;
        }
        if (!animate) remove.run();
    }

    private final Runnable remove = new Runnable() {
        @Override public void run() {
            h.removeCallbacks(this);
            FrameLayout w = window;
            MusicView v = view;
            window = null;
            view = null;
            leaving = false;
            if (v != null) v.stop();
            if (w != null) {
                w.animate().cancel();
                try { manager().removeViewImmediate(w); } catch (Throwable ignored) {}
            }
        }
    };

    void destroy() {
        close(false);
        h.removeCallbacksAndMessages(null);
        taken.clear();
    }

    private WindowManager manager() { return (WindowManager) svc.getSystemService(Context.WINDOW_SERVICE); }

    // ------------------------------------------------------------------ keys

    /** The repeats and the release of a taken press. Call first. */
    boolean swallow(KeyEvent e) {
        int code = e.getKeyCode();
        if (e.getAction() == KeyEvent.ACTION_UP) return taken.remove(code);
        if (e.getRepeatCount() == 0) { taken.remove(code); return false; }
        if (!taken.contains(code)) return false;
        int a = MusicGate.key(code, false);
        if (up() && view.phone()) a = MusicGate.forPhone(a, code);
        if (up() && (a == MusicGate.ACT_VOL_UP || a == MusicGate.ACT_VOL_DOWN)) view.act(a);
        return true;
    }

    /** A new press while the screen shows. @return true when the app underneath must not see it */
    boolean key(KeyEvent e, boolean menuKey) {
        if (!up() || e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() > 0) return false;
        int a = MusicGate.key(e.getKeyCode(), menuKey);
        if (view.phone()) a = MusicGate.forPhone(a, e.getKeyCode());
        if (a == MusicGate.ACT_VOLUME_KEY) { view.act(a); return false; }   // the system turns the volume, the screen stays and shows the hint
        if (a == MusicGate.ACT_LEAVE_PASS) { close(true); return false; }
        taken.add(e.getKeyCode());
        if (MusicGate.stays(a)) view.act(a);
        else close(true);
        return true;
    }

    /** A gamepad's D-pad axes and sticks while the screen shows. */
    boolean motion(MotionEvent e) {
        if (!up()) return false;
        float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
        int a = MusicGate.hat(hx, hy);
        if (a != hatHeld) {
            hatHeld = a;
            if (a != 0) view.act(a);
        }
        if (a != 0) use();
        if (DreamRules.stickWakes(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y),
                e.getAxisValue(MotionEvent.AXIS_Z), e.getAxisValue(MotionEvent.AXIS_RZ), 0, 0,
                e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_RTRIGGER))) {
            use();
            close(true);
        }
        return true;
    }
}
