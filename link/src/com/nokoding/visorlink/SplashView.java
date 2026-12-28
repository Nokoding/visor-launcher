package com.nokoding.visorlink;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;

import java.util.Random;

/**
 * The short splash: the wordmark inside a cut frame on the near black background, scanlines, a little noise and one cyan scan
 * line that crosses the screen once. The sweep takes under 300 ms, the whole splash about 0.7 seconds, and a tap skips it. It is
 * drawn with a few calls per frame (one drawLines call for all scanlines, 70 small dots of noise) and no bitmaps. It is not shown
 * at all when animations are off.
 */
final class SplashView extends View {
    private final Paint bg = new Paint();
    private final Paint linesP = new Paint();
    private final Paint noiseP = new Paint();
    private final Paint word = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint scan = new Paint();
    private final CutDrawable frame;
    private final Random rnd = new Random(7);
    private final float d;
    private float[] lines = new float[0];
    private float t;
    private boolean done;
    private Runnable onDone;

    SplashView(Context c) {
        super(c);
        d = c.getResources().getDisplayMetrics().density;
        bg.setColor(Ui.BG);
        linesP.setColor(Ui.alpha(Ui.PURPLE, 0.10f));
        linesP.setStrokeWidth(Math.max(1f, d * 0.8f));
        noiseP.setColor(Ui.alpha(Ui.TEXT, 0.16f));
        word.setColor(Ui.PINK);
        word.setTypeface(Ui.COND_B);
        word.setTextAlign(Paint.Align.CENTER);
        word.setLetterSpacing(0.22f);
        word.setTextSize(sp(c, 34));
        sub.setColor(Ui.PURPLE);
        sub.setTypeface(Ui.COND_B);
        sub.setTextAlign(Paint.Align.CENTER);
        sub.setLetterSpacing(0.2f);
        sub.setTextSize(sp(c, 12));
        scan.setColor(Ui.CYAN);
        frame = new CutDrawable(c, Ui.PANEL, Ui.PINK, 0.6f, 22);
        setClickable(true);
    }

    /** Runs the splash and removes it from its parent at the end. onDone may be null. */
    void play(Runnable onDone) {
        this.onDone = onDone;
        long sweep = Anim.dur(getContext(), Motion.SPLASH_MS);
        if (sweep <= 0) {
            finish();
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(sweep);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator va) {
                t = (Float) va.getAnimatedValue();
                invalidate();
            }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator an) {
                t = 1f;
                invalidate();
                postDelayed(new Runnable() {
                    @Override public void run() { fadeOut(); }
                }, 160);
            }
        });
        a.start();
    }

    private void fadeOut() {
        if (done) return;
        long fd = Anim.dur(getContext(), Motion.DETAIL_MS);
        if (fd <= 0) {
            finish();
            return;
        }
        animate().alpha(0f).setDuration(fd).withEndAction(new Runnable() {
            @Override public void run() { finish(); }
        }).start();
    }

    private void finish() {
        if (done) return;
        done = true;
        animate().cancel();
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
        if (onDone != null) onDone.run();
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP) {
            performClick();
            fadeOut();
        }
        return true;
    }

    @Override
    public boolean performClick() {
        return super.performClick();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        int step = Math.max(3, Math.round(4 * d));
        int n = h / step + 1;
        lines = new float[n * 4];
        for (int i = 0; i < n; i++) {
            lines[i * 4] = 0;
            lines[i * 4 + 1] = i * step;
            lines[i * 4 + 2] = w;
            lines[i * 4 + 3] = i * step;
        }
        int fw = Math.min(w - Math.round(48 * d), Math.round(320 * d)), fh = Math.round(110 * d);
        int l = (w - fw) / 2, tp = h / 2 - fh / 2;
        frame.setBounds(l, tp, l + fw, tp + fh);
    }

    @Override
    protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        c.drawRect(0, 0, w, h, bg);
        c.drawLines(lines, linesP);
        frame.draw(c);
        c.drawText("VISOR LINK", w / 2f, h / 2f + 4 * d, word);
        c.drawText("VISOR TV COMPANION", w / 2f, h / 2f + 30 * d, sub);
        // a little noise, new dots every frame
        for (int i = 0; i < 70; i++) {
            float x = rnd.nextFloat() * w, y = rnd.nextFloat() * h;
            c.drawRect(x, y, x + 2 * d, y + 2 * d, noiseP);
        }
        float y = t * h;
        c.drawRect(0, y - d, w, y + d, scan);
    }

    private static float sp(Context c, float v) {
        return android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP, v, c.getResources().getDisplayMetrics());
    }
}
