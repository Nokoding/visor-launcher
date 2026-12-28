package com.nokoding.deck;

import java.util.Locale;

/**
 * 2.59 night light: the colour. Pure Java.
 *
 * Night Shift, f.lux and Android's Night Light multiply each colour channel: red stays, green drops some, blue drops a
 * lot, black stays black. mult() gives those three multipliers for a colour temperature. They apply to the encoded
 * (sRGB) values, as Android does.
 *
 * - 2600 to 4100 K: Android's published native coefficients (source.android.com, night light).
 * - 1900 to 2600 K: a curve that leaves the Android one with the same slope and ends at G 0.55, B 0.12.
 * - 4100 to 6500 K: the same kind of curve up to 1, 1, 1.
 *
 * tint() is the last resort for a box that takes no real colour method. An app window can only paint over the picture,
 * it cannot multiply it, so tint() looks for the one see through colour whose result is nearest to the multiply.
 */
final class NightColor {
    private NightColor() {}

    static final int NONE_K = 6500, LOW_K = 1900, PUBLISHED_LOW = 2600, PUBLISHED_HIGH = 4100;
    /** WARMTH: 12 steps from LESS WARM to MORE WARM. */
    static final int WARM_MAX = 4300, WARM_MIN = 1900, WARM_STEP = 200, WARM_STEPS = (WARM_MAX - WARM_MIN) / WARM_STEP;
    static final int WARM_DEFAULT = 2700, BED_DEFAULT = 1900;

    private static final double GA = -0.00000000962353339, GB = 0.000153045476, GC = 0.390782778;
    private static final double BA = -0.0000000189359041, BB = 0.000302412211, BC = -0.198650895;
    private static final double G_LOW = 0.55, B_LOW = 0.12;

    /** Red, green and blue multipliers into out (length 3). */
    static void mult(float kelvin, float[] out) {
        double k = Float.isNaN(kelvin) ? NONE_K : Math.max(LOW_K, Math.min(NONE_K, kelvin));
        out[0] = 1f;
        out[1] = (float) channel(k, GA, GB, GC, G_LOW);
        out[2] = (float) channel(k, BA, BB, BC, B_LOW);
    }

    static float[] mult(float kelvin) {
        float[] o = new float[3];
        mult(kelvin, o);
        return o;
    }

    private static double channel(double k, double a, double b, double c, double atLow) {
        double v;
        if (k < PUBLISHED_LOW) v = join(k, PUBLISHED_LOW, a, b, c, LOW_K, atLow);
        else if (k > PUBLISHED_HIGH) v = join(k, PUBLISHED_HIGH, a, b, c, NONE_K, 1);
        else v = a * k * k + b * k + c;
        return Math.max(0, Math.min(1, v));
    }

    /** A second degree curve with the published value and slope at j, and the value end at e. */
    private static double join(double k, double j, double a, double b, double c, double e, double end) {
        double v = a * j * j + b * j + c, slope = 2 * a * j + b, span = e - j;
        double bend = (end - v - slope * span) / (span * span);
        double d = k - j;
        return v + slope * d + bend * d * d;
    }

    // ------------------------------------------------------------------ warmth steps

    /** Step 0 is LESS WARM (4300 K), step 12 MORE WARM (1900 K). */
    static int kelvinOfStep(int step) {
        int s = Math.max(0, Math.min(WARM_STEPS, step));
        return WARM_MAX - s * WARM_STEP;
    }

    static int stepOfKelvin(int kelvin) {
        int k = Math.max(WARM_MIN, Math.min(WARM_MAX, kelvin));
        return Math.round((WARM_MAX - k) / (float) WARM_STEP);
    }

    static String warmText(int kelvin) {
        int s = stepOfKelvin(kelvin);
        return (s == 0 ? "LESS WARM  " : s == WARM_STEPS ? "MORE WARM  " : "") + kelvinOfStep(s) + "K";
    }

    // ------------------------------------------------------------------ COLOR MATRIX commands

    static final String RESET = "service call SurfaceFlinger 1015 i32 0";

    private static boolean unit(float v) { return v >= 0f && v <= 1f; }   // false for NaN too

    /** The one command that sets a diagonal colour matrix, or null when a value is not between 0 and 1. */
    static String matrix(float r, float g, float b) { return matrix(r, g, b, 1f); }

    /** 2.60: boost makes up for a box whose display chip scales the matrix down and shows a dark picture. */
    static final float[] BOOSTS = {1f, 1.5f, 2f, 3f, 4f, 6f, 8f, 12f, 16f};

    static int boostIndex(int i) { return Math.max(0, Math.min(BOOSTS.length - 1, i)); }

    static String matrix(float r, float g, float b, float boost) {
        if (!unit(r) || !unit(g) || !unit(b) || !(boost >= 1f && boost <= 16f)) return null;
        r *= boost;
        g *= boost;
        b *= boost;
        return String.format(Locale.ROOT, "service call SurfaceFlinger 1015 i32 1 f %.4f f 0 f 0 f 0 f 0 f %.4f f 0 f 0 f 0 f 0 f %.4f f 0 f 0 f 0 f 0 f 1", r, g, b);
    }

    static final int MAX_STEPS = 20;
    static final String PAUSE = "; sleep 0.06; ";

    /** A fade as one shell line: steps matrix calls with short sleeps between. Ends on the target (RESET for 1, 1, 1). */
    static String fade(float[] from, float[] to, int steps) { return fade(from, to, steps, 1f); }

