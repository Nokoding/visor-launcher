package com.nokoding.deck;

import java.util.Arrays;

/** 2.52 CAST CHECK: cuts a test clip (raw H.264 with an access unit delimiter before each picture) into pictures. */
final class CastCheckClip {
    private CastCheckClip() {
    }

    /** Where each picture starts, and the clip's length as the last number. */
    static int[] split(byte[] d) {
        int[] at = new int[64];
        int n = 0;
        for (int i = 0; i + 3 < d.length; i++) {
            if (d[i] != 0 || d[i + 1] != 0 || d[i + 2] != 1 || (d[i + 3] & 31) != 9) continue;
            int from = i > 0 && d[i - 1] == 0 ? i - 1 : i;
            if (n + 2 > at.length) at = Arrays.copyOf(at, at.length * 2);
            at[n++] = from;
            i += 3;
        }
        if (n + 1 > at.length) at = Arrays.copyOf(at, n + 1);
        at[n] = d.length;
        return Arrays.copyOf(at, n + 1);
    }
}
