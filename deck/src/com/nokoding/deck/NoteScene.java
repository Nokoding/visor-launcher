package com.nokoding.deck;

/**
 * 2.23: the NOTE SCENE layout and the clock fit math. Pure Java.
 *
 * The scene has two halves: the filled clock on the left, the cards on the right. The clock is two lines,
 * hours over minutes, each squeezed or stretched on its own to fill its box like the Apple Watch numerals.
 * The squash is clamped: the horizontal and vertical scale never differ by more than MAX_SQUASH, so the digits
 * never look worse than about 1 to 2.2 either way.
 */
final class NoteScene {
    private NoteScene() {}

    static final float MAX_SQUASH = 2.2f;
    /** Design px (1920 by 1080). */
    static final float MARGIN = 72, GAP = 36, CARD_H = 150, CARD_GAP = 18, CARD_W_TOAST = 620, TOAST_MARGIN = 40;

    /**
     * Fits a line of natural size natW x natH into a box. out = {scaleX, scaleY, offsetX, offsetY}: draw the line
     * scaled by those factors with its top left corner at (boxX + offsetX, boxY + offsetY). The line always stays
     * inside the box and is centred in what is left. A bad size gives scale 0.
     */
    static void fit(float natW, float natH, float boxW, float boxH, float[] out) {
        out[0] = out[1] = out[2] = out[3] = 0;
        if (!(natW > 0) || !(natH > 0) || !(boxW > 0) || !(boxH > 0)) return;
        float sx = boxW / natW, sy = boxH / natH;
        // never more than MAX_SQUASH apart: shrink the axis that is stretched more
        if (sx > sy * MAX_SQUASH) sx = sy * MAX_SQUASH;
        else if (sy > sx * MAX_SQUASH) sy = sx * MAX_SQUASH;
        out[0] = sx;
        out[1] = sy;
        out[2] = (boxW - natW * sx) / 2f;
        out[3] = (boxH - natH * sy) / 2f;
    }

    /** 2.23.1: fixed gaps (design px) between the digits of a line, and the lowest weight a narrow digit like 1 gets in its line. */
    static final float DIGIT_GAP = 16, MIN_WEIGHT = 0.30f;

    /**
     * 2.23.1: fits the TIGHT bounds of a digit path (no side bearings) to a cell, stretched non uniformly with the
     * squash clamp, centred in what is left. out = {sx, sy, tx, ty}: a path point (x, y) is drawn at
     * (x * sx + tx, y * sy + ty), which puts the bounds inside the cell. A bad size gives scale 0.
     */
    static void fitBounds(float l, float t, float r, float b, float cx, float cy, float cw, float ch, float[] out) {
        float[] f = new float[4];
        fit(r - l, b - t, cw, ch, f);
        out[0] = f[0];
        out[1] = f[1];
        out[2] = cx + f[2] - l * f[0];
        out[3] = cy + f[3] - t * f[1];
    }

    /**
     * 2.23.1: splits one line of the clock into n cells side by side with a fixed gap. The widths follow the weights
     * (the natural aspect of each digit, at least MIN_WEIGHT), so a 1 gets a narrow cell and the line is still filled.
     * out = {x, w} for each cell.
     */
    static void splitRow(float x, float w, float gap, float[] weights, int n, float[] out) {
        float total = 0;
        for (int i = 0; i < n; i++) total += Math.max(MIN_WEIGHT, weights[i]);
        float avail = Math.max(0, w - gap * Math.max(0, n - 1));
        float cx = x;
        for (int i = 0; i < n; i++) {
            float cw = total > 0 ? avail * Math.max(MIN_WEIGHT, weights[i]) / total : 0;
            out[i * 2] = cx;
            out[i * 2 + 1] = cw;
            cx += cw + gap;
        }
    }

    /** The scale ratio of a fit result, always 1 or more. */
    static float squash(float[] f) {
        if (!(f[0] > 0) || !(f[1] > 0)) return 1;
        return f[0] > f[1] ? f[0] / f[1] : f[1] / f[0];
    }

