package com.nokoding.deck;

import android.content.res.AssetManager;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.TextPaint;

/**
 * 2.23.1: draws the filled NOTE SCENE clock: hours over minutes, every digit a vector path from the font (getTextPath),
 * its tight bounds fitted to its own cell with a stretch (NoteScene.fitBounds). It draws at the final pixel size into
 * whatever canvas it gets, so nothing is ever scaled up from a smaller bitmap. The view caches the result once a
 * minute. The Setup preview draws with the same code.
 */
final class NoteClock {
    private static final float REF = 400f;   // text size the digit paths are made at, then fitted and scaled as paths
    private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final Path[] digit = new Path[10];
    private final float[] bounds = new float[40];
    private final Path tmp = new Path();
    private final Matrix m = new Matrix();
    private final RectF rb = new RectF();
    private final float[] lines = new float[8], weights = new float[2], cells = new float[4], fit = new float[4];
    private int fontId = -1;
    /** The font name that is really in use ("SYSTEM" when the file would not load). */
    String status = "";

    private static final Typeface[] CACHE = new Typeface[ClockFont.NAMES.length];

    NoteClock() { for (int i = 0; i < 10; i++) digit[i] = new Path(); }

    /** Loads the font and builds the ten digit paths. Does nothing when it is loaded already. */
    void load(AssetManager am, int id) {
        id = ClockFont.clamp(id);
        if (id == fontId) return;
        Typeface tf = CACHE[id];
        if (tf == null) {
            try { tf = Typeface.createFromAsset(am, ClockFont.FILES[id]); } catch (Throwable t) { tf = null; }
            if (tf != null) CACHE[id] = tf;
        }
        status = tf == null ? "SYSTEM" : ClockFont.NAMES[id];
        paint.setTypeface(tf != null ? tf : Ui.COND_B);
        paint.setTextSize(REF);
        for (int d = 0; d < 10; d++) {
            digit[d].reset();
            paint.getTextPath(String.valueOf(d), 0, 1, 0f, 0f, digit[d]);
            digit[d].computeBounds(rb, true);
            bounds[d * 4] = rb.left; bounds[d * 4 + 1] = rb.top; bounds[d * 4 + 2] = rb.right; bounds[d * 4 + 3] = rb.bottom;
        }
        fontId = id;
    }

    int font() { return fontId; }

    /**
     * Draws the clock into a w by h canvas whose origin is the top left of the clock box.
     * @param u    pixels per design pixel
     * @param glow radius of the neon glow in px (0 for none)
     */
    void render(Canvas c, int w, int h, float u, int hour, int minute, boolean is24, int colorHours, int colorMinutes, float glow) {
        float[] box = {0, 0, w, h};
        NoteScene.lines(box, u, lines);
        float inset = Math.max(glow, 14f * u);
        line(c, NoteScene.hourText(hour, is24), 0, u, inset, colorHours, glow);
        line(c, NoteScene.minuteText(minute), 4, u, inset, colorMinutes, glow);
    }

    private void line(Canvas c, String text, int at, float u, float inset, int color, float glow) {
        int n = Math.min(2, text.length());
        float x = lines[at] + inset, y = lines[at + 1] + inset, rw = lines[at + 2] - 2 * inset, rh = lines[at + 3] - 2 * inset;
        if (rw <= 0 || rh <= 0) return;
        for (int i = 0; i < n; i++) {
            int d = Math.max(0, Math.min(9, text.charAt(i) - '0'));
            float bw = bounds[d * 4 + 2] - bounds[d * 4], bh = bounds[d * 4 + 3] - bounds[d * 4 + 1];
            weights[i] = bh > 0 ? bw / bh : 0.5f;
        }
        NoteScene.splitRow(x, rw, NoteScene.DIGIT_GAP * u, weights, n, cells);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(color);
        if (glow > 0) paint.setShadowLayer(glow, 0, 0, Ui.alpha(color, 0.55f)); else paint.clearShadowLayer();
        for (int i = 0; i < n; i++) {
            int d = Math.max(0, Math.min(9, text.charAt(i) - '0'));
            NoteScene.fitBounds(bounds[d * 4], bounds[d * 4 + 1], bounds[d * 4 + 2], bounds[d * 4 + 3], cells[i * 2], y, cells[i * 2 + 1], rh, fit);
            if (fit[0] <= 0 || fit[1] <= 0) continue;
            m.setScale(fit[0], fit[1]);
            m.postTranslate(fit[2], fit[3]);
            digit[d].transform(m, tmp);
            c.drawPath(tmp, paint);
        }
        paint.clearShadowLayer();
    }
}
