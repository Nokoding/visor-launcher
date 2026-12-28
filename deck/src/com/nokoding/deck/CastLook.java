package com.nokoding.deck;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.PixelCopy;
import android.view.SurfaceView;

/**
 * 2.48 UNDIM ON MOVEMENT for AirPlay and Miracast, in the ":cast" process. Every few seconds, less often when a look is slow, and only when new
 * frames arrived, it copies the mirror
 * surface into one small bitmap (the dim layer is another window and is not in it), averages that to the grid,
 * wipes the bitmap and asks MotionWatch. No picture is saved, logged or sent; only "it moved" leaves here.
 * Main thread. Nothing is allocated per look.
 */
final class CastLook implements Runnable, PixelCopy.OnPixelCopyFinishedListener {
    interface Out {
        /** How many frames have been put on the surface, or -1 when that is not counted (AirPlay video). */
        int frames();
        void moved();
        void line(String text);
    }

    private static final int W = 128, H = 72;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final SurfaceView source;
    private final Out out;
    private final MotionWatch watch = new MotionWatch();
    private final int[] pixels = new int[W * H], grid = new int[MotionWatch.N];
    private Bitmap bitmap;
    private boolean on, copying, stale, saidOk, saidFail;
    private long asked, cost;
    private int seen = -1, asking = -1;

    CastLook(SurfaceView source, Out out) {
        this.source = source;
        this.out = out;
    }

    /** Starts or stops the looks. Stopping forgets the last picture. */
    void set(boolean look) {
        if (on == look) return;
        on = look;
        h.removeCallbacks(this);
        if (look) {
            h.postDelayed(this, LookPlan.CAST_EVERY_MS);
        } else {
            forget();
        }
    }

    /** The picture changed shape: the next one is a new start. */
    void forget() {
        if (copying) stale = true;
        watch.reset();
        seen = -1;
        java.util.Arrays.fill(grid, 0);
    }

    @Override
    public void run() {
        if (!on) return;
        h.postDelayed(this, LookPlan.castInterval(cost));
        if (copying || !source.getHolder().getSurface().isValid()) return;
        asking = out.frames();
        if (asking >= 0 && asking == seen) {   // nothing new arrived, so nothing can have moved
            watch.quiet();
            return;
        }
        try {
            if (bitmap == null) bitmap = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            copying = true;
            stale = false;
            asked = SystemClock.uptimeMillis();
            PixelCopy.request(source, bitmap, this, h);
        } catch (Throwable t) {
            copying = false;
            failed(t.getClass().getSimpleName());
        }
    }

    @Override
    public void onPixelCopyFinished(int result) {
        copying = false;
        cost = SystemClock.uptimeMillis() - asked;
        boolean use = on && !stale && result == PixelCopy.SUCCESS;
        if (use) {
            bitmap.getPixels(pixels, 0, W, 0, 0, W, H);
            MotionWatch.grid(pixels, W, H, grid);
        }
        bitmap.eraseColor(0);
        java.util.Arrays.fill(pixels, 0);
        if (result != PixelCopy.SUCCESS) {
            if (result == PixelCopy.ERROR_SOURCE_NO_DATA) return;   // no frame on the surface yet
            if (on && !stale) failed("code " + result);
            return;
        }
        if (!use) return;
        seen = asking;
        if (!saidOk) {
            saidOk = true;
            out.line("movement looks work, one took " + (SystemClock.uptimeMillis() - asked) + " ms");
        }
        if (watch.look(grid, 1f, null)) out.moved();
    }

    private void failed(String why) {
        if (saidFail) return;
        saidFail = true;
        out.line("cannot look at the picture for movement (" + why + ")");
    }
}