    static String fade(float[] from, float[] to, int steps, float boost) {
        int n = Math.max(1, Math.min(MAX_STEPS, steps));
        StringBuilder b = new StringBuilder();
        for (int i = 1; i <= n; i++) {
            float f = DimFade.ease(i / (float) n);
            String one = i == n ? (none(to) ? RESET : matrix(to[0], to[1], to[2], boost))
                    : matrix(from[0] + (to[0] - from[0]) * f, from[1] + (to[1] - from[1]) * f, from[2] + (to[2] - from[2]) * f, boost);
            if (one == null) return null;
            if (i > 1) b.append(PAUSE);
            b.append(one);
        }
        return b.toString();
    }

    static boolean none(float[] m) { return m[0] >= 0.99995f && m[1] >= 0.99995f && m[2] >= 0.99995f; }

    /**
     * Did SurfaceFlinger take all the calls? service call ends with exit code 0 even when it was refused, so the text is
     * read: one "Result: Parcel(NULL)" (or an all zero word) per call, and no error.
     */
    static boolean accepted(String text, int calls) {
        if (text == null || calls < 1) return false;
        String t = text.toLowerCase(Locale.ROOT);
        if (t.contains("error") || t.contains("not permitted") || t.contains("denied") || t.contains("does not exist")) return false;
        int n = 0;
        for (int i = t.indexOf("result: parcel("); i >= 0; i = t.indexOf("result: parcel(", i + 1)) {
            String rest = t.substring(i + "result: parcel(".length());
            if (!rest.startsWith("null)") && !rest.startsWith("00000000 ")) return false;
            n++;
        }
        return n == calls;
    }

    // ------------------------------------------------------------------ the overlay

    /** A spread of greys and the colours of ordinary video and menus (skin, sky, leaves, red, yellow, dark scenes). */
    private static final float[][] SAMPLES = {
            {0f, 0f, 0f}, {.1f, .1f, .1f}, {.2f, .2f, .2f}, {.3f, .3f, .3f}, {.4f, .4f, .4f}, {.5f, .5f, .5f}, {.6f, .6f, .6f},
            {.7f, .7f, .7f}, {.8f, .8f, .8f}, {.9f, .9f, .9f}, {1f, 1f, 1f}, {.87f, .68f, .55f}, {.63f, .45f, .35f}, {.40f, .26f, .20f},
            {.20f, .45f, .80f}, {.25f, .55f, .20f}, {.75f, .15f, .15f}, {.90f, .85f, .20f}, {.55f, .25f, .65f}, {.08f, .08f, .10f},
            {.15f, .12f, .10f}, {.30f, .30f, .32f}};
    /** How much a wrong tint counts next to wrong brightness, and how much a raised black costs on top. */
    static final double CHROMA = 2, BLACK = 1;
    static final double ALPHA_MAX = 0.5;
    private static final double[] MEAN = new double[3];
    private static final double[][] CROSS = new double[3][3], WEIGHT = new double[3][3];

    static {
        for (float[] s : SAMPLES) for (int i = 0; i < 3; i++) {
            MEAN[i] += s[i] / (double) SAMPLES.length;
            for (int j = 0; j < 3; j++) CROSS[i][j] += s[i] * s[j] / (double) SAMPLES.length;
        }
        double[][] rows = {{.2126, .7152, .0722}, {1, 0, -1}, {0, 1, -1}};
        double[] w = {1, CHROMA, CHROMA};
        for (int r = 0; r < 3; r++) for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) WEIGHT[i][j] += w[r] * rows[r][i] * rows[r][j];
    }

    /** How far a layer (alpha a, premultiplied colour p) is from the multiply m, over the samples, plus the raised black. */
    static double error(double a, double[] p, float[] m) {
        double q = 1 - a, e = BLACK * (p[0] * p[0] + p[1] * p[1] + p[2] * p[2]);
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++)
            e += WEIGHT[i][j] * (p[i] * p[j] + 2 * p[i] * (q - m[j]) * MEAN[j] + (q - m[i]) * (q - m[j]) * CROSS[i][j]);
        return e;
    }

    /**
     * The layer nearest to the multiply m, into out as alpha, premultiplied red, green and blue (0 to 1). For each
     * alpha the colour that fits best is found by solving one channel at a time, and the best alpha wins.
     */
    static void tint(float[] m, float[] out) {
        out[0] = out[1] = out[2] = out[3] = 0f;
        if (none(m)) return;
        double[] p = new double[3];
        double best = error(0, p, m);
        for (int k = 1; k <= 100; k++) {
            double a = ALPHA_MAX * k / 100, q = 1 - a;
            for (int it = 0; it < 24; it++) {
                for (int i = 0; i < 3; i++) {
                    double g = 0;
                    for (int j = 0; j < 3; j++) {
                        g += WEIGHT[i][j] * (q - m[j]) * MEAN[j];
                        if (j != i) g += WEIGHT[i][j] * p[j];
                    }
                    p[i] = Math.max(0, Math.min(a, -g / (WEIGHT[i][i] + BLACK)));
                }
            }
            double e = error(a, p, m);
            if (e < best) {
                best = e;
                out[0] = (float) a;
                out[1] = (float) p[0];
                out[2] = (float) p[1];
                out[3] = (float) p[2];
            }
        }
    }

    /** The ARGB of a layer given as alpha and premultiplied colour. */
    static int argb(float[] t) {
        int a = Math.round(Math.max(0f, Math.min(1f, t[0])) * 255f);
        if (a == 0) return 0;
        int c = a << 24;
        for (int i = 1; i < 4; i++) c |= Math.max(0, Math.min(255, Math.round(t[i] / t[0] * 255f))) << (8 * (3 - i));
        return c;
    }
}
