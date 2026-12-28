package com.nokoding.visorlink;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;

/**
 * The little animations. Every one asks Motion first: nothing runs when the Settings switch ANIMATIONS is off, when the system
 * animator scale is 0 ("Remove animations") or when the system has animators disabled, and no duration is over 300 ms of real
 * time. ViewPropertyAnimator and ValueAnimator only, no bitmaps. NOT tried on a phone.
 */
final class Anim {
    private static final DecelerateInterpolator DECEL = new DecelerateInterpolator(1.6f);

    private Anim() {}

    static float scale(Context c) {
        return Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
    }

    /** True when animations should run now. */
    static boolean on(Context c) {
        return Motion.enabled(scale(c), Prefs.animations(Prefs.of(c)), ValueAnimator.areAnimatorsEnabled());
    }

    /** The duration to give an animator, 0 when animations are off. */
    static long dur(Context c, long wantedMs) {
        float s = scale(c);
        return Motion.duration(wantedMs, s, Motion.enabled(s, Prefs.animations(Prefs.of(c)), ValueAnimator.areAnimatorsEnabled()));
    }

    /** A view slides in from the side (dir +1 from the right, -1 from the left) while it fades in. */
    static void slideIn(View v, int dir, long wantedMs) {
        long d = dur(v.getContext(), wantedMs);
        v.animate().cancel();
        if (d <= 0) {
            settle(v);
            return;
        }
        v.setAlpha(0f);
        v.setTranslationX(dir * Ui.dpf(v.getContext(), 36));
        v.animate().alpha(1f).translationX(0f).setDuration(d).setInterpolator(DECEL).start();
    }

    /** A view slides out to the side while it fades out, then runs end. With no animation it runs end at once. */
    static void slideOut(final View v, int dir, long wantedMs, final Runnable end) {
        long d = dur(v.getContext(), wantedMs);
        v.animate().cancel();
        if (d <= 0) {
            if (end != null) end.run();
            return;
        }
        v.animate().alpha(0f).translationX(dir * Ui.dpf(v.getContext(), 36)).setDuration(d).setInterpolator(DECEL)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        settle(v);
                        if (end != null) end.run();
                    }
                }).start();
    }

    /** Puts a view back to rest, whatever an unfinished animation left on it. */
    static void settle(View v) {
        v.animate().cancel();
        v.setAlpha(1f);
        v.setTranslationX(0f);
        v.setTranslationY(0f);
        v.setScaleX(1f);
        v.setScaleY(1f);
    }

    /** New text never cuts: the old one fades out, the new one fades in. */
    static void swap(final android.widget.TextView v, final CharSequence s) {
        if (s.toString().contentEquals(v.getText()) && v.getAlpha() == 1f) return;
        long d = dur(v.getContext(), 120);
        v.animate().cancel();
        if (d <= 0 || v.getText().length() == 0 || !v.isShown()) {
            v.setText(s);
            v.setAlpha(1f);
            return;
        }
        v.animate().alpha(0f).setDuration(d).withEndAction(new Runnable() {
            @Override public void run() {
                v.setText(s);
                v.animate().alpha(1f).setDuration(Math.max(1, dur(v.getContext(), 120))).start();
            }
        }).start();
    }

    /** A view fades in or fades out before it is gone. */
    static void visible(final View v, boolean on) {
        visible(v, on, View.GONE);
    }

    /** hidden is View.GONE, or View.INVISIBLE to keep the space. */
    static void visible(final View v, boolean on, final int hidden) {
        long d = dur(v.getContext(), 180);
        v.animate().cancel();
        if (on) {
            if (v.getVisibility() != View.VISIBLE) v.setAlpha(d > 0 ? 0f : 1f);
            v.setVisibility(View.VISIBLE);
            if (d > 0) v.animate().alpha(1f).setDuration(d).start(); else v.setAlpha(1f);
        } else if (d > 0 && v.isShown()) {
            v.animate().alpha(0f).setDuration(d).withEndAction(new Runnable() {
                @Override public void run() { v.setVisibility(hidden); v.setAlpha(1f); }
            }).start();
        } else {
            v.setVisibility(hidden);
        }
    }

    /** Puts the children of a column back to rest. */
    static void settleChildren(ViewGroup g) {
        for (int i = 0; i < g.getChildCount(); i++) settle(g.getChildAt(i));
    }

    /** The children of a column slide up and fade in one after another. Only the first few are staggered. */
    static void staggerIn(ViewGroup col) {
        Context c = col.getContext();
        if (!on(c)) return;
        long d = dur(c, Motion.CARD_MS);
        if (d <= 0) return;
        int n = col.getChildCount();
        float rise = Ui.dpf(c, 14);
        for (int i = 0; i < n; i++) {
            View v = col.getChildAt(i);
            v.animate().cancel();
            if (i >= 9) { settle(v); continue; }
            v.setAlpha(0f);
            v.setTranslationY(rise);
            v.animate().alpha(1f).translationY(0f).setDuration(d).setStartDelay(Motion.stagger(i, true)).setInterpolator(DECEL).start();
        }
    }

    /** A status chip pulse: a quick grow and shrink with a glow flash. */
    static void pulse(final View v, CutDrawable bg) {
        long d = dur(v.getContext(), Motion.CHIP_MS);
        if (d <= 0) return;
        v.animate().cancel();
        v.animate().scaleX(1.14f).scaleY(1.14f).setDuration(d / 2).withEndAction(new Runnable() {
            @Override public void run() { v.animate().scaleX(1f).scaleY(1f).setDuration(Math.max(1, dur(v.getContext(), Motion.CHIP_MS) / 2)).start(); }
        }).start();
        flash(v.getContext(), bg);
    }

    /** The glow of a CutDrawable flares and fades. */
    static void flash(Context c, final CutDrawable bg) {
        if (bg == null) return;
        long d = dur(c, Motion.FLASH_MS);
        if (d <= 0) return;
        ValueAnimator a = ValueAnimator.ofFloat(1f, 0f);
        a.setDuration(d);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator va) { bg.setFlash((Float) va.getAnimatedValue()); }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) { bg.setFlash(0f); }
            @Override public void onAnimationCancel(Animator an) { bg.setFlash(0f); }
        });
        a.start();
    }

    /** The press: a small scale down while a finger is on the view, back on release. */
    static void press(View v, boolean down) {
        long d = dur(v.getContext(), Motion.PRESS_MS);
        float s = down ? 0.965f : 1f;
        if (d <= 0) {
            v.setScaleX(1f);
            v.setScaleY(1f);
            return;
        }
        v.animate().scaleX(s).scaleY(s).setDuration(d).start();
    }
}
