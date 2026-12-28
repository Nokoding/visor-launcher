package com.nokoding.deck;

import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.WindowManager;

/**
 * 2.31: the dim layer and the brightness bar as windows of the overlay service. Same path and the same safety rules as
 * the notification cards (NoteOverlay): TYPE_ACCESSIBILITY_OVERLAY, so no extra overlay permission, not focusable and not
 * touchable, so every key and touch goes to the app underneath. A window exists only while there is something to draw:
 * a colour of 0 (full brightness, no night light) removes the layer, so a normal TV costs nothing.
 */
final class DimOverlay implements DimHub.Surface {
    private static final int FLAGS = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
    private static final long HUD_MS = 1400;

    private final PsService svc;
    private final Handler h = new Handler(Looper.getMainLooper());
    private WindowManager wm;
    /** 2.47: the layer is swapped, never taken off and put back (DimSwap). */
    private final DimSwap<DimView> swap = new DimSwap<>(new DimSwap.Layers<DimView>() {
        @Override public DimView add(int argb) { return addLayer(argb); }
        @Override public void set(DimView v, int argb) { v.setColorInt(argb); }
        @Override public void remove(DimView v) { removeLayer(v); }
        @Override public void whenDrawn(DimView v, Runnable r) { v.whenDrawn(r); }
    });
    private DimHudView hudView;

    DimOverlay(PsService svc) { this.svc = svc; }

    private boolean wm() {
        if (wm != null) return true;
        try { wm = (WindowManager) svc.getSystemService(android.content.Context.WINDOW_SERVICE); } catch (Throwable ignored) {}
        return wm != null;
    }

    @Override
    public void color(int argb) { swap.color(argb); }

    @Override
    public void whenDrawn(Runnable r) { swap.whenDrawn(r); }

    private DimView addLayer(int argb) {
        if (!wm()) return null;
        try {
            DimView v = new DimView(svc);
            v.setColorInt(argb);
            WindowManager.LayoutParams lp = new WindowManager.LayoutParams(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, FLAGS, PixelFormat.TRANSLUCENT);
            lp.setTitle("Visor dim");
            wm.addView(v, lp);
            return v;
        } catch (Throwable t) {
            return null;
        }
    }

    private void removeLayer(DimView v) {
        if (wm != null) { try { wm.removeViewImmediate(v); } catch (Throwable ignored) {} }
    }

    /** A menu or card window was added above the layer: a new layer goes on top, then the old one goes. */
    @Override
    public void raise() { swap.raise(); }

    @Override
    public void hud(String label, String value, float frac) {
        if (!wm()) return;
        try {
            if (hudView == null) {
                Ui.loadFonts(svc.getAssets());
                svc.initMetrics();
                HomeActivity.themeFromPrefs(svc.getSharedPreferences("deck", android.content.Context.MODE_PRIVATE));
                DimHudView v = new DimHudView(svc);
                WindowManager.LayoutParams lp = new WindowManager.LayoutParams(DimHudView.widthPx(), DimHudView.heightPx(),
                        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, FLAGS & ~WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS, PixelFormat.TRANSLUCENT);
                lp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
                lp.y = Math.round(Ui.px(110));
                lp.setTitle("Visor brightness");
                wm.addView(v, lp);
                hudView = v;
            }
            hudView.set(label, value, frac);
            hudView.setAlpha(1f);
            h.removeCallbacks(hudHide);
            h.postDelayed(hudHide, HUD_MS);
        } catch (Throwable t) {
            hudView = null;
        }
    }

    private final Runnable hudHide = this::hideHud;

    private void hideHud() {
        h.removeCallbacks(hudHide);
        DimHudView v = hudView;
        hudView = null;
        if (v != null && wm != null) { try { wm.removeViewImmediate(v); } catch (Throwable ignored) {} }
    }

    @Override
    public void release() {
        hideHud();
        swap.release();
    }
}
