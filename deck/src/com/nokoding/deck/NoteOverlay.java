package com.nokoding.deck;

import android.graphics.PixelFormat;
import android.view.WindowManager;

/**
 * 2.23: the window that shows notification cards over any app. It belongs to PsService, which already holds an
 * accessibility overlay window right (TYPE_ACCESSIBILITY_OVERLAY), so no extra permission is needed and no activity
 * has to be started from the background. The window is display only (not focusable, not touchable): keys reach the
 * cards through the service's key filter (NoteGate), and everything else goes to the app underneath.
 *
 * It exists only while there is something to show. In the NOTE SCENE (the TV was asleep and a note woke it) the window
 * is full screen and carries FLAG_KEEP_SCREEN_ON, so Android does not drop into Ambient mode while the scene shows. The
 * flag goes away when the scene ends.
 */
final class NoteOverlay implements NoteHub.Surface {
    private final PsService svc;
    private final NoteHub hub;
    private WindowManager wm;
    private NoteView view;
    private WindowManager.LayoutParams lp;
    private boolean sceneOn;
    private boolean turnOn;

    NoteOverlay(PsService svc, NoteHub hub) {
        this.svc = svc;
        this.hub = hub;
    }

    /** WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON is deprecated for activities, and still wakes the screen for a window that is not one. */
    @SuppressWarnings("deprecation")
    private static final int FLAG_TURN_SCREEN_ON = WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON;

    private static final int BASE_FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;

    private boolean ensure() {
        if (view != null) return true;
        try {
            Ui.loadFonts(svc.getAssets());
            svc.initMetrics();
            HomeActivity.themeFromPrefs(hub.prefs);
            wm = (WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE);
            NoteView v = new NoteView(svc, hub);
            lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, BASE_FLAGS, PixelFormat.TRANSLUCENT);
            lp.setTitle("Visor notifications");
            wm.addView(v, lp);
            view = v;
            svc.dimRaise();   // 2.31: the dim layer stays above the cards
            return true;
        } catch (Throwable t) {
            view = null;
            return false;
        }
    }

    private void flags() {
        if (view == null || wm == null || lp == null) return;
        int want = BASE_FLAGS | (sceneOn ? WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON : 0) | (turnOn ? FLAG_TURN_SCREEN_ON : 0);
        if (lp.flags == want) return;
        lp.flags = want;
        try { wm.updateViewLayout(view, lp); } catch (Throwable ignored) {}
    }

    @Override
    public void refresh() {
        if (hub.suppressed) { hide(); return; }
        if (hub.store.toastCount() == 0 && !sceneOn && !hub.clear.active(android.os.SystemClock.uptimeMillis())) { hide(); return; }
        if (!ensure()) return;
        view.setScene(sceneOn, sceneOn);
        view.refresh();
    }

    @Override
    public void scene(boolean on) {
        sceneOn = on;
        if (on) {
            if (!ensure()) return;
            flags();
            view.setScene(true, true);
            view.refresh();
        } else {
            flags();
            if (view != null) view.setScene(false, false);
            if (hub.store.toastCount() == 0) hide();
            else if (view != null) view.refresh();
        }
    }

    @Override
    public void sceneFadeIn() {
        NoteView v = view;
        if (v != null) v.fadeIn();
    }

    @Override
    public void sceneFadeOut(Runnable done) {
        NoteView v = view;
        if (v != null) v.fadeOut(done); else done.run();
    }

    @Override
    public void sceneLeave(Runnable done) {
        NoteView v = view;
        if (v != null) v.leave(done); else done.run();
    }

    /** 2.31: a key during the wake panel delay. */
    @Override
    public void sceneSkipDelay() {
        NoteView v = view;
        if (v != null) v.skipDelay();
    }

    @Override
    public void sceneFadeCancel() {
        NoteView v = view;
        if (v != null) v.fadeCancel();
    }

    /** 2.29: the stronger wake try. Only changes the flag of a window that exists. */
    @Override
    public void wakeFlag(boolean on) {
        turnOn = on;
        flags();
    }

    @Override
    public void hide() {
        NoteView v = view;
        view = null;
        turnOn = false;
        if (v != null) {
            try { v.release(); } catch (Throwable ignored) {}
            try { if (wm != null) wm.removeViewImmediate(v); } catch (Throwable ignored) {}
        }
        lp = null;
    }

    void themeChanged() { if (view != null) view.themeChanged(); }
}