    /**
     * The left half for the clock. out = {x, y, w, h}. The two lines inside it are split by lines().
     */
    static void clockBox(int w, int h, float u, float[] out) {
        float m = MARGIN * u;
        out[0] = m;
        out[1] = m;
        out[2] = Math.max(0, w / 2f - m - GAP * u / 2f);
        out[3] = Math.max(0, h - 2 * m);
    }

    /**
     * Splits the clock box into the hours box and the minutes box. out = {x, y, w, h} for each: 8 numbers.
     * The hours line takes the share of the height given by its digit count, so one digit is not taller than two.
     */
    static void lines(float[] box, float u, float[] out) {
        float gap = 28 * u;
        float each = Math.max(0, (box[3] - gap) / 2f);
        out[0] = box[0]; out[1] = box[1]; out[2] = box[2]; out[3] = each;
        out[4] = box[0]; out[5] = box[1] + each + gap; out[6] = box[2]; out[7] = each;
    }

    /** The hour as text: two digits in 24 hour mode, one or two in 12 hour mode ("9", "12"). */
    static String hourText(int hour24, boolean is24) {
        int h = is24 ? hour24 : (hour24 % 12 == 0 ? 12 : hour24 % 12);
        return is24 && h < 10 ? "0" + h : String.valueOf(h);
    }

    static String minuteText(int minute) { return minute < 10 ? "0" + minute : String.valueOf(minute); }

    /**
     * Card rectangles in the scene's right half, top to bottom. out gets {x, y, w, h} per card (4 numbers each).
     * Cards are as many as fit: when the stack is taller than the screen the extra ones are dropped (the count is returned).
     */
    static int sceneCards(int w, int h, float u, int count, float[] out) {
        float m = MARGIN * u, ch = CARD_H * u, gap = CARD_GAP * u;
        float x = w / 2f + GAP * u / 2f, cw = Math.max(0, w - m - x);
        int fit = (int) Math.max(0, Math.floor((h - 2 * m + gap) / (ch + gap)));
        int n = Math.min(Math.min(count, fit), out.length / 4);
        float total = n * ch + Math.max(0, n - 1) * gap;
        float y = (h - total) / 2f;
        for (int i = 0; i < n; i++) {
            out[i * 4] = x; out[i * 4 + 1] = y + i * (ch + gap); out[i * 4 + 2] = cw; out[i * 4 + 3] = ch;
        }
        return n;
    }

    /** Toast rectangles, top right or bottom right, newest first (at the corner). Same output shape as sceneCards. */
    static int toastCards(int w, int h, float u, boolean bottom, int count, float[] out) {
        float m = TOAST_MARGIN * u, ch = CARD_H * u, gap = CARD_GAP * u, cw = CARD_W_TOAST * u;
        int n = Math.min(count, out.length / 4);
        for (int i = 0; i < n; i++) {
            float y = bottom ? h - m - ch - i * (ch + gap) : m + i * (ch + gap);
            out[i * 4] = w - m - cw; out[i * 4 + 1] = y; out[i * 4 + 2] = cw; out[i * 4 + 3] = ch;
        }
        return n;
    }

    /** The expanded card: a larger panel at the same corner. out = {x, y, w, h}. */
    static void expandedCard(int w, int h, float u, boolean bottom, boolean scene, float[] out) {
        float cw = (scene ? Math.max(0, w / 2f - MARGIN * u - GAP * u / 2f) : 900 * u), ch = 520 * u;
        float x = scene ? w / 2f + GAP * u / 2f : w - TOAST_MARGIN * u - cw;
        float y = scene ? (h - ch) / 2f : (bottom ? h - TOAST_MARGIN * u - ch : TOAST_MARGIN * u);
        out[0] = x; out[1] = y; out[2] = cw; out[3] = ch;
    }
}
