package com.nokoding.deck;

/**
 * 2.49 music screen: every size, colour rule, speed and blur number of the look, so it can be tuned in one place.
 * Sizes are in 1920 by 1080 design pixels, times in milliseconds. Pure Java.
 */
final class MusicLook {
    private MusicLook() {}

    static final int NEON = 0, GLASS = 1;
    static final String[] STYLE_NAMES = {"NEON", "GLASS"};
    static final int BARS_REAL = 0, BARS_CALM = 1, BARS_OFF = 2;
    static final String[] BARS_NAMES = {"REAL", "CALM", "OFF"};

    static int clampStyle(int s) { return s == GLASS ? GLASS : NEON; }
    static int clampBars(int b) { return b < 0 || b > BARS_OFF ? BARS_REAL : b; }

    // ------------------------------------------------------------------ background

    /** The tiny copy that is blurred, and the blur itself. */
    static final int BLUR_W = 96, BLUR_RADIUS = 7, BLUR_PASSES = 3;
    /** The blurred picture is drawn this much larger than the screen, and drifts inside the spare. */
    static final float BG_ZOOM = 1.16f;
    static final float DRIFT_X = 110f, DRIFT_Y = 60f;
    static final double DRIFT_PERIOD_X_S = 71, DRIFT_PERIOD_Y_S = 53;
    /** Never brighter than this after darkening (0 to 1 luminance), however bright the cover or low the SCREENSAVER DIM. */
    static final float BG_MAX_LUMA = 0.17f;
    static final float BG_MIN_SHADE = 0.30f, BG_MAX_SHADE = 0.92f;
    /** The extra darkening towards the bottom, under the bars. */
    static final float BG_FOOT = 0.45f;

    /** The alpha of the black over the blurred cover: SCREENSAVER DIM, and more when the cover is bright. */
    static float shade(int dimPct, float coverLuma) {
        float s = dimPct / 100f * 0.82f;
        if (coverLuma > 0.001f) s = Math.max(s, 1f - BG_MAX_LUMA / coverLuma);
        return Math.max(BG_MIN_SHADE, Math.min(BG_MAX_SHADE, s));
    }

    // ------------------------------------------------------------------ the layout

    static final float COVER_X = 170, COVER_Y = 196, COVER = 560;
    static final float TEXT_X = 830, TEXT_R = 1750;
    static final float TITLE_Y = 420, TITLE = 92;
    static final float ARTIST_Y = 500, ARTIST = 54;
    static final float ALBUM_Y = 564, ALBUM = 38;
    static final float STATE_Y = 300, STATE = 28;
    static final float LINE_Y = 682, LINE_H = 4, TIME_Y = 736, TIME = 30;
    static final float BADGE_Y = 108, BADGE_ICON = 38, BADGE = 30;
    static final float CLOCK_Y = 114, CLOCK = 46;
    static final float HINT_Y = 846, HINT = 24;
    static final float BARS_L = 170, BARS_R = 1750, BARS_BASE = 1000, BARS_H = 126;
    static final int BARS_NEON = 72, BARS_GLASS = 52;
    static final float BAR_FILL = 0.52f;

    /** NEON: the corner brackets around the cover. */
    static final float BRACKET_GAP = 20, BRACKET_LEN = 64, BRACKET_W = 4;

    /** GLASS: the frosted card. */
    static final float CARD_L = 104, CARD_T = 150, CARD_R = 1816, CARD_B = 904, CARD_ROUND = 44, COVER_ROUND = 26;
    static final float CARD_TINT = 0.09f, CARD_EDGE = 0.22f, CARD_SHADE_LESS = 0.12f;
    static final float GLASS_BARS_BASE = 870, GLASS_BARS_H = 62, GLASS_LINE_Y = 652, GLASS_TIME_Y = 704, GLASS_HINT_Y = 956;
    static final float GLASS_BADGE_Y = 100, GLASS_CLOCK_Y = 104;

    // ------------------------------------------------------------------ motion

    static final long FRAME_MS = 33;
    static final long OPEN_MS = 700, CLOSE_MS = 450, CHANGE_MS = 800, REDUCE_MS = 180, STATE_MS = 300, SHIFT_MS = 2000;
    /** The share of CHANGE_MS in which the old words leave, and when the new ones start. */
    static final float OUT_SHARE = 0.45f, IN_FROM = 0.40f;
    static final float CHANGE_SLIDE = 34;
    static final long HINT_MS = 3000, HINT_FADE_MS = 250;
    /** Burn in: the whole layout moves this far at most, to a new place every minute (BurnIn). */
    static final float SHIFT_X = 46, SHIFT_Y = 30;
    /** A long title: it waits, scrolls, and comes round again. */
    static final long SCROLL_WAIT_MS = 2600;
    static final float SCROLL_PX_S = 70, SCROLL_GAP = 140, SCROLL_FADE = 40;
    /** The NEON glitch: one short slice of the cover, rarely. */
    static final long GLITCH_EVERY_MS = 11000, GLITCH_SPREAD_MS = 7000, GLITCH_MS = 170;
    static final float GLITCH_SHIFT = 22, GLITCH_SLICE = 34;

    static final float CALM_HEIGHT = 0.72f;
    static final double FFT_TOP_SHARE = 0.55, FFT_FULL = 90;
    static final float BAR_RISE_PER_S = 22f, BAR_FALL_PER_S = 1.8f;

