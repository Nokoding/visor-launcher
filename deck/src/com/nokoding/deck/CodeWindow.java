package com.nokoding.deck;

import android.graphics.PixelFormat;
import android.view.WindowManager;

/**
 * 2.46: the card's window over any app: the same accessibility overlay NoteOverlay uses, so no activity is
 * started and no permission is needed. It takes no focus and no touches; keys come through the service's filter.
 */
final class CodeWindow implements CodeBoard.Spot {
    private final PsService svc;
    private CodeView view;

    CodeWindow(PsService svc) {
        this.svc = svc;
    }

    @Override
    @SuppressWarnings("deprecation")
    public boolean show(String digits, String who) {
        android.content.SharedPreferences prefs = svc.getSharedPreferences("deck", android.content.Context.MODE_PRIVATE);
        try {
            if (view == null || view.leavingNow()) {
                remove();
                Ui.loadFonts(svc.getAssets());
                svc.initMetrics();
                svc.musicAway();   // 2.49
                HomeActivity.themeFromPrefs(prefs);
                CodeView v = new CodeView(svc, false);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
                                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                        PixelFormat.TRANSLUCENT);
                lp.setTitle("Visor AirPlay code");
                ((WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE)).addView(v, lp);
                view = v;
                svc.dimRaise();
            }
            view.present(digits, who, prefs.getInt(NoteHub.P_POS, 0) == 1, prefs.getBoolean("reduce", false));
            return true;
        } catch (Throwable t) {
            view = null;
            return false;
        }
    }

    @Override
    public void hide() {
        final CodeView v = view;
        if (v != null) v.leave(() -> {
            if (view == v) remove();
        });
    }

    void remove() {
        CodeView v = view;
        view = null;
        if (v == null) return;
        try {
            ((WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE)).removeViewImmediate(v);
        } catch (Throwable ignored) {
            // already gone with the service
        }
    }

    @Override
    public void armed(boolean on) {
        if (view != null) view.armed(on);
    }

    @Override
    public void finishAnimation() {
        if (view != null) view.finishAnimation();
    }
}
