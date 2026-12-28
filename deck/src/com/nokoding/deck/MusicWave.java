package com.nokoding.deck;

/** 2.49 music screen: the heights of the bars, 0 to 1. Pure Java, no allocation per frame. */
final class MusicWave {
    private MusicWave() {}

    /** CALM: a slow made up motion. t in seconds. Two waves and a gentle arch, so the middle stands a little higher. */
    static void calm(float[] out, int n, double t) {
        for (int i = 0; i < n; i++) {
            double x = n <= 1 ? 0.5 : i / (double) (n - 1);
            double arch = 0.55 + 0.45 * Math.sin(Math.PI * x);
            double w = 0.5 + 0.28 * Math.sin(t * 2.1 + i * 0.47) + 0.22 * Math.sin(t * 1.3 - i * 0.19 + 2.0);
            out[i] = (float) Math.max(0.04, Math.min(1, w * arch * MusicLook.CALM_HEIGHT));
        }
    }

    /**
     * Visualizer FFT bytes (pairs of real and imaginary from index 2) into n bars on a log scale, low notes left.
     * @return false when the data is silent
     */
    static boolean fft(byte[] f, float[] out, int n) {
        int bins = f.length / 2 - 1;
        if (bins < 1) return false;
        boolean heard = false;
        double top = Math.max(2, bins * MusicLook.FFT_TOP_SHARE);
        int from = 1;
        for (int i = 0; i < n; i++) {
            int to = (int) Math.round(Math.pow(top, (i + 1) / (double) n));
            if (to <= from) to = from + 1;
            double sum = 0;
            int count = 0;
            for (int k = from; k < to && k <= bins; k++, count++) {
                int re = f[2 * k], im = f[2 * k + 1];
                sum = Math.max(sum, Math.sqrt(re * re + im * im));
            }
            // several bars can share a low bin
            from = i + 1 < n && Math.pow(top, (i + 2) / (double) n) > to ? to : Math.max(1, to - 1);
            if (count > 0 && sum > 1.5) heard = true;
            double db = sum <= 1 ? 0 : Math.log10(sum) / Math.log10(MusicLook.FFT_FULL);
            out[i] = (float) Math.max(0, Math.min(1, db * (0.85 + 0.5 * i / Math.max(1, n - 1))));
        }
        return heard;
    }

    /** Bars rise fast and fall slowly. dt in seconds. */
    static void ease(float[] shown, float[] target, int n, float dt) {
        float up = Math.min(1f, dt * MusicLook.BAR_RISE_PER_S), down = dt * MusicLook.BAR_FALL_PER_S;
        for (int i = 0; i < n; i++) {
            float s = shown[i], t = target[i];
            shown[i] = t > s ? s + (t - s) * up : Math.max(t, s - down);
        }
    }

    static boolean flat(float[] shown, int n) {
        for (int i = 0; i < n; i++) if (shown[i] > 0.001f) return false;
        return true;
    }

    /** REAL bars: after QUIET_MS of silence while the music plays, CALM takes over until sound is heard again. */
    static final class Silence {
        static final long QUIET_MS = 2000;
        private long quietSince = -1;
        private boolean heardOnce;

        void reset() { quietSince = -1; heardOnce = false; }

        /** @return true when the made up bars should be shown */
        boolean calm(boolean heard, boolean playing, long now) {
            if (heard) { heardOnce = true; quietSince = -1; return false; }
            if (!playing) { quietSince = -1; return false; }
            if (quietSince < 0) quietSince = now;
            return now - quietSince >= QUIET_MS;
        }

        boolean heardOnce() { return heardOnce; }
    }
}
