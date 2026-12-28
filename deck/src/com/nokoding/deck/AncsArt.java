package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/**
 * 2.64: the small drawing of the spot to tap on the iPhone or iPad (and the check mark above it). Plain shapes in the
 * theme's colors, nothing allocated per frame. Private build only.
 */
final class AncsArt extends View {
    static final int NONE = 0, LIST = 1, PAIR = 2, SWITCH = 3, ALLOW = 4, MESSAGE = 5, FORGET = 6;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private int kind = NONE;
    private String tv = "";

    AncsArt(Context c) {
        super(c);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        text.setTypeface(Ui.COND_B);
    }

    void show(int kind, String tv) {
        if (this.kind == kind && this.tv.equals(tv)) return;
        this.kind = kind;
        this.tv = tv;
        invalidate();
    }

    private void box(Canvas c, float l, float t, float rr, float b, int color, float round) {
        r.set(l, t, rr, b);
        fill.setColor(color);
        c.drawRoundRect(r, round, round, fill);
    }

    private void ring(Canvas c, float l, float t, float rr, float b, int color, float round, float width) {
        r.set(l, t, rr, b);
        line.setColor(color);
        line.setStrokeWidth(width);
        c.drawRoundRect(r, round, round, line);
    }

    private void word(Canvas c, String s, float x, float mid, float size, int color, Paint.Align align, float most) {
        text.setTextSize(size);
        text.setColor(color);
        text.setTextAlign(align);
        CharSequence cut = TextUtils.ellipsize(s, text, most, TextUtils.TruncateAt.END);
        c.drawText(cut, 0, cut.length(), x, mid - (text.ascent() + text.descent()) / 2f, text);
    }

    @Override
    protected void onDraw(Canvas c) {
        if (kind == NONE) return;
        Ui.Theme t = Ui.T;
        float h = getHeight(), w = Math.min(getWidth(), h * 1.9f), x = (getWidth() - w) / 2f;
        float u = h / 100f, round = 5 * u, big = 10 * u;
        // the iPhone or iPad
        box(c, x, u, x + w, h - u, t.panel, 9 * u);
        ring(c, x, u, x + w, h - u, t.dim, 9 * u, u);
        float l = x + 8 * u, rr = x + w - 8 * u, most = w * 0.6f;
        switch (kind) {
            case LIST:
                word(c, "Bluetooth", l, 16 * u, big, t.dim, Paint.Align.LEFT, most);
                for (int i = 0; i < 3; i++) {
                    float top = (28 + i * 23) * u;
                    box(c, l, top, rr, top + 19 * u, t.bg0, round);
                    if (i != 1) { box(c, l + 5 * u, top + 8 * u, l + 45 * u, top + 11 * u, t.dim, u); continue; }
                    ring(c, l, top, rr, top + 19 * u, t.a, round, 2 * u);
                    word(c, tv, l + 5 * u, top + 9.5f * u, big, t.text, Paint.Align.LEFT, most);
                    word(c, "TAP", rr - 5 * u, top + 9.5f * u, big, t.a, Paint.Align.RIGHT, most);
                }
                break;
            case PAIR:
            case ALLOW: {
                word(c, kind == PAIR ? "Bluetooth Pairing Request" : "Show Notifications?", x + w / 2, 24 * u, big, t.text, Paint.Align.CENTER, w * 0.9f);
                word(c, kind == PAIR ? "123 456" : tv, x + w / 2, 45 * u, kind == PAIR ? 16 * u : big, t.dim, Paint.Align.CENTER, w * 0.9f);
                box(c, l, 66 * u, x + w / 2 - 3 * u, 88 * u, t.bg0, round);
                box(c, x + w / 2 + 3 * u, 66 * u, rr, 88 * u, t.a, round);
                word(c, kind == PAIR ? "Cancel" : "Don't Allow", (l + x + w / 2) / 2, 77 * u, big, t.dim, Paint.Align.CENTER, w * 0.4f);
                word(c, kind == PAIR ? "Pair" : "Allow", (rr + x + w / 2) / 2, 77 * u, big, t.bg0, Paint.Align.CENTER, w * 0.4f);
                break;
            }
            case SWITCH:
            case FORGET: {
                box(c, l, 10 * u, rr, 34 * u, t.bg0, round);
                word(c, tv, l + 5 * u, 22 * u, big, t.text, Paint.Align.LEFT, most);
                line.setColor(t.a);
                line.setStrokeWidth(1.6f * u);
                c.drawCircle(rr - 12 * u, 22 * u, 8 * u, line);
                word(c, "i", rr - 12 * u, 22 * u, big, t.a, Paint.Align.CENTER, most);
                word(c, "then", x + w / 2, 47 * u, 8 * u, t.dim, Paint.Align.CENTER, most);
                box(c, l, 60 * u, rr, 88 * u, t.bg0, round);
                ring(c, l, 60 * u, rr, 88 * u, t.a, round, 2 * u);
                if (kind == FORGET) {
                    word(c, "Forget This Device", x + w / 2, 74 * u, big, Ui.DANGER, Paint.Align.CENTER, w * 0.85f);
                    break;
                }
                word(c, "Share System Notifications", l + 4 * u, 74 * u, 8.5f * u, t.text, Paint.Align.LEFT, w - 50 * u);
                box(c, rr - 27 * u, 67 * u, rr - 4 * u, 81 * u, t.a, 7 * u);
                fill.setColor(t.text);
                c.drawCircle(rr - 11 * u, 74 * u, 5.5f * u, fill);
                break;
            }
            default: {   // MESSAGE: a new message on top of the screen
                box(c, l, 12 * u, rr, 50 * u, t.bg0, round);
                ring(c, l, 12 * u, rr, 50 * u, t.a, round, 2 * u);
                box(c, l + 6 * u, 20 * u, l + 28 * u, 42 * u, t.a, round);
                word(c, "New Message", l + 35 * u, 24 * u, big, t.text, Paint.Align.LEFT, most);
                word(c, "Hello", l + 35 * u, 38 * u, big, t.dim, Paint.Align.LEFT, most);
                word(c, "then look at the TV", x + w / 2, 72 * u, big, t.dim, Paint.Align.CENTER, w * 0.85f);
                break;
            }
        }
    }

    /** A drawn check mark and what is done, on its own small view. */
    static final class Check extends View {
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private String what = "";

        Check(Context c) {
            super(c);
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            text.setTypeface(Ui.COND_B);
        }

        void done(String s) {
            what = s;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            if (what.isEmpty()) return;
            float h = getHeight(), u = h / 10f;
            line.setColor(Ui.T.b);
            line.setStrokeWidth(1.4f * u);
            c.drawCircle(5 * u, 5 * u, 4.2f * u, line);
            c.drawLine(3 * u, 5.2f * u, 4.5f * u, 6.7f * u, line);
            c.drawLine(4.5f * u, 6.7f * u, 7.2f * u, 3.5f * u, line);
            text.setTextSize(h * 0.8f);
            text.setColor(Ui.T.b);
            c.drawText(what, h * 1.35f, 5 * u - (text.ascent() + text.descent()) / 2f, text);
        }
    }
}
