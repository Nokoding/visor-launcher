package com.nokoding.visorlink;

/**
 * 1.12 mouse and keyboard: finger and hand movement to mouse counts and scroll units. Pure Java. The rest of a count is kept, so
 * slow movement is not lost.
 */
final class Pointer {
    private Pointer() {}

    static final int SPEED_MIN = 1, SPEED_MAX = 10, SPEED_DEFAULT = 5;
    /** Scroll units for one dp of two finger travel: one notch (120) every 32 dp. */
    static final float SCROLL_PER_DP = 3.75f;
    /** Turning slower than this (radians a second) is a resting hand. */
    static final double DEAD_ZONE = 0.035;

    static int speed(int v) { return Math.max(SPEED_MIN, Math.min(SPEED_MAX, v)); }

    /** Counts for one dp of finger travel. speed 1 to 10, then up to three times as much for a fast finger. */
    static double gain(int speed, double dpPerMs) {
        double base = 0.6 + 0.28 * (speed(speed) - 1);
        return base * (1 + Math.min(2.0, Math.max(0, dpPerMs - 0.15) * 1.5));
    }

    /** Counts for one radian of turning. */
    static double gyroGain(int speed) { return 420.0 * speed(speed); }

    /** Adds up fractions and gives out whole numbers. */
    static final class Rest {
        private double x, y;

        /** The whole counts of everything so far, {x, y}. */
        int[] add(double dx, double dy) {
            x += dx;
            y += dy;
            int a = (int) x, b = (int) y;
            x -= a;
            y -= b;
            return new int[] {a, b};
        }

        void clear() { x = y = 0; }
    }

    /**
     * How far the phone turned between two orientations, {yaw, pitch} in radians: yaw about the world's up (positive is to the
     * left), pitch about the phone's level side axis (positive tips the top up). The matrices are Android's rotation matrices
     * (device to world, row major), so it works however the phone is rolled.
     */
    static double[] turned(float[] was, float[] now) {
        double[] d = new double[9];
        for (int r = 0; r < 3; r++) {
            for (int c = 0; c < 3; c++) d[r * 3 + c] = now[r * 3] * was[c * 3] + now[r * 3 + 1] * was[c * 3 + 1] + now[r * 3 + 2] * was[c * 3 + 2];
        }
        double wx = (d[7] - d[5]) / 2, wy = (d[2] - d[6]) / 2, wz = (d[3] - d[1]) / 2;
        double rx = now[0], ry = now[3];
        if (Math.hypot(rx, ry) < 0.5) {   // the side axis stands up (phone on its edge): take the one across the top
            rx = now[4];
            ry = -now[1];
        }
        double n = Math.hypot(rx, ry);
        double pitch = n < 1e-6 ? 0 : (wx * rx + wy * ry) / n;
        return new double[] {wz, pitch};
    }

    /** Turning to mouse movement, {dx, dy}, with the dead zone taken off. Right and down are positive. */
    static double[] gyro(double yaw, double pitch, double seconds, int speed) {
        if (seconds <= 0 || seconds > 0.2) return new double[] {0, 0};
        double rate = Math.hypot(yaw, pitch) / seconds;
        if (rate <= DEAD_ZONE) return new double[] {0, 0};
        double k = gyroGain(speed) * (rate - DEAD_ZONE) / rate;
        return new double[] {-yaw * k, -pitch * k};
    }
}
