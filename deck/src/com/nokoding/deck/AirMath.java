package com.nokoding.deck;

/** The small sums of the AirPlay players. No Android imports. */
final class AirMath {
    private AirMath() {
    }

    /** MediaCodec's setup bytes for AirPlay's two AAC kinds, both 44100 Hz stereo. */
    static byte[] aacConfig(int ct) {
        return ct == 8 ? new byte[] { (byte) 0xF8, (byte) 0xE8, 0x50, 0x00 } : new byte[] { 0x12, 0x10 };
    }

    /** MediaCodec's setup bytes for AirPlay's ALAC: the 36 byte "alac" box. */
    static byte[] alacConfig() {
        return new byte[] {
            0, 0, 0, 36, 'a', 'l', 'a', 'c', 0, 0, 0, 0,
            0, 0, 0x01, 0x60, 0, 0x10, 0x28, 0x0a, 0x0e, 0x02, 0, (byte) 0xff,
            0, 0, 0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xac, 0x44,
        };
    }

    /**
     * Whether a packet looks like the audio it claims to be. A packet decrypted with the wrong key is noise,
     * and noise must not reach the speakers. The first byte tells, as UxPlay checks it.
     */
    static boolean audioLooksRight(int ct, int first) {
        first &= 255;
        if (ct == 8) {
            int top = first >> 5;
            return top == 4 || top == 1 || top == 0;
        }
        if (ct == 4) return first == 0xff;
        if (ct == 2) return first == 0x20;
        return ct == 0; // PCM from our own decoder
    }

    /** AirPlay volume: -30 to 0 dB, and -144 for mute. */
    static float gain(float db) {
        if (Float.isNaN(db) || db <= -100f) return 0f;
        if (db >= 0f) return 1f;
        return (float) Math.pow(10, db / 20.0);
    }

    /** Fits a w by h picture into the screen without stretching: left, top, width, height. */
    static int[] fit(int w, int h, int screenW, int screenH) {
        if (w <= 0 || h <= 0) return new int[] { 0, 0, screenW, screenH };
        int fw = screenW, fh = (int) ((long) screenW * h / w);
        if (fh > screenH) {
            fh = screenH;
            fw = (int) ((long) screenH * w / h);
        }
        return new int[] { (screenW - fw) / 2, (screenH - fh) / 2, fw, fh };
    }

    /**
     * The picture's shape out of a decoder's output format: the crop rectangle when it has one (the decoder's
     * buffer is often larger than the picture), else the width and height. A crop value below 0 means absent.
     */
    static int[] shape(int width, int height, int left, int right, int top, int bottom) {
        int w = left >= 0 && right >= left ? right - left + 1 : width;
        int h = top >= 0 && bottom >= top ? bottom - top + 1 : height;
        return new int[] { w, h };
    }

    /** True when the two pictures differ in proportions by more than rounding does, as after a turn. */
    static boolean reshaped(int w, int h, int newW, int newH) {
        if (w <= 0 || h <= 0 || newW <= 0 || newH <= 0) return false;
        double a = (double) w / h, b = (double) newW / newH;
        return Math.abs(a - b) > 0.02 * a;
    }

    /** PICTURE FIT. */
    static final int FIT = 0, STRETCH = 1, ZOOM = 2;
    /** OVERSCAN, in percent. */
    static final int OVER_MIN = 80, OVER_MAX = 120, OVER_NORMAL = 100;

    static int clampFit(int v) {
        return v == STRETCH || v == ZOOM ? v : FIT;
    }

    static int clampOver(int v) {
        return v < OVER_MIN ? OVER_MIN : (v > OVER_MAX ? OVER_MAX : v);
    }

    /**
     * Where the picture goes: left, top, width, height, centred. PICTURE FIT comes first (STRETCH and ZOOM only
     * for a landscape picture, a portrait one is always fitted whole), then OVERSCAN: the overall size, then the
     * width and the height on their own. The result may be larger than the screen, or leave black around it.
     */
    static int[] place(int w, int h, int screenW, int screenH, int mode, int size, int widthPct, int heightPct) {
        int[] r = fit(w, h, screenW, screenH);
        int fw = r[2], fh = r[3];
        if (w > h && h > 0 && mode == STRETCH) {
            fw = screenW;
            fh = screenH;
        } else if (w > h && h > 0 && mode == ZOOM) {
            double k = Math.max((double) screenW / w, (double) screenH / h);
            fw = (int) Math.round(w * k);
            fh = (int) Math.round(h * k);
        }
        fw = (int) Math.round(fw * (double) clampOver(size) * clampOver(widthPct) / 10000);
        fh = (int) Math.round(fh * (double) clampOver(size) * clampOver(heightPct) / 10000);
        return new int[] { Math.floorDiv(screenW - fw, 2), Math.floorDiv(screenH - fh, 2), fw, fh };
    }

    /** True when an Annex B packet holds a picture that decodes on its own (or the parameter sets before one). */
    static boolean isKeyframe(java.nio.ByteBuffer b, int length, boolean h265) {
        int end = Math.min(length, 256); // parameter sets lead the packet, so the answer is near the front
        for (int i = 0; i + 3 < end; i++) {
            if (b.get(i) == 0 && b.get(i + 1) == 0 && b.get(i + 2) == 1) {
                int first = b.get(i + 3) & 255;
                if (h265) {
                    int type = (first >> 1) & 63;
                    if (type == 32 || type == 33 || (type >= 16 && type <= 21)) return true;
                } else {
                    int type = first & 31;
                    if (type == 5 || type == 7) return true;
                }
                i += 3;
            }
        }
        return false;
    }
}
