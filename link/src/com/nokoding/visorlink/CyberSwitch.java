package com.nokoding.visorlink;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * An on or off switch in the same cut corner style. The knob slides over in a short animation when animations are on.
 * Tapping it (or the row around it, see ToggleRow) toggles it and calls the listener.
 */
final class CyberSwitch extends View {
    interface Listener {
        void onChanged(boolean on);
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path track = new Path();
    private final float w, h, cut;
    private boolean on;
    private float pos;
    private Listener listener;

    CyberSwitch(Context c) {
        super(c);
        w = Ui.dpf(c, 54);
        h = Ui.dpf(c, 28);
        cut = Ui.dpf(c, 7);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) { toggle(); }
        });
    }

    void setListener(Listener l) {
        listener = l;
    }

    boolean isOn() {
        return on;
    }

    /** Sets the state without calling the listener and without animation. */
    void setOn(boolean v) {
        on = v;
        pos = v ? 1f : 0f;
        invalidate();
    }

    void toggle() {
        on = !on;
        long d = Anim.dur(getContext(), 140);
        if (d > 0) {
            ValueAnimator a = ValueAnimator.ofFloat(pos, on ? 1f : 0f);
            a.setDuration(d);
            a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override public void onAnimationUpdate(ValueAnimator va) {
                    pos = (Float) va.getAnimatedValue();
                    invalidate();
                }
            });
            a.start();
        } else {
            pos = on ? 1f : 0f;
            invalidate();
        }
        if (listener != null) listener.onChanged(on);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(Math.round(w + Ui.dpf(getContext(), 6)), Math.round(h + Ui.dpf(getContext(), 6)));
    }

    @Override
    protected void onDraw(Canvas c) {
        float ox = (getWidth() - w) / 2f, oy = (getHeight() - h) / 2f;
        int color = on ? Ui.CYAN : Ui.DIM;
        track.reset();
        track.moveTo(ox + cut, oy);
        track.lineTo(ox + w, oy);
        track.lineTo(ox + w, oy + h - cut);
        track.lineTo(ox + w - cut, oy + h);
        track.lineTo(ox, oy + h);
        track.lineTo(ox, oy + cut);
        track.close();
        p.setStyle(Paint.Style.FILL);
        p.setColor(Ui.alpha(color, on ? 0.18f : 0.06f));
        c.drawPath(track, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dpf(getContext(), 1.2f));
        p.setColor(Ui.alpha(color, 0.9f));
        c.drawPath(track, p);
        float k = h - Ui.dpf(getContext(), 10);
        float kx = ox + Ui.dpf(getContext(), 5) + pos * (w - k - Ui.dpf(getContext(), 10));
        float ky = oy + Ui.dpf(getContext(), 5);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        c.drawRect(kx, ky, kx + k, ky + k, p);
        if (on) {
            p.setColor(Ui.alpha(color, 0.25f));
            c.drawRect(kx - Ui.dpf(getContext(), 2), ky - Ui.dpf(getContext(), 2), kx + k + Ui.dpf(getContext(), 2), ky + k + Ui.dpf(getContext(), 2), p);
        }
    }
}
