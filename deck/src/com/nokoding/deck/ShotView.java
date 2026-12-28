package com.nokoding.deck;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;

/**
 * 2.33: the full screen overlay that shows the screensaver's last picture over Deck, then lets it leave in the chosen style so Deck's own
 * screen shows through (a transparent surround, like leaving the wake scene). One bitmap, drawn by scaling it to the view, no copy.
 * ShotRun (pure) decides when it covers and how far it has left. FADE changes the paint alpha. The other styles go through
 * TransitionDraw with the LEAVE kind, which only picks which pixels of the picture still show.
 */
@SuppressLint("ViewConstructor")
final class ShotView extends View {
    private final DreamShot.Shot shot;
    private final ShotRun run;
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect dst = new Rect();
    private TransitionDraw xdraw;
    private TransitionRun trun;
    private float p;
    private boolean leaving;
    private final TransitionDraw.Content content = new TransitionDraw.Content() {
        @Override public void draw(Canvas c) { c.drawBitmap(shot.bmp, null, dst, paint); }
    };

    ShotView(Context c, DreamShot.Shot shot, ShotRun run) {
        super(c);
        this.shot = shot;
        this.run = run;
        setWillNotDraw(false);
        setClickable(false);
        setFocusable(false);
    }

    @Override public boolean hasOverlappingRendering() { return false; }

    /** Called by the tick: p is the progress from ShotRun, now is the clock of that call. */
    void update(long now, float p, boolean running) {
        this.p = p;
        if (running && !leaving) {
            leaving = true;
            try {
                if (shot.style != TransitionStyle.FADE) {
                    if (xdraw == null) xdraw = new TransitionDraw();
                    trun = new TransitionRun();
                    trun.startOut(run.runStartedAt(), shot.style, TransitionStyle.LEAVE, Math.max(1, shot.durMs), shot.seed);
                }
            } catch (Throwable t) {
                xdraw = null;
                trun = null;   // falls back to a fade
            }
        }
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        Bitmap b = shot.bmp;
        if (b == null || b.isRecycled()) return;
        int w = getWidth(), h = getHeight();
        dst.set(0, 0, w, h);
        if (run.waiting()) run.frame();   // a frame of Deck is being drawn under the picture
        if (!leaving || p <= 0f) {
            paint.setAlpha(255);
            c.drawBitmap(b, null, dst, paint);
            return;
        }
        if (xdraw != null && trun != null) {
            paint.setAlpha(255);
            xdraw.draw(c, w, h, android.os.SystemClock.uptimeMillis(), trun, p, false, content);
        } else {
            paint.setAlpha(Math.max(0, Math.min(255, Math.round((1f - TransitionMath.ease(p)) * 255f))));
            c.drawBitmap(b, null, dst, paint);
        }
    }

    /** Frees the picture. The view is removed by the caller. */
    void release() { shot.release(); }
}
