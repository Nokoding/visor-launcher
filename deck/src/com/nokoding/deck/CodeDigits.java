package com.nokoding.deck;

import java.util.ArrayList;

/**
 * 2.46: the four digits of the AirPlay code draw themselves as neon strokes, each digit with its own motion.
 * Paths and timing only, no Android imports, so the tests and the desktop picture check use the same numbers.
 *
 * A digit lives in a box W wide and H tall. It is a few strokes; each draws during its own part of the digit's
 * time, may slide or spin into place while it does, and ends exactly on the finished shape. A comet stroke is a
 * lead-in light that runs and is gone, and is no part of the finished digit.
 */
final class CodeDigits {
    static final float W = 100f, H = 160f;
    static final long STAGGER_MS = 120, DRAW_MS = 620, LEAVE_MS = 320, PULSE_MS = 700;
    /** When the last of four digits is finished. */
    static final long DONE_MS = 3 * STAGGER_MS + DRAW_MS;
    /** How long anything moves. After this a frame looks like the one before. */
    static final long STILL_MS = DONE_MS + PULSE_MS;
    /** The most points one stroke has, so a caller can keep one buffer. */
    static final int MAX_POINTS = 200;

    /** The neon look, drawn in this order: line width in box units and how solid. The last layer is the white heart. */
    static final float[] LAYER_WIDTH = {18f, 11f, 5.5f, 1.8f};
    static final int[] LAYER_ALPHA = {34, 70, 255, 190};
    static final float SPARK_R = 5f;

    private static final int PLAIN = 0, SLIDE = 1, TILT = 2, FLIP = 3, COMET = 4;

    static final class Stroke {
        final float[] pts, len;
        final float t0, t1;
        final int motion;
        final float mx, my;

        private Stroke(Pen p, float t0, float t1, int motion, float mx, float my) {
            pts = new float[p.xy.size()];
            for (int i = 0; i < pts.length; i++) pts[i] = p.xy.get(i);
            len = new float[pts.length / 2];
            for (int i = 1; i < len.length; i++) {
                len[i] = len[i - 1] + (float) Math.hypot(pts[i * 2] - pts[i * 2 - 2], pts[i * 2 + 1] - pts[i * 2 - 1]);
            }
            this.t0 = t0;
            this.t1 = t1;
            this.motion = motion;
            this.mx = mx;
            this.my = my;
        }

        boolean comet() {
            return motion == COMET;
        }
    }

    /** Builds one stroke out of lines, arcs and curves. Angles are in degrees, 0 to the right, 90 downwards. */
    private static final class Pen {
        final ArrayList<Float> xy = new ArrayList<>();

        Pen at(float x, float y) {
            xy.add(x);
            xy.add(y);
            return this;
        }

        private float x() {
            return xy.get(xy.size() - 2);
        }

        private float y() {
            return xy.get(xy.size() - 1);
        }

        Pen line(float x, float y) {
            float x0 = x(), y0 = y();
            for (int i = 1; i <= 8; i++) at(x0 + (x - x0) * i / 8f, y0 + (y - y0) * i / 8f);
            return this;
        }

        Pen curve(float ax, float ay, float bx, float by, float x, float y) {
            float x0 = x(), y0 = y();
            for (int i = 1; i <= 24; i++) {
                float t = i / 24f, s = 1 - t;
                at(s * s * s * x0 + 3 * s * s * t * ax + 3 * s * t * t * bx + t * t * t * x,
                        s * s * s * y0 + 3 * s * s * t * ay + 3 * s * t * t * by + t * t * t * y);
            }
            return this;
        }

        Pen arc(float cx, float cy, float rx, float ry, float from, float to) {
            int n = Math.max(12, (int) (Math.abs(to - from) / 6));
            for (int i = xy.isEmpty() ? 0 : 1; i <= n; i++) {
                double a = Math.toRadians(from + (to - from) * i / n);
                at(cx + rx * (float) Math.cos(a), cy + ry * (float) Math.sin(a));
            }
            return this;
        }
    }

    private static Stroke plain(Pen p, float t0, float t1) {
        return new Stroke(p, t0, t1, PLAIN, 0, 0);
    }

    /** Starts (dx, dy) away from its place and arrives as it finishes drawing. */
    private static Stroke slide(Pen p, float t0, float t1, float dx, float dy) {
        return new Stroke(p, t0, t1, SLIDE, dx, dy);
    }

