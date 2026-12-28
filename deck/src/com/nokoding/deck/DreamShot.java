package com.nokoding.deck;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

/**
 * 2.33: the screensaver's last picture, handed to Deck for the cross fade out of the screensaver. The dream draws its own views to ONE
 * bitmap (no copy of it is ever made), publishes it here and wakes at once. Deck claims it once in the short window after and frees it
 * when its overlay is gone. A picture nobody claims (another app came to the front) is freed by a timer. Any error, including running
 * out of memory, gives no picture and the dream uses the 2.32 exit. Dream and Deck are one process, so a static slot is enough.
 */
final class DreamShot {
    private DreamShot() {}

    /** The picture and what Deck needs to fade it out. */
    static final class Shot {
        final Bitmap bmp;
        final int style;
        final long durMs, seed, at;

        Shot(Bitmap bmp, int style, long durMs, long seed, long at) {
            this.bmp = bmp;
            this.style = style;
            this.durMs = durMs;
            this.seed = seed;
            this.at = at;
        }

        void release() {
            try { if (bmp != null && !bmp.isRecycled()) bmp.recycle(); } catch (Throwable ignored) {}
        }
    }

    private static final HandoffSlot<Shot> SLOT = new HandoffSlot<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /**
     * Draws the view's whole tree to a new bitmap at the window size (half size if full size is out of memory). alpha is the view's own
     * alpha now (the screensaver fades in when it starts), applied here as a black layer. Main thread. @return null on any error.
     */
    static Shot capture(View v, float alpha, int style, long durMs, long seed, long now) {
        int w = v.getWidth(), h = v.getHeight();
        int[] divs = DreamShotPlan.divisors(w, h);
        for (int d : divs) {
            Bitmap b = null;
            try {
                int bw = DreamShotPlan.size(w, d), bh = DreamShotPlan.size(h, d);
                b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                c.save();
                c.scale(bw / (float) w, bh / (float) h);
                v.draw(c);
                c.restore();
                if (alpha < 0.999f) c.drawColor(Math.min(255, Math.round((1f - Math.max(0f, alpha)) * 255f)) << 24);
                return new Shot(b, style, durMs, seed, now);
            } catch (OutOfMemoryError oom) {
                if (b != null) b.recycle();
                // try the next, smaller size
            } catch (Throwable t) {
                if (b != null) b.recycle();
                return null;
            }
        }
        return null;
    }

    /** Puts the picture in the slot (freeing an older one) and starts the timer that frees it if nobody claims it. */
    static void publish(final Shot s) {
        Shot old = SLOT.put(s);
        if (old != null) old.release();
        MAIN.postDelayed(new Runnable() {
            @Override public void run() {
                Shot x = SLOT.takeIf(s);
                if (x != null) x.release();
            }
        }, DreamShotPlan.RELEASE_MS);
    }

    /** Deck takes the picture. Once, and only inside the window. A stale picture is freed and null comes back. */
    static Shot claim(long now) {
        Shot s = SLOT.take();
        if (s == null) return null;
        if (!DreamShotPlan.fresh(s.at, now) || s.bmp == null || s.bmp.isRecycled()) { s.release(); return null; }
        return s;
    }

    static void clear() {
        Shot s = SLOT.take();
        if (s != null) s.release();
    }

    static boolean pending() { return SLOT.has(); }
}
