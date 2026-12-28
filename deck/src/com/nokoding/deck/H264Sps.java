package com.nokoding.deck;

/**
 * 2.51.1: tells the decoder not to hold pictures back. A video stream may say how many pictures it can put out of order.
 * When it says nothing a decoder has to assume the worst and may keep several pictures waiting, which is pure delay on
 * a screen mirror. Miracast only allows profiles without out of order pictures, so writing "none" into the stream's
 * header (the SPS) changes nothing but the wait. Anything unusual leaves the stream as it came. No Android imports.
 */
final class H264Sps {
    private H264Sps() {
    }

    /** The access unit with its SPS changed, or null when there is nothing to change. */
    static byte[] patch(byte[] d, int length) {
        try {
            for (int i = 0; i + 4 < length && i < 512; i++) {
                if (d[i] != 0 || d[i + 1] != 0 || d[i + 2] != 1) continue;
                if ((d[i + 3] & 31) != 7) {
                    i += 3;
                    continue;
                }
                int from = i + 3, end = from + 1;
                while (end < length && !(end + 2 < length && d[end] == 0 && d[end + 1] == 0 && (d[end + 2] == 1 || d[end + 2] == 0))) end++;
                if (end - from > 256) return null;
                byte[] sps = rewrite(d, from, end);
                if (sps == null) return null;
                byte[] out = new byte[length - (end - from) + sps.length];
                System.arraycopy(d, 0, out, 0, from);
                System.arraycopy(sps, 0, out, from, sps.length);
                System.arraycopy(d, end, out, from + sps.length, length - end);
                return out;
            }
        } catch (RuntimeException odd) {
            // not a header this reader knows
        }
        return null;
    }

    private static final class Bits {
        final byte[] in;
        final int bits;
        int at;
        final byte[] out = new byte[320];
        int put;

        Bits(byte[] in, int length) {
            this.in = in;
            bits = length * 8;
        }

        int read() {
            if (at >= bits) throw new IllegalStateException();
            int b = in[at >> 3] >> (7 - (at & 7)) & 1;
            at++;
            return b;
        }

        void write(int b) {
            if (b != 0) out[put >> 3] |= (byte) (128 >> (put & 7));
            put++;
        }

        /** Reads and copies. */
        int u(int n) {
            int v = 0;
            while (n-- > 0) {
                int b = read();
                write(b);
                v = v << 1 | b;
            }
            return v;
        }

        int ue() {
            int zeros = 0;
            while (u(1) == 0) if (++zeros > 31) throw new IllegalStateException();
            return (1 << zeros) - 1 + u(zeros);
        }

        void putUe(int v) {
            int n = 32 - Integer.numberOfLeadingZeros(v + 1);
            for (int i = 1; i < n; i++) write(0);
            for (int i = n - 1; i >= 0; i--) write(v + 1 >> i & 1);
        }
    }

    private static byte[] rewrite(byte[] d, int from, int end) {
        // without the 3 bytes that keep a start code out of the data
        byte[] raw = new byte[end - from];
        int n = 0, zeros = 0;
        for (int i = from; i < end; i++) {
            if (zeros >= 2 && d[i] == 3) {
                zeros = 0;
                continue;
            }
            zeros = d[i] == 0 ? zeros + 1 : 0;
            raw[n++] = d[i];
        }
        Bits b = new Bits(raw, n);
        b.u(8);
        int profile = b.u(8);
        int flags = b.u(8);
        // Constrained Baseline and Constrained High only: the others may really hold pictures out of order
        if (!(profile == 66 || profile == 77 && (flags & 0xC0) != 0 || profile == 100 && (flags & 0x0C) == 0x0C)) return null;
        b.u(8);
        b.ue();
        if (profile == 100) {
            if (b.ue() == 3) return null;
            b.ue();
            b.ue();
            b.u(1);
            if (b.u(1) == 1) return null; // scaling lists
        }
        b.ue();
        int order = b.ue();
        if (order == 0) b.ue();
        else if (order == 1) return null;
        int refs = b.ue();
        b.u(1);
        b.ue();
        b.ue();
        if (b.u(1) == 0) return null; // interlaced
        b.u(1);
        if (b.u(1) == 1) for (int i = 0; i < 4; i++) b.ue();
        int vui = b.read();
        b.write(1);
        if (vui == 1) {
            if (b.u(1) == 1 && b.u(8) == 255) b.u(32);
            if (b.u(1) == 1) b.u(1);
            if (b.u(1) == 1) {
                b.u(4);
                if (b.u(1) == 1) b.u(24);
            }
            if (b.u(1) == 1) {
                b.ue();
                b.ue();
            }
            if (b.u(1) == 1) b.u(65);
            boolean nal = b.u(1) == 1;
            if (nal) hrd(b);
            boolean vcl = b.u(1) == 1;
            if (vcl) hrd(b);
            if (nal || vcl) b.u(1);
            b.u(1);
            if (b.read() == 1) return null; // the stream says it itself
        } else {
            for (int i = 0; i < 8; i++) b.write(0); // none of the other display facts
        }
        b.write(1);  // bitstream_restriction_flag
        b.write(1);  // motion_vectors_over_pic_boundaries_flag, the default
        b.putUe(0);  // max_bytes_per_pic_denom: no limit
        b.putUe(0);  // max_bits_per_mb_denom: no limit
        b.putUe(16); // log2_max_mv_length_horizontal, the default
        b.putUe(16); // log2_max_mv_length_vertical, the default
        b.putUe(0);  // max_num_reorder_frames
        b.putUe(Math.max(1, refs)); // max_dec_frame_buffering
        b.write(1);
        int size = b.put + 7 >> 3;
        byte[] out = new byte[size + size / 2 + 2];
        int o = 0;
        zeros = 0;
        for (int i = 0; i < size; i++) {
            if (zeros >= 2 && (b.out[i] & 255) <= 3) {
                out[o++] = 3;
                zeros = 0;
            }
            zeros = b.out[i] == 0 ? zeros + 1 : 0;
            out[o++] = b.out[i];
        }
        return java.util.Arrays.copyOf(out, o);
    }

    private static void hrd(Bits b) {
        int count = b.ue() + 1;
        if (count > 32) throw new IllegalStateException();
        b.u(8);
        for (int i = 0; i < count; i++) {
            b.ue();
            b.ue();
            b.u(1);
        }
        b.u(20);
    }
}