    private static final Stroke[][] DIGITS = build();

    private static Stroke[][] build() {
        Stroke[][] d = new Stroke[10][];
        // 0: an orbit seen edge on that turns to face the room while the light goes round it once
        d[0] = new Stroke[] {new Stroke(new Pen().arc(50, 80, 38, 70, -90, 270), 0, 1, TILT, 50, 80)};
        // 1: up at 45 degrees, straight down, then it splits left and right into its base
        d[1] = new Stroke[] {
                plain(new Pen().at(18, 46).line(54, 10), 0, 0.28f),
                plain(new Pen().at(54, 10).line(54, 150), 0.28f, 0.70f),
                plain(new Pen().at(54, 150).line(20, 150), 0.70f, 1),
                plain(new Pen().at(54, 150).line(88, 150), 0.70f, 1),
        };
        // 2: the hood drops in and sweeps down, then the floor shoots out to the right
        d[2] = new Stroke[] {
                slide(new Pen().arc(50, 46, 36, 36, 180, 380).curve(78, 88, 38, 112, 12, 150), 0, 0.72f, 0, -10),
                plain(new Pen().at(12, 150).line(90, 150), 0.72f, 1),
        };
        // 3: two beats, each bowl thrown in from the left
        d[3] = new Stroke[] {
                slide(new Pen().at(16, 28).curve(34, 2, 86, 4, 86, 42).curve(86, 66, 66, 78, 40, 78), 0, 0.55f, -14, 0),
                slide(new Pen().at(40, 78).curve(70, 78, 90, 92, 90, 114).curve(90, 156, 34, 166, 12, 134), 0.40f, 1, -12, 0),
        };
        // 4: three bars come from three sides and lock together
        d[4] = new Stroke[] {
                slide(new Pen().at(64, 10).line(10, 108), 0, 0.62f, 24, 26),
                slide(new Pen().at(10, 108).line(90, 108), 0.18f, 0.80f, 0, 40),
                slide(new Pen().at(64, 10).line(64, 150), 0.36f, 1, 30, 0),
        };
        // 5: the top shoots left, drops, and the belly swings round
        d[5] = new Stroke[] {
                slide(new Pen().at(86, 10).line(22, 10), 0, 0.26f, 10, 0),
                plain(new Pen().at(22, 10).line(18, 76), 0.26f, 0.44f),
                plain(new Pen().at(18, 76).curve(40, 60, 90, 62, 90, 108).curve(90, 158, 34, 164, 12, 134), 0.44f, 1),
        };
        // 6: a light swirls in from outside, then the tail comes down and closes its loop
        d[6] = new Stroke[] {
                new Stroke(swirl(50, 82, 47, 76, 76, 16), 0, 0.46f, COMET, 0, 0),
                plain(new Pen().at(76, 16).curve(40, 24, 13, 64, 13, 112).arc(51, 112, 38, 38, 180, -180), 0.30f, 1),
        };
        // 7: slides across, then cuts down
        d[7] = new Stroke[] {
                slide(new Pen().at(12, 12).line(90, 12), 0, 0.55f, -12, 0),
                plain(new Pen().at(90, 12).line(38, 150), 0.58f, 1),
        };
        // 8: one figure eight without lifting the pen
        d[8] = new Stroke[] {plain(new Pen().arc(50, 43, 31, 33, 90, 450).arc(50, 113, 38, 37, -90, -450), 0, 1)};
        // 9: the loop spins like a coin as it draws, then the tail falls away
        d[9] = new Stroke[] {
                new Stroke(new Pen().arc(48, 52, 36, 42, 0, -360), 0, 0.66f, FLIP, 48, 52),
                plain(new Pen().at(84, 52).curve(84, 108, 66, 148, 22, 150), 0.66f, 1),
        };
        return d;
    }

    /** One and a half turns that close in from the edge of the box on the point the digit starts at. */
    private static Pen swirl(float cx, float cy, float rx, float ry, float toX, float toY) {
        double end = Math.atan2((toY - cy) / ry, (toX - cx) / rx);
        double last = Math.hypot((toX - cx) / rx, (toY - cy) / ry);
        Pen p = new Pen();
        int n = 90;
        for (int i = 0; i <= n; i++) {
            double k = i / (double) n;
            double a = end - (1 - k) * Math.PI * 3;
            double r = 1.0 + (last - 1.0) * k * k;
            p.at((float) (cx + rx * r * Math.cos(a)), (float) (cy + ry * r * Math.sin(a)));
        }
        return p;
    }

