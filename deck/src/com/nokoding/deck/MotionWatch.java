package com.nokoding.deck;

/**
 * 2.48 UNDIM ON MOVEMENT: did something on the screen move? It takes two small brightness grids (32 x 18, values 0 to
 * 255) and a mask of cells to leave out, and answers moving or still. Pure Java.
 *
 * - An even change of brightness (the dim layer, a fade, the night tint) is cancelled: the darker grid is fitted as
 *   gain x brighter + offset, and only what does not fit counts.
 * - A frame that reads as all black (protected video, a refused capture) is never movement.
 * - At least MIN_CELLS (about 2 percent) must change. A small spot (up to SPOT_CELLS) that keeps changing in the same
 *   place, like a spinner or a big clock, stops counting. A large change always counts.
 *
 * One instance holds the last grid and the memory of restless cells. Nothing is allocated after it is built.
 */
final class MotionWatch {
    static final int W = 32, H = 18, N = W * H;
    static final int MIN_CELLS = 12, SPOT_CELLS = 35;
    /** A cell differs when it is this far off at full brightness. Scaled down with the dim, never under MIN_STEP. */
    static final int STEP = 10, MIN_STEP = 3;
    static final int BLACK = 3;
    private static final int HOT_MAX = 8, RESTLESS = 4;

    private final int[] last = new int[N];
    private final byte[] hot = new byte[N];
    private final boolean[] diff = new boolean[N];
    private final double[] fit = new double[2];
    private float lastVisible = 1f;
    private boolean have;

    /** Forgets the last picture and the restless cells. */
    void reset() {
        have = false;
        java.util.Arrays.fill(last, 0);
        java.util.Arrays.fill(hot, (byte) 0);
    }

    /** No new frame since the last look: the same as a still picture. */
    void quiet() {
        for (int i = 0; i < N; i++) if (hot[i] > 0) hot[i]--;
    }

    /**
     * The next picture.
     * @param visible how much of the picture the dim layer lets through, 0 to 1 (1 when nothing dims it)
     * @return true when something moved since the picture before
     */
    boolean look(int[] cur, float visible, boolean[] mask) {
        if (black(cur, mask)) return false;   // the picture before is kept, so coming back is not movement either
        boolean r = have && moving(last, cur, mask, Math.min(visible, lastVisible));
        System.arraycopy(cur, 0, last, 0, N);
        lastVisible = visible;
        have = true;
        return r;
    }

    /** Two grids and a mask (true = leave this cell out, null = no mask). visible is that of the darker one. */
    boolean moving(int[] a, int[] b, boolean[] mask, float visible) {
        if (black(b, mask)) return false;
        int changed = compare(a, b, mask, step(visible));
        int counted = 0;
        for (int i = 0; i < N; i++) {
            if (diff[i]) {
                if (hot[i] < RESTLESS) counted++;
                hot[i] = (byte) Math.min(HOT_MAX, hot[i] + 2);
            } else if (hot[i] > 0) {
                hot[i]--;
            }
        }
        return changed > SPOT_CELLS || counted >= MIN_CELLS;
    }

    static int step(float visible) {
        return Math.max(MIN_STEP, Math.round(STEP * Math.max(0f, Math.min(1f, visible))));
    }

    private static boolean black(int[] g, boolean[] mask) {
        for (int i = 0; i < N; i++) if (g[i] > BLACK && (mask == null || !mask[i])) return false;
        return true;
    }

    /** Fills diff and returns how many cells differ after the best even change has been taken out. */
    private int compare(int[] a, int[] b, boolean[] mask, int step) {
        long sa = 0, sb = 0;
        for (int i = 0; i < N; i++) if (mask == null || !mask[i]) { sa += a[i]; sb += b[i]; }
        int[] x = sa >= sb ? a : b, y = sa >= sb ? b : a;   // from the brighter to the darker
        // first guess: no even change at all
        double bestK = 1, bestC = 0;
        int best = inliers(x, y, mask, 1, 0, step);
        // second guess: a fit over everything, then over what agrees with it
        double k = 1, c = 0;
        double tol = Double.MAX_VALUE;
        for (int pass = 0; pass < 6; pass++) {
            if (!lsq(x, y, mask, k, c, tol)) break;
            k = fit[0];
            c = fit[1];
            tol = pass == 0 ? step * 4 : (pass == 1 ? step * 2 : step);
            if (k < 0.04 || k > 1.25 || c < -12 || c > 100) continue;   // not something a fade or a layer does
            int in = inliers(x, y, mask, k, c, step);
            if (in > best) { best = in; bestK = k; bestC = c; }
        }
        int changed = 0;
        for (int i = 0; i < N; i++) {
            diff[i] = (mask == null || !mask[i]) && Math.abs(y[i] - (bestK * x[i] + bestC)) > step;
            if (diff[i]) changed++;
        }
        return changed;
    }

    private static int inliers(int[] x, int[] y, boolean[] mask, double k, double c, int step) {
        int n = 0;
        for (int i = 0; i < N; i++) if ((mask == null || !mask[i]) && Math.abs(y[i] - (k * x[i] + c)) <= step) n++;
        return n;
    }

    /** Least squares over the cells within tol of the last line. The result goes into fit. */
    private boolean lsq(int[] x, int[] y, boolean[] mask, double k, double c, double tol) {
        double n = 0, sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (int i = 0; i < N; i++) {
            if (mask != null && mask[i] || tol != Double.MAX_VALUE && Math.abs(y[i] - (k * x[i] + c)) > tol) continue;
            n++;
            sx += x[i];
            sy += y[i];
            sxx += (double) x[i] * x[i];
            sxy += (double) x[i] * y[i];
        }
        if (n < MIN_CELLS) return false;
        double var = sxx - sx * sx / n;
        if (var / n < 4) {   // a flat picture: only a gain makes sense
            fit[0] = sx > 0 ? sy / sx : 1;
            fit[1] = 0;
        } else {
            fit[0] = (sxy - sx * sy / n) / var;
            fit[1] = (sy - fit[0] * sx) / n;
        }
        return true;
    }

    /** Averages a picture of ARGB (or ABGR) pixels down to the grid. Green counts most, so red and blue may swap. */
    static void grid(int[] pixels, int w, int h, int[] out) {
        for (int gy = 0; gy < H; gy++) {
            int y0 = gy * h / H, y1 = Math.max(y0 + 1, (gy + 1) * h / H);
            for (int gx = 0; gx < W; gx++) {
                int x0 = gx * w / W, x1 = Math.max(x0 + 1, (gx + 1) * w / W);
                int sum = 0, n = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int p = pixels[y * w + x];
                        sum += (((p >> 16) & 255) + 2 * ((p >> 8) & 255) + (p & 255)) >> 2;
                        n++;
                    }
                }
                out[gy * W + gx] = sum / n;
            }
        }
    }
}