    /** How far a text wider than its box has scrolled, t ms after it appeared. loop = text width + SCROLL_GAP. */
    static float scroll(long t, float loop, float pxPerMs) {
        if (loop <= 0 || pxPerMs <= 0 || t <= 0) return 0;
        long run = (long) Math.ceil(loop / pxPerMs);
        long in = t % (SCROLL_WAIT_MS + run);
        return in <= SCROLL_WAIT_MS ? 0 : Math.min(loop, (in - SCROLL_WAIT_MS) * pxPerMs);
    }

    /** When the n-th glitch starts, ms after the screen opened. Uneven on purpose, and the same every time. */
    static long glitchAt(int n) {
        long r = (n * 2654435761L) & 0xFFFF;
        return (n + 1) * GLITCH_EVERY_MS + r % GLITCH_SPREAD_MS;
    }

    // ------------------------------------------------------------------ colours

    /** Below this luminance an accent is made lighter until it reads on the dark background. */
    static final float ACCENT_MIN_LUMA = 0.26f;
    /** A cover with less colour than this share of strongly coloured pixels gets the theme's accents. */
    static final float COLOUR_MIN_SHARE = 0.025f;

    static float luma(int c) {
        return (0.2126f * lin((c >> 16) & 255) + 0.7152f * lin((c >> 8) & 255) + 0.0722f * lin(c & 255));
    }

    private static float lin(int v) {
        float f = v / 255f;
        return f <= 0.04045f ? f / 12.92f : (float) Math.pow((f + 0.055f) / 1.055f, 2.4);
    }

    /** The mean luminance of a picture as it is seen (plain channel mean, the space the black layer blends in). */
    static float shownLuma(int[] px) {
        if (px == null || px.length == 0) return 0;
        double s = 0;
        for (int c : px) s += 0.2126 * ((c >> 16) & 255) + 0.7152 * ((c >> 8) & 255) + 0.0722 * (c & 255);
        return (float) (s / px.length / 255.0);
    }

    /** Lifts an accent until it reads on a dark background. */
    static int readable(int c) {
        int out = c | 0xFF000000;
        if (luma(out) < ACCENT_MIN_LUMA) {
            // brighter first, which keeps the colour, and only then towards white
            int r = (out >> 16) & 255, g = (out >> 8) & 255, b = out & 255, max = Math.max(r, Math.max(g, b));
            if (max > 24) out = 0xFF000000 | (r * 255 / max << 16) | (g * 255 / max << 8) | (b * 255 / max);
        }
        for (int i = 0; i < 16 && luma(out) < ACCENT_MIN_LUMA; i++) {
            int r = (out >> 16) & 255, g = (out >> 8) & 255, b = out & 255;
            r += (255 - r + 7) / 8;
            g += (255 - g + 7) / 8;
            b += (255 - b + 7) / 8;
            out = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        return out;
    }

    /**
     * The two accents of a cover: its strongest colour, and a second one clearly apart from it. A grey, black or
     * white cover has none, so the theme's accents are used. out[0] and out[1] are always readable.
     */
    static void accents(int[] px, int themeA, int themeB, int[] out) {
        double[] weight = new double[24], r = new double[24], g = new double[24], b = new double[24];
        int coloured = 0;
        for (int c : px) {
            int cr = (c >> 16) & 255, cg = (c >> 8) & 255, cb = c & 255;
            int max = Math.max(cr, Math.max(cg, cb)), min = Math.min(cr, Math.min(cg, cb)), d = max - min;
            if (max < 60 || d * 100 < max * 30) continue;
            coloured++;
            double h = max == cr ? (cg - cb) / (double) d : max == cg ? 2 + (cb - cr) / (double) d : 4 + (cr - cg) / (double) d;
            int k = (int) Math.floor((h < 0 ? h + 6 : h) * 4) % 24;
            double w = (d / (double) max) * (d / 255.0 + 0.2);
            weight[k] += w;
            r[k] += cr * w;
            g[k] += cg * w;
            b[k] += cb * w;
        }
        int a = -1;
        for (int k = 0; k < 24; k++) if (weight[k] > 0 && (a < 0 || around(weight, k) > around(weight, a))) a = k;
        if (a < 0 || coloured < px.length * COLOUR_MIN_SHARE) {
            out[0] = readable(themeA);
            out[1] = readable(themeB);
            return;
        }
        out[0] = readable(mean(weight, r, g, b, a));
        int second = -1;
        for (int k = 0; k < 24; k++) {
            int apart = Math.min(Math.abs(k - a), 24 - Math.abs(k - a));
            if (apart >= 4 && weight[k] > weight[a] * 0.12 && (second < 0 || around(weight, k) > around(weight, second))) second = k;
        }
        if (second >= 0) {
            out[1] = readable(mean(weight, r, g, b, second));
        } else {
            // one colour: a lighter tint of it, so the bars still have a little range
            int c = out[0];
            int cr = (c >> 16) & 255, cg = (c >> 8) & 255, cb = c & 255;
            out[1] = 0xFF000000 | ((cr + (255 - cr) / 2) << 16) | ((cg + (255 - cg) / 2) << 8) | (cb + (255 - cb) / 2);
        }
    }

    private static double around(double[] w, int k) {
        return w[k] + 0.6 * (w[(k + 1) % 24] + w[(k + 23) % 24]);
    }

    private static int mean(double[] w, double[] r, double[] g, double[] b, int k) {
        return 0xFF000000 | ((int) (r[k] / w[k]) << 16) | ((int) (g[k] / w[k]) << 8) | (int) (b[k] / w[k]);
    }
}
