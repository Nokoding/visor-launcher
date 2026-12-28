package com.nokoding.deck;

import android.app.Activity;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * 2.31: the fallback layer for when the overlay service is off. It sits on top of Deck's own window, so Deck itself dims
 * and other apps do not. The brightness bar is drawn in the same window. HomeActivity attaches it while it is on screen.
 */
final class DimInDeck implements DimHub.Surface {
    private final Activity act;
    private DimView view;
    private DimHudView hudView;
    private final Runnable hide = this::hideHud;

    DimInDeck(Activity a) { act = a; }

    private ViewGroup decor() {
        try {
            View d = act.getWindow().getDecorView();
            return d instanceof ViewGroup ? (ViewGroup) d : null;
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void color(int argb) {
        ViewGroup d = decor();
        if (d == null) return;
        if ((argb >>> 24) == 0) {
            if (view != null) { d.removeView(view); view = null; }
            return;
        }
        if (view == null) {
            DimView v = new DimView(act);
            v.setColorInt(argb);
            d.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            view = v;
        }
        view.setColorInt(argb);
        if (hudView != null) hudView.bringToFront();
    }

    @Override public void raise() { if (view != null) view.bringToFront(); }

    @Override public void whenDrawn(Runnable r) { if (view != null) view.whenDrawn(r); else r.run(); }

    @Override
    public void hud(String label, String value, float frac) {
        ViewGroup d = decor();
        if (d == null) return;
        try {
            if (hudView == null) {
                DimHudView v = new DimHudView(act);
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(DimHudView.widthPx(), DimHudView.heightPx(), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                lp.bottomMargin = Math.round(Ui.px(110));
                d.addView(v, lp);
                hudView = v;
            }
            hudView.set(label, value, frac);
            hudView.bringToFront();
            hudView.removeCallbacks(hide);
            hudView.postDelayed(hide, 1400);
        } catch (Throwable t) {
            hudView = null;
        }
    }

    private void hideHud() {
        DimHudView v = hudView;
        hudView = null;
        ViewGroup d = decor();
        if (v != null && d != null) { try { d.removeView(v); } catch (Throwable ignored) {} }
    }

    @Override
    public void release() {
        hideHud();
        ViewGroup d = decor();
        DimView v = view;
        view = null;
        if (v != null && d != null) { try { d.removeView(v); } catch (Throwable ignored) {} }
    }
}
