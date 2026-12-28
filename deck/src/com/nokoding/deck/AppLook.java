package com.nokoding.deck;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.HardwareRenderer;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RenderNode;
import android.hardware.HardwareBuffer;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Display;

import java.nio.ByteBuffer;

/**
 * 2.48 UNDIM ON MOVEMENT: ALL APPS. The overlay service takes a screenshot, only in the last seconds before the idle
 * dim and while dimmed (LookPlan), has the GPU shrink it to 128 x 72 at once, averages that to the grid and asks
 * MotionWatch. The screenshot and the small copy are closed before the answer is used. Nothing is saved, logged or
 * sent. With any other setting no timer runs and no screenshot is ever asked for.
 *
 * Timers and state live on the main thread. The shrinking runs on one background thread, one look at a time.
 */
final class AppLook implements Runnable {
    private static final int W = 128, H = 72;
    /** A look that never answered no longer blocks the next one after this. */
    private static final long LOST_MS = 15000;

    private final PsService svc;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final MotionWatch watch = new MotionWatch();
    /** Written on the background thread, read on the main one, never both: one look is in the air at a time. */
    private final int[] pixels = new int[W * H], grid = new int[MotionWatch.N];
    private HandlerThread thread;
    private Handler background;
    private boolean flying, closed;
    private int serial, refusals;
    private long asked, cost;

    AppLook(PsService svc) { this.svc = svc; }

    /** A setting, the screen or the service changed: plan again from now. */
    void poke() {
        if (closed) return;
        h.removeCallbacks(this);
        h.post(this);
    }

    void close() {
        closed = true;
        serial++;
        h.removeCallbacks(this);
        watch.reset();
        if (thread != null) thread.quitSafely();
        thread = null;
        background = null;
    }

    @Override
    public void run() {
        h.removeCallbacks(this);
        if (closed || Build.VERSION.SDK_INT < 30) return;
        try {
            DimHub hub = DimHub.peek();
            // no timer at all unless ALL APPS is chosen and the idle dim is on: poke() starts it again
            if (hub == null || hub.undim() != LookPlan.ALL || !hub.idleOn() || !hub.awake() || !AirControl.available(svc)) {
                drop();
                return;
            }
            long now = SystemClock.uptimeMillis();
            boolean dimmed = hub.idleDimmed();
            long left = hub.idleLeft(now), every = LookPlan.appsInterval(cost, refusals);
            boolean near = dimmed || left <= LookPlan.WINDOW_MS;
            if (near && LookPlan.appsLook(LookPlan.ALL, true, true, dimmed, left, hub.lookBusy(now), svc.lookBlocked())) {
                if (!flying || now - asked > LOST_MS) look(now);
            } else {
                drop();
            }
            h.postDelayed(this, LookPlan.appsSleep(dimmed, left, every));
        } catch (Throwable t) {
            drop();
            h.postDelayed(this, LookPlan.APPS_MAX_MS);
        }
    }

    /** No longer looking: the last picture is forgotten and one still in the air is not used. */
    private void drop() {
        serial++;
        watch.reset();
    }

    private void look(long now) {
        if (Build.VERSION.SDK_INT < 30) return;
        if (background == null) {
            thread = new HandlerThread("deck-look", android.os.Process.THREAD_PRIORITY_BACKGROUND);
            thread.start();
            background = new Handler(thread.getLooper());
        }
        final int mine = serial;
        final Handler on = background;
        flying = true;
        asked = now;
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, on::post, new AccessibilityService.TakeScreenshotCallback() {
                @Override
                public void onSuccess(AccessibilityService.ScreenshotResult shot) {
                    final boolean ok = shrink(shot);
                    h.post(() -> answer(mine, ok, 0));
                }

                @Override
                public void onFailure(int code) {
                    h.post(() -> answer(mine, false, code));
                }
            });
        } catch (Throwable t) {
            answer(mine, false, -1);
        }
    }

    /** Background thread. The screen's picture goes into the grid and is closed. */
    private boolean shrink(AccessibilityService.ScreenshotResult shot) {
        if (Build.VERSION.SDK_INT < 30) return false;
        HardwareBuffer buffer = null;
        Bitmap screen = null;
        ImageReader reader = null;
        HardwareRenderer renderer = null;
        try {
            buffer = shot.getHardwareBuffer();
            screen = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());   // no pixels are copied
            if (screen == null) return false;
            reader = ImageReader.newInstance(W, H, PixelFormat.RGBA_8888, 2,
                    HardwareBuffer.USAGE_CPU_READ_OFTEN | HardwareBuffer.USAGE_GPU_COLOR_OUTPUT);
            RenderNode node = new RenderNode("deck-look");
            node.setPosition(0, 0, W, H);
            Canvas c = node.beginRecording();
            c.drawBitmap(screen, null, new Rect(0, 0, W, H), new Paint(Paint.FILTER_BITMAP_FLAG));
            node.endRecording();
            renderer = new HardwareRenderer();
            renderer.setSurface(reader.getSurface());
            renderer.setContentRoot(node);
            renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
            try (Image image = reader.acquireNextImage()) {
                if (image == null) return false;
                Image.Plane plane = image.getPlanes()[0];
                ByteBuffer data = plane.getBuffer();
                int row = plane.getRowStride(), step = plane.getPixelStride();
                for (int y = 0; y < H; y++) {
                    for (int x = 0; x < W; x++) {
                        int at = y * row + x * step;
                        pixels[y * W + x] = (data.get(at) & 255) << 16 | (data.get(at + 1) & 255) << 8 | data.get(at + 2) & 255;
                    }
                }
            }
            MotionWatch.grid(pixels, W, H, grid);
            java.util.Arrays.fill(pixels, 0);
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (renderer != null) renderer.destroy();
            if (reader != null) reader.close();
            if (screen != null) screen.recycle();
            if (buffer != null) buffer.close();
        }
    }

    /** Main thread. A refusal is no movement, and the next look waits longer each time. */
    private void answer(int mine, boolean ok, int code) {
        flying = false;
        DimHub hub = DimHub.peek();
        if (closed || hub == null) return;
        long now = SystemClock.uptimeMillis();
        cost = now - asked;
        if (!ok) {
            refusals = Math.min(refusals + 1, 8);
            hub.lookStatus = code != 0 ? "REFUSED (CODE " + code + ")" : "COULD NOT BE READ";
            return;
        }
        refusals = 0;
        hub.lookStatus = cost + " MS";
        // asked again: a note, the menu or a key may have come while the picture was on its way
        if (mine != serial || svc.lookBlocked() || !hub.idleDimmed() && hub.idleLeft(now) > LookPlan.WINDOW_MS) {
            watch.reset();
        } else if (watch.look(grid, hub.visible(), null)) {
            hub.motion();
        }
        java.util.Arrays.fill(grid, 0);
    }
}
