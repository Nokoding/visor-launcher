package com.nokoding.deck;

import java.util.List;

/**
 * 2.28 ADB LAB, OVERLAY KEYPAD: how the pad looks and where it sits. Pure Java, no Android types.
 *
 * 2.27 drew a big solid pad at the right edge, which is where the Settings dialog shows the pairing port and the
 * code. 2.28 makes it small and see through, and puts it in a screen corner. The user can move it between the four
 * corners. If AUTO READ saw where the port and code texts are, the pad picks the corner that covers them least.
 *
 * Sizes are in 1920x1080 design pixels (the view scales them with Ui.px). Rects are int arrays {left, top, right,
 * bottom} in real screen pixels, the same space as the node bounds the accessibility service gives.
 */
final class AdbKeypadLook {
    private AdbKeypadLook() {}

    // ------------------------------------------------------------------ see through

    /** The panel and the keys are drawn at 55 to 65 percent. The text is never faded. */
    static final float PANEL_ALPHA = 0.60f, KEY_ALPHA = 0.58f, FIELD_ALPHA = 0.60f;
    /** The focused key is clearly brighter than the others. */
    static final float FOCUS_KEY_ALPHA = 0.88f;
    static final float EDGE_ALPHA = 0.80f, EDGE_DIM_ALPHA = 0.55f;
    static final float TEXT_ALPHA = 1f;

    // ------------------------------------------------------------------ size, design pixels

    /** Smaller than 2.27 (520 by 800). The port and code stay large. */
    static final int WIDTH = 400, HEIGHT = 590;
    /** Gap to the screen edge, design pixels. */
    static final int MARGIN = 28;

    // ------------------------------------------------------------------ corners

    static final int BOTTOM_LEFT = 0, BOTTOM_RIGHT = 1, TOP_RIGHT = 2, TOP_LEFT = 3, CORNERS = 4;
    static final String[] NAMES = {"BOTTOM LEFT", "BOTTOM RIGHT", "TOP RIGHT", "TOP LEFT"};
    /**
     * The first corner. TV Settings puts its dialogs on the right half, so the left side is the one most likely to
     * be free. Unverified on the box.
     */
    static final int DEFAULT_CORNER = BOTTOM_LEFT;

    static int norm(int corner) { return ((corner % CORNERS) + CORNERS) % CORNERS; }

    /** The next corner in the cycle: bottom left, bottom right, top right, top left, and round again. */
    static int next(int corner) { return norm(corner + 1); }

    static int previous(int corner) { return norm(corner - 1); }

    static String name(int corner) { return NAMES[norm(corner)]; }

    /** Left and top of the pad in screen pixels for a corner. */
    static int[] place(int corner, int screenW, int screenH, int w, int h, int margin) {
        int c = norm(corner);
        boolean right = c == BOTTOM_RIGHT || c == TOP_RIGHT;
        boolean bottom = c == BOTTOM_LEFT || c == BOTTOM_RIGHT;
        int x = right ? screenW - w - margin : margin;
        int y = bottom ? screenH - h - margin : margin;
        return new int[]{Math.max(0, x), Math.max(0, y)};
    }

    /** The pad's rect {l, t, r, b} for a corner. */
    static int[] rect(int corner, int screenW, int screenH, int w, int h, int margin) {
        int[] p = place(corner, screenW, screenH, w, h, margin);
        return new int[]{p[0], p[1], p[0] + w, p[1] + h};
    }

    // ------------------------------------------------------------------ smart placement

    /** The area two rects share, 0 when they do not touch. Bad rects (null, short, empty) count as 0. */
    static long overlap(int[] a, int[] b) {
        if (a == null || b == null || a.length < 4 || b.length < 4) return 0;
        long w = (long) Math.min(a[2], b[2]) - Math.max(a[0], b[0]);
        long h = (long) Math.min(a[3], b[3]) - Math.max(a[1], b[1]);
        return w > 0 && h > 0 ? w * h : 0;
    }

    /** How much of the texts to keep clear a corner would cover. */
    static long cost(int corner, int screenW, int screenH, int w, int h, int margin, List<int[]> avoid) {
        if (avoid == null) return 0;
        int[] r = rect(corner, screenW, screenH, w, h, margin);
        long sum = 0;
        for (int[] a : avoid) sum += overlap(r, a);
        return sum;
    }

    /**
     * The corner that covers the texts to keep clear the least. On a tie the preferred corner wins, then the
     * cycle order after it. Nothing to avoid gives the preferred corner. A corner is only left for a strictly better
     * one, so the pad does not jump about.
     */
    static int best(int screenW, int screenH, int w, int h, int margin, List<int[]> avoid, int preferred) {
        int pref = norm(preferred);
        int best = pref;
        long bestCost = cost(pref, screenW, screenH, w, h, margin, avoid);
        int c = pref;
        for (int i = 1; i < CORNERS; i++) {
            c = next(c);
            long k = cost(c, screenW, screenH, w, h, margin, avoid);
            if (k < bestCost) { best = c; bestCost = k; }
        }
        return best;
    }

    /**
     * True for a text whose place on screen the pad should keep clear: a six digit code, an address with a port, a
     * port label or a code label. Same shapes AdbDialogParse reads, so a text it needs is a text the pad avoids.
     */
    static boolean wanted(String text) {
        if (text == null) return false;
        String t = AdbDialogParse.normalize(text);
        if (t.isEmpty() || t.length() > 80) return false;
        if (t.matches("^\\d{3}[ -]?\\d{3}$")) return true;
        if (t.matches(".*(?<![\\d.])(?:\\d{1,3}\\.){3}\\d{1,3}:\\d{1,5}(?!\\d).*")) return true;
        String l = t.toLowerCase(java.util.Locale.ROOT);
        return l.contains("pairing code") || l.contains("ip address") || l.matches(".*\\bport\\b.*") || l.contains("pair code");
    }
}
