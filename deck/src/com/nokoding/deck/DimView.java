package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

/**
 * 2.31: the dim layer. One flat colour with alpha, drawn over everything. A frame of a fade only sets the colour and
 * draws it, so nothing is allocated while it runs.
 */
final class DimView extends View {
    private int argb;
    private Runnable drawn;
    /** After the first draw: a few frames, so the picture is really on the screen before an older layer goes. */
    private static final long SETTLE_MS = 64;

    DimView(Context c) {
        super(c);
        setWillNotDraw(false);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    @Override public boolean hasOverlappingRendering() { return false; }

    /** Sets the colour and redraws only when it changed. */
    void setColorInt(int c) {
        if (c == argb) return;
        argb = c;
        invalidate();
    }

    int colorInt() { return argb; }

    /** 2.47: runs r once this layer is on the screen. A later call takes over from an earlier one that still waits. */
    void whenDrawn(Runnable r) {
        final Runnable before = drawn;
        drawn = before == null ? r : () -> {
            before.run();
            r.run();
        };
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        if ((argb >>> 24) != 0) c.drawColor(argb);
        if (drawn != null) {
            postDelayed(drawn, SETTLE_MS);
            drawn = null;
        }
    }
}
