package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.text.TextPaint;
import android.view.View;

/**
 * 2.27 ADB LAB, OVERLAY KEYPAD: draws the number pad of AdbKeypad. It sits in a small accessibility overlay window above
 * Settings and takes no touch and no focus, so the Wireless debugging dialog stays open and stays the focused window.
 * The keys come through the accessibility key filter (AdbLabRunner.key), not through this view. Draws only when told
 * to (invalidate after a key).
 *
 * 2.28: smaller (AdbKeypadLook.WIDTH by HEIGHT, was 520 by 800) and see through. The panel, the fields and the keys are
 * drawn at about 60 percent (AdbKeypadLook), the focused key at 88 percent, the text is never faded. It sits in a
 * screen corner, not at the right edge where the dialog shows the port and the code. The port and the code are the big
 * lines at the top, so what AUTO READ read stays in view while the pad is up.
 */
final class AdbKeypadView extends View {
    private final AdbKeypad pad;
    private final TextPaint head, big, key, small;
    private final Paint fill = Ui.fill(), edge = Ui.stroke(2);
    private final Path shape = new Path();

    static int widthPx() { return Math.round(Ui.px(AdbKeypadLook.WIDTH)); }

    static int heightPx() { return Math.round(Ui.px(AdbKeypadLook.HEIGHT)); }

    AdbKeypadView(Context c) { this(c, new AdbKeypad()); }

    AdbKeypadView(Context c, AdbKeypad pad) {
        super(c);
        this.pad = pad;
        head = tp(Ui.HEAD, 22);
        big = tp(Ui.MONO_B, 46);
        key = tp(Ui.COND_B, 32);
        small = tp(Ui.MONO, 17);
        setWillNotDraw(false);
    }

    private static TextPaint tp(android.graphics.Typeface tf, float size) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        p.setTypeface(tf);
        p.setTextSize(Ui.px(size));
        return p;
    }

    @Override public boolean hasOverlappingRendering() { return false; }

    @Override protected void onDraw(Canvas c) {
        Ui.Theme t = Ui.T;
        float w = getWidth(), h = getHeight();
        Ui.cut(shape, 0, 0, w, h, Ui.px(24), Ui.px(8));
        fill.setColor(Ui.alpha(t.panel, AdbKeypadLook.PANEL_ALPHA));
        c.drawPath(shape, fill);
        edge.setColor(Ui.alpha(t.a, AdbKeypadLook.EDGE_ALPHA));
        c.drawPath(shape, edge);
        float pad0 = Ui.px(20);
        head.setColor(t.a);
        c.drawText("//", pad0, Ui.px(40), head);
        head.setColor(t.text);
        c.drawText("ADB LAB KEYPAD", pad0 + head.measureText("// "), Ui.px(40), head);

        // the two fields: the code and the port, big, what AUTO READ read is already in them
        field(c, pad0, Ui.px(54), w - 2 * pad0, "CODE", pad.codeShown(), pad.field == AdbKeypad.FIELD_CODE);
        field(c, pad0, Ui.px(126), w - 2 * pad0, "PORT", pad.portShown(), pad.field == AdbKeypad.FIELD_PORT);

        // the keys, 3 columns by 4 rows, then GO
        float top = Ui.px(204), kw = (w - 2 * pad0 - 2 * Ui.px(8)) / 3f, kh = Ui.px(58), gap = Ui.px(8);
        for (int i = 0; i < 12; i++) {
            float x = pad0 + (i % 3) * (kw + gap), y = top + (i / 3) * (kh + gap);
            keyBox(c, x, y, kw, kh, AdbKeypad.KEYS[i], pad.focus == i);
        }
        keyBox(c, pad0, top + 4 * (kh + gap), w - 2 * pad0, kh, pad.canSubmit() ? "GO: PAIR" : "GO", pad.focus == AdbKeypad.K_GO);

        // two footer lines: a message from the pad, or the key help
        float maxW = w - 2 * pad0;
        small.setColor(pad.hint.isEmpty() ? t.text : t.a);
        c.drawText(fit(pad.hint.isEmpty() ? "OK PRESSES. BACK CLOSES." : pad.hint, maxW), pad0, h - Ui.px(34), small);
        small.setColor(t.text);
        c.drawText(fit("MENU OR CH KEYS MOVE THE PAD", maxW), pad0, h - Ui.px(12), small);
    }

    private String fit(String s, float maxW) {
        if (small.measureText(s) <= maxW) return s;
        int n = s.length();
        while (n > 4 && small.measureText(s.substring(0, n) + "...") > maxW) n--;
        return s.substring(0, n) + "...";
    }

    private void field(Canvas c, float x, float y, float w, String name, String value, boolean on) {
        Ui.Theme t = Ui.T;
        float h = Ui.px(64);
        fill.setColor(Ui.alpha(t.bg0, AdbKeypadLook.FIELD_ALPHA));
        c.drawRect(x, y, x + w, y + h, fill);
        edge.setColor(on ? t.a : Ui.alpha(t.dim, AdbKeypadLook.EDGE_DIM_ALPHA));
        c.drawRect(x, y, x + w, y + h, edge);
        small.setColor(on ? t.a : t.text);
        c.drawText(name, x + Ui.px(12), y + h / 2f + Ui.px(6), small);
        big.setColor(t.text);
        c.drawText(value, x + w - Ui.px(12) - big.measureText(value), y + h - Ui.px(14), big);
    }

    private void keyBox(Canvas c, float x, float y, float w, float h, String label, boolean focus) {
        Ui.Theme t = Ui.T;
        fill.setColor(focus ? Ui.alpha(t.a, AdbKeypadLook.FOCUS_KEY_ALPHA) : Ui.alpha(t.bg0, AdbKeypadLook.KEY_ALPHA));
        c.drawRect(x, y, x + w, y + h, fill);
        edge.setColor(focus ? t.text : Ui.alpha(t.dim, AdbKeypadLook.EDGE_DIM_ALPHA));
        c.drawRect(x, y, x + w, y + h, edge);
        key.setColor(t.text);
        float tw = key.measureText(label);
        c.drawText(label, x + (w - tw) / 2f, y + h / 2f + Ui.px(11), key);
    }
}
