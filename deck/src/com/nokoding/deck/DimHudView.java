package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * 2.31: the small bar that shows while brightness changes: a label on the left, the value on the right and a bar
 * under them, in the HUD style of the toasts. Frames allocate nothing.
 */
final class DimHudView extends View {
    private final Path shape = new Path();
    private final Paint fill = Ui.fill(), edge = Ui.stroke(1), bar = Ui.fill(), barOff = Ui.fill(), tick = Ui.fill();
    private final Paint label = Ui.text(Ui.MONO_B, Ui.px(24)), value = Ui.text(Ui.MONO, Ui.px(24));
    private String text = "", right = "";
    private float frac;

    DimHudView(Context c) {
        super(c);
        setWillNotDraw(false);
        setFocusable(false);
        setClickable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        theme();
    }

    static int widthPx() { return Math.round(Ui.px(620)); }

    static int heightPx() { return Math.round(Ui.px(112)); }

    @Override public boolean hasOverlappingRendering() { return false; }

    void theme() {
        Ui.Theme t = Ui.T;
        fill.setColor(Ui.alpha(t.panel, 0.96f));
        edge.setColor(Ui.alpha(t.a, 0.8f));
        edge.setStrokeWidth(Math.max(1f, Ui.px(2)));
        bar.setColor(t.a);
        barOff.setColor(Ui.alpha(t.dim, 0.3f));
        tick.setColor(t.a);
        label.setColor(t.text);
        value.setColor(t.a);
        invalidate();
    }

    /** @param f fill of the bar, 0 to 1 */
    void set(String l, String v, float f) {
        text = l == null ? "" : l;
        right = v == null ? "" : v;
        frac = f < 0f ? 0f : (f > 1f ? 1f : f);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        Ui.cut(shape, Ui.px(2), Ui.px(2), w - Ui.px(2), h - Ui.px(2), Ui.px(18), Ui.px(6));
        c.drawPath(shape, fill);
        c.drawPath(shape, edge);
        float pad = Ui.px(30);
        c.drawRect(pad - Ui.px(14), Ui.px(26), pad - Ui.px(6), Ui.px(40), tick);
        c.drawText(text, pad + Ui.px(4), Ui.px(40), label);
        c.drawText(right, w - pad - value.measureText(right), Ui.px(40), value);
        float bw = w - 2 * pad, by = h - Ui.px(40), bh = Ui.px(14);
        c.drawRect(pad, by, pad + bw, by + bh, barOff);
        c.drawRect(pad, by, pad + bw * frac, by + bh, bar);
    }
}