    static int strokes(int digit) {
        return DIGITS[digit].length;
    }

    static Stroke stroke(int digit, int n) {
        return DIGITS[digit][n];
    }

    static float clamp01(float v) {
        return v < 0 ? 0 : (v > 1 ? 1 : v);
    }

    private static float smooth(float t) {
        return t * t * (3 - 2 * t);
    }

    private static float easeOut(float t) {
        float s = 1 - t;
        return 1 - s * s * s;
    }

    /** How much of digit number index (0 to 3) is drawn, sinceMs after the code appeared. */
    static float progress(int index, long sinceMs, boolean reduce) {
        if (reduce) return 1;
        return clamp01((sinceMs - index * STAGGER_MS) / (float) DRAW_MS);
    }

    /** The strokes run backwards while the code leaves: from the digit's progress down to nothing. */
    static float leaving(float progress, long sinceLeaveMs, boolean reduce) {
        if (reduce) return progress;
        return Math.min(progress, clamp01(1 - sinceLeaveMs / (float) LEAVE_MS));
    }

    /** One soft pulse of the glow once all four are drawn, 0 to 1 and back. */
    static float pulse(long sinceMs, boolean reduce) {
        if (reduce || sinceMs <= DONE_MS || sinceMs >= STILL_MS) return 0;
        return (float) Math.sin(Math.PI * (sinceMs - DONE_MS) / PULSE_MS);
    }

    /**
     * Writes the visible part of one stroke into out as x, y pairs in the digit's box.
     *
     * @param p how much of the whole digit is drawn, 0 to 1
     * @return the number of points, 0 when nothing of this stroke shows
     */
    static int sample(int digit, int n, float p, float[] out) {
        Stroke s = DIGITS[digit][n];
        float q = clamp01((p - s.t0) / (s.t1 - s.t0));
        if (q <= 0) return 0;
        float total = s.len[s.len.length - 1];
        float to = total * smooth(q), from = 0;
        if (s.motion == COMET) {
            // a short light: its head runs the path once, its tail follows and catches up
            float head = smooth(Math.min(1, q * 1.35f));
            to = total * head;
            from = total * clamp01(q * 1.35f - 0.35f);
            if (to - from < 0.5f) return 0;
        }
        int count = 0;
        for (int i = 0; i < s.len.length && count < MAX_POINTS; i++) {
            float x = s.pts[i * 2], y = s.pts[i * 2 + 1];
            if (s.len[i] < from) continue;
            if (count == 0 && from > 0 && i > 0) {
                float f = (from - s.len[i - 1]) / (s.len[i] - s.len[i - 1]);
                out[0] = s.pts[i * 2 - 2] + (x - s.pts[i * 2 - 2]) * f;
                out[1] = s.pts[i * 2 - 1] + (y - s.pts[i * 2 - 1]) * f;
                count++;
            }
            if (s.len[i] > to) {
                if (i == 0) break;
                float f = (to - s.len[i - 1]) / (s.len[i] - s.len[i - 1]);
                out[count * 2] = s.pts[i * 2 - 2] + (x - s.pts[i * 2 - 2]) * f;
                out[count * 2 + 1] = s.pts[i * 2 - 1] + (y - s.pts[i * 2 - 1]) * f;
                count++;
                break;
            }
            out[count * 2] = x;
            out[count * 2 + 1] = y;
            count++;
        }
        float left = 1 - easeOut(q);
        for (int i = 0; i < count; i++) {
            float x = out[i * 2], y = out[i * 2 + 1];
            if (s.motion == SLIDE) {
                x += s.mx * left;
                y += s.my * left;
            } else if (s.motion == TILT) {
                y = s.my + (y - s.my) * (1 - 0.8f * left);
            } else if (s.motion == FLIP) {
                x = s.mx + (x - s.mx) * (float) Math.cos(left * Math.PI * 2);
            }
            out[i * 2] = x < 0 ? 0 : (x > W ? W : x);
            out[i * 2 + 1] = y < 0 ? 0 : (y > H ? H : y);
        }
        return count;
    }

    /** True while the pen of this stroke is moving, so the caller can put a spark on its last point. */
    static boolean writing(int digit, int n, float p) {
        Stroke s = DIGITS[digit][n];
        return p > s.t0 && p < s.t1;
    }

    private CodeDigits() {
    }
}
