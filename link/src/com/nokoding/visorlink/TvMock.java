package com.nokoding.visorlink;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

/** 1.14: a small drawing of the TV page the setup talks about, with the row to press lit (design rule 19). */
final class TvMock extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint words = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private String page = "", row = "";

    TvMock(Context c) {
        super(c);
        words.setTypeface(Ui.COND_B);
    }

    void show(String pageTitle, String rowTitle) {
        page = pageTitle == null ? "" : pageTitle;
        row = rowTitle == null ? "" : rowTitle;
        setContentDescription("On the TV, " + page + ", press " + row);
        invalidate();
    }

    @Override
    protected void onDraw(Canvas c) {
        float d = Ui.dpf(getContext(), 1), w = getWidth(), h = getHeight();
        r.set(2 * d, 2 * d, w - 2 * d, h - 12 * d);
        fill(c, 0xFF0B0714, 8 * d);
        stroke(c, Ui.PURPLE, 2 * d, 8 * d);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Ui.PURPLE);
        c.drawRect(w * 0.4f, h - 6 * d, w * 0.6f, h - 3 * d, paint);
        float left = 16 * d, right = w - 16 * d, inner = r.height();
        text(c, page, left, inner * 0.2f, Ui.dpf(getContext(), 13), Ui.DIM, right - left);
        for (int i = 0; i < 3; i++) {
            float top = inner * (0.28f + i * 0.23f);
            r.set(left, top, right, top + inner * 0.19f);
            if (i == 1) {
                fill(c, Ui.alpha(Ui.CYAN, 0.18f), 5 * d);
                stroke(c, Ui.CYAN, 2 * d, 5 * d);
                text(c, row, left + 10 * d, r.centerY() + 5 * d, Ui.dpf(getContext(), 14), Ui.TEXT, r.width() - 20 * d);
            } else {
                fill(c, Ui.PANEL, 5 * d);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Ui.HINT);
                c.drawRect(left + 10 * d, r.centerY() - 2 * d, left + w * (i == 0 ? 0.3f : 0.22f), r.centerY() + 2 * d, paint);
            }
        }
    }

    private void fill(Canvas c, int colour, float round) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(colour);
        c.drawRoundRect(r, round, round, paint);
    }

    private void stroke(Canvas c, int colour, float width, float round) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(width);
        paint.setColor(colour);
        c.drawRoundRect(r, round, round, paint);
    }

    private void text(Canvas c, String s, float x, float y, float size, int colour, float max) {
        words.setTextSize(size);
        words.setColor(colour);
        CharSequence cut = TextUtils.ellipsize(s, words, max, TextUtils.TruncateAt.END);
        c.drawText(cut, 0, cut.length(), x, y, words);
    }
}
