package com.nokoding.visorlink;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * A status chip: a small cut corner tag with a colored dot and condensed caps text, like PAIRED or TV ONLINE. When its text or
 * color changes after it has been shown, it pulses once (a quick grow and a glow flash).
 */
final class Chip extends TextView {
    private final CutDrawable bg;
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float dotR, dotGap;
    private String shown = "";
    private int shownColor;
    private boolean first = true;

    Chip(Context c) {
        super(c);
        bg = new CutDrawable(c, Ui.PANEL, Ui.DIM, 0.3f, 7);
        setBackground(bg);
        setTypeface(Ui.COND_B);
        setTextSize(12);
        setLetterSpacing(0.12f);
        setSingleLine(true);
        setIncludeFontPadding(false);
        setGravity(Gravity.CENTER_VERTICAL);
        dotR = Ui.dpf(c, 3.2f);
        dotGap = Ui.dpf(c, 8);
        int p = bg.pad();
        setPadding(p + Math.round(dotR * 2 + dotGap), p + Ui.dp(c, 3), p + Ui.dp(c, 6), p + Ui.dp(c, 3));
        dot.setStyle(Paint.Style.FILL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = Ui.dp(c, 6);
        setLayoutParams(lp);
    }

    /** Sets the text and the color. A change pulses the chip. */
    void set(String text, int color) {
        boolean changed = !first && (!text.equals(shown) || color != shownColor);
        shown = text;
        shownColor = color;
        first = false;
        setText(text);
        setTextColor(color);
        bg.setColors(mixOver(color), color);
        dot.setColor(color);
        if (changed) Anim.pulse(this, bg);
    }

    private static int mixOver(int color) {
        float t = 0.12f;
        int base = Ui.PANEL;
        int r = Math.round(((base >> 16) & 255) * (1 - t) + ((color >> 16) & 255) * t);
        int g = Math.round(((base >> 8) & 255) * (1 - t) + ((color >> 8) & 255) * t);
        int b = Math.round((base & 255) * (1 - t) + (color & 255) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float cx = bg.pad() + dotR + Ui.dpf(getContext(), 3);
        c.drawCircle(cx, getHeight() / 2f, dotR, dot);
    }
}
