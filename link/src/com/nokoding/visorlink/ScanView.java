package com.nokoding.visorlink;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;

/**
 * A scanning line that sweeps across its parent while something is being sent. Each sweep is one short animation (under 300 ms),
 * and a new one starts after a short rest for as long as the view runs. With animations off it shows a still line along the bottom
 * edge instead. Lay it over a card with a FrameLayout. It never takes touches.
 */
final class ScanView extends View {
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint still = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private boolean running;
    private float x = -1f;
    private ValueAnimator anim;
    private final Runnable next = new Runnable() {
        @Override public void run() { sweep(); }
    };

    ScanView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        line.setColor(Ui.CYAN);
        line.setStrokeWidth(2f * d);
        // the trail is a unit gradient, 0 at the left end and cyan at the right, scaled to its length when it is drawn
        trail.setShader(new LinearGradient(-1, 0, 0, 0, 0x0022E4FF, Ui.alpha(Ui.CYAN, 0.45f), Shader.TileMode.CLAMP));
        still.setColor(Ui.alpha(Ui.CYAN, 0.7f));
        setClickable(false);
        setFocusable(false);
        setVisibility(GONE);
    }

    void start() {
        if (running) return;
        running = true;
        setVisibility(VISIBLE);
        sweep();
    }

    void stop() {
        running = false;
        removeCallbacks(next);
        if (anim != null) anim.cancel();
        x = -1f;
        setVisibility(GONE);
    }

    boolean isRunning() {
        return running;
    }

    private void sweep() {
        if (!running) return;
        long dur = Anim.dur(getContext(), 280);
        if (dur <= 0) {
            x = -2f; // still mode
            invalidate();
            return;
        }
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(dur);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator va) {
                x = (Float) va.getAnimatedValue();
                invalidate();
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            private boolean cancelled;
            @Override public void onAnimationCancel(Animator a) { cancelled = true; }
            @Override public void onAnimationEnd(Animator a) {
                x = -1f;
                invalidate();
                if (!cancelled && running) postDelayed(next, 320);
            }
        });
        anim.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (anim != null) anim.cancel();
        removeCallbacks(next);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (x == -2f) {
            c.drawRect(0, h - 2 * d, w, h, still);
            return;
        }
        if (x < 0f) return;
        float px = x * w;
        float len = 60 * d;
        c.save();
        c.translate(px, 0);
        c.scale(len, 1f);
        c.drawRect(-1f, 0, 0f, h, trail);
        c.restore();
        c.drawLine(px, 0, px, h, line);
    }
}
