package com.nokoding.visorlink;

/**
 * 1.17 gyro pointer: the sensors answer in the axes of the way the device is built to be held (portrait for a phone,
 * landscape for many tablets). Display.getRotation says how the picture is turned from that way, so these two turn the
 * sensor's answer into the screen's: x to the right of the picture, y to its top, z out of the glass. Pure Java.
 */
final class ScreenAxes {
    private ScreenAxes() {}

    /** The values of Surface.ROTATION_0, 90, 180 and 270. */
    static final int R0 = 0, R90 = 1, R180 = 2, R270 = 3;

    /** The screen's right and top in device axes: {right x, right y, top x, top y}. */
    private static int[] axes(int rotation) {
        switch (rotation) {
            case R90: return new int[] {0, -1, 1, 0};
            case R180: return new int[] {-1, 0, 0, -1};
            case R270: return new int[] {0, 1, -1, 0};
            default: return new int[] {1, 0, 0, 1};
        }
    }

    /** A gyroscope's answer (radians a second around the device's x, y, z) around the screen's axes. */
    static float[] rates(float[] device, int rotation) {
        int[] a = axes(rotation);
        return new float[] {a[0] * device[0] + a[1] * device[1], a[2] * device[0] + a[3] * device[1], device[2]};
    }

    /** A rotation matrix (device to world, row major, 9 numbers) as the matrix from the screen to the world. */
    static float[] matrix(float[] m, int rotation) {
        int[] a = axes(rotation);
        float[] o = new float[9];
        for (int row = 0; row < 3; row++) {
            float x = m[row * 3], y = m[row * 3 + 1];
            o[row * 3] = a[0] * x + a[1] * y;
            o[row * 3 + 1] = a[2] * x + a[3] * y;
            o[row * 3 + 2] = m[row * 3 + 2];
        }
        return o;
    }
}
