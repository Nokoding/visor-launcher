package com.nokoding.deck;

/** 2.49 music screen: the background blur. Done once per cover on a tiny copy, never per frame. Pure Java. */
final class MusicBlur {
    private MusicBlur() {}

    /** Box blur of an ARGB picture, the given number of passes (three look like a gaussian). The result is opaque. */
    static void blur(int[] px, int w, int h, int radius, int passes) {
        if (w <= 0 || h <= 0 || radius <= 0 || px.length < w * h) return;
        int[] tmp = new int[Math.max(w, h)];
        for (int p = 0; p < passes; p++) {
            for (int y = 0; y < h; y++) line(px, y * w, 1, w, radius, tmp);
            for (int x = 0; x < w; x++) line(px, x, w, h, radius, tmp);
        }
    }

    private static void line(int[] px, int start, int step, int n, int r, int[] tmp) {
        for (int i = 0; i < n; i++) tmp[i] = px[start + i * step];
        int sr = 0, sg = 0, sb = 0, size = 2 * r + 1;
        for (int i = -r; i <= r; i++) {
            int c = tmp[i < 0 ? 0 : (i >= n ? n - 1 : i)];
            sr += (c >> 16) & 255;
            sg += (c >> 8) & 255;
            sb += c & 255;
        }
        for (int i = 0; i < n; i++) {
            px[start + i * step] = 0xFF000000 | ((sr / size) << 16) | ((sg / size) << 8) | (sb / size);
            int out = tmp[i - r < 0 ? 0 : i - r], in = tmp[i + r + 1 >= n ? n - 1 : i + r + 1];
            sr += ((in >> 16) & 255) - ((out >> 16) & 255);
            sg += ((in >> 8) & 255) - ((out >> 8) & 255);
            sb += (in & 255) - (out & 255);
        }
    }
}
