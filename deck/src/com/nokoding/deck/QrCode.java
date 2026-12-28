package com.nokoding.deck;

import java.nio.charset.StandardCharsets;

/**
 * 2.23: a small QR code encoder for the pairing screen. Pure Java, no library. Byte mode, error correction M,
 * versions 1 to 10 (up to 213 bytes at version 10). The mask is picked by a simple penalty score, any of the 8 is valid.
 * Written from the QR standard (ISO 18004): finder, timing and alignment patterns, format and version bits,
 * Reed-Solomon over GF(256) with 0x11D, the zigzag data placement. Tests decode it with a real reader where one exists.
 */
final class QrCode {
    static final int MAX_VERSION = 10;
    // error correction M: check bytes per block, blocks, indexed by version
    private static final int[] ECC_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[] BLOCKS = {0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};

    final int version, size, mask;
    private final boolean[][] mod;
    private final boolean[][] fn;

    /** Bytes of payload a version can hold (byte mode, level M). */
    static int capacity(int ver) {
        int bits = dataCodewords(ver) * 8 - 4 - (ver < 10 ? 8 : 16);
        return bits / 8;
    }

    static int dataCodewords(int ver) { return rawCodewords(ver) - ECC_PER_BLOCK[ver] * BLOCKS[ver]; }

    private static int rawCodewords(int ver) {
        int r = (16 * ver + 128) * ver + 64;
        if (ver >= 2) {
            int n = ver / 7 + 2;
            r -= (25 * n - 10) * n - 55;
            if (ver >= 7) r -= 36;
        }
        return r / 8;
    }

    /** @return the code, or null when the text is too long for version 10 */
    static QrCode encode(String text) {
        byte[] data = (text == null ? "" : text).getBytes(StandardCharsets.UTF_8);
        int ver = 1;
        while (ver <= MAX_VERSION && capacity(ver) < data.length) ver++;
        if (ver > MAX_VERSION) return null;
        return new QrCode(ver, data);
    }

    private QrCode(int ver, byte[] data) {
        version = ver;
        size = ver * 4 + 17;
        mod = new boolean[size][size];
        fn = new boolean[size][size];
        byte[] all = interleave(codewords(ver, data), ver);
        drawFunctions();
        place(all);
        int best = 0, bestScore = Integer.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            applyMask(m);
            drawFormat(m);
            int s = penalty();
            if (s < bestScore) { bestScore = s; best = m; }
            applyMask(m);   // xor again: undo
        }
        mask = best;
        applyMask(best);
        drawFormat(best);
    }

    boolean dark(int x, int y) { return x >= 0 && y >= 0 && x < size && y < size && mod[y][x]; }

    // ------------------------------------------------------------------ data

    private static byte[] codewords(int ver, byte[] data) {
        int cap = dataCodewords(ver) * 8;
        int[] bits = new int[cap + 16];
        int n = 0;
        n = put(bits, n, 4, 4);
        n = put(bits, n, data.length, ver < 10 ? 8 : 16);
        for (byte b : data) n = put(bits, n, b & 255, 8);
        n = put(bits, n, 0, Math.min(4, cap - n));
        n = put(bits, n, 0, (8 - n % 8) % 8);
        byte[] out = new byte[dataCodewords(ver)];
        for (int i = 0; i < n / 8; i++) {
            int v = 0;
            for (int k = 0; k < 8; k++) v = v << 1 | bits[i * 8 + k];
            out[i] = (byte) v;
        }
        for (int i = n / 8, pad = 0xEC; i < out.length; i++, pad ^= 0xEC ^ 0x11) out[i] = (byte) pad;
        return out;
    }

    private static int put(int[] bits, int at, int value, int len) {
        for (int i = len - 1; i >= 0; i--) bits[at++] = (value >>> i) & 1;
        return at;
    }

    private static byte[] interleave(byte[] data, int ver) {
        int blocks = BLOCKS[ver], ecc = ECC_PER_BLOCK[ver], raw = rawCodewords(ver);
        int shortBlocks = blocks - raw % blocks, shortLen = raw / blocks;
        byte[][] dat = new byte[blocks][], er = new byte[blocks][];
        byte[] gen = generator(ecc);
        int k = 0;
        for (int i = 0; i < blocks; i++) {
            int len = shortLen - ecc + (i < shortBlocks ? 0 : 1);
            dat[i] = java.util.Arrays.copyOfRange(data, k, k + len);
            k += len;
            er[i] = remainder(dat[i], gen);
        }
        byte[] out = new byte[raw];
        int o = 0;
        int maxLen = shortLen - ecc + 1;
        for (int i = 0; i < maxLen; i++) {
            for (int b = 0; b < blocks; b++) if (i < dat[b].length) out[o++] = dat[b][i];
        }
        for (int i = 0; i < ecc; i++) for (int b = 0; b < blocks; b++) out[o++] = er[b][i];
        return out;
    }

    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z & 255;
    }

    private static byte[] generator(int degree) {
        byte[] g = new byte[degree];
        g[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                g[j] = (byte) mul(g[j] & 255, root);
                if (j + 1 < degree) g[j] = (byte) (g[j] ^ g[j + 1]);
            }
            root = mul(root, 2);
        }
        return g;
    }

    private static byte[] remainder(byte[] data, byte[] gen) {
        byte[] r = new byte[gen.length];
        for (byte b : data) {
            int f = (b ^ r[0]) & 255;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] = (byte) (r[i] ^ mul(gen[i] & 255, f));
        }
        return r;
    }

    // ------------------------------------------------------------------ drawing

    private void set(int x, int y, boolean dark) {
        if (x < 0 || y < 0 || x >= size || y >= size) return;
        mod[y][x] = dark;
        fn[y][x] = true;
    }

    private void drawFunctions() {
        for (int i = 0; i < size; i++) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0); }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);
        int[] al = alignment();
        int n = al.length;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if ((i == 0 && j == 0) || (i == 0 && j == n - 1) || (i == n - 1 && j == 0)) continue;
                for (int dy = -2; dy <= 2; dy++) for (int dx = -2; dx <= 2; dx++) set(al[i] + dx, al[j] + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
            }
        }
        drawFormat(0);
        if (version >= 7) {
            int rem = version;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            long bits = (long) version << 12 | rem;
            for (int i = 0; i < 18; i++) {
                boolean b = ((bits >>> i) & 1) != 0;
                int a = size - 11 + i % 3, c = i / 3;
                set(a, c, b);
                set(c, a, b);
            }
        }
    }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) for (int dx = -4; dx <= 4; dx++) {
            int d = Math.max(Math.abs(dx), Math.abs(dy));
            set(cx + dx, cy + dy, d != 2 && d != 4);
        }
    }

    private int[] alignment() {
        if (version == 1) return new int[0];
        int n = version / 7 + 2;
        int step = (version * 4 + n * 2 + 1) / (n * 2 - 2) * 2;
        int[] r = new int[n];
        r[0] = 6;
        for (int i = n - 1, pos = size - 7; i >= 1; i--, pos -= step) r[i] = pos;
        return r;
    }

    private void drawFormat(int m) {
        int data = m;   // error correction level M is 00
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(8, i, bit(bits, i));
        set(8, 7, bit(bits, 6));
        set(8, 8, bit(bits, 7));
        set(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) set(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) set(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) set(8, size - 15 + i, bit(bits, i));
        set(8, size - 8, true);
    }

    private static boolean bit(int v, int i) { return ((v >>> i) & 1) != 0; }

    private void place(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean up = ((right + 1) & 2) == 0;
                    int y = up ? size - 1 - vert : vert;
                    if (!fn[y][x] && i < data.length * 8) {
                        mod[y][x] = bit(data[i >>> 3], 7 - (i & 7));
                        i++;
                    }
                }
            }
        }
    }

    private void applyMask(int m) {
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            boolean inv;
            switch (m) {
                case 0: inv = (x + y) % 2 == 0; break;
                case 1: inv = y % 2 == 0; break;
                case 2: inv = x % 3 == 0; break;
                case 3: inv = (x + y) % 3 == 0; break;
                case 4: inv = (x / 3 + y / 2) % 2 == 0; break;
                case 5: inv = x * y % 2 + x * y % 3 == 0; break;
                case 6: inv = (x * y % 2 + x * y % 3) % 2 == 0; break;
                default: inv = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
            }
            if (!fn[y][x] && inv) mod[y][x] = !mod[y][x];
        }
    }

    /** Runs of 5 or more, 2 by 2 blocks and the dark share. The finder like pattern rule is left out: the mask only has to be valid. */
    private int penalty() {
        int s = 0, dark = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int a = 0; a < size; a++) {
                int run = 1;
                for (int b = 1; b < size; b++) {
                    boolean cur = pass == 0 ? mod[a][b] : mod[b][a], prev = pass == 0 ? mod[a][b - 1] : mod[b - 1][a];
                    if (cur == prev) { run++; if (run == 5) s += 3; else if (run > 5) s++; } else run = 1;
                }
            }
        }
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) {
            if (mod[y][x]) dark++;
            if (x + 1 < size && y + 1 < size && mod[y][x] == mod[y][x + 1] && mod[y][x] == mod[y + 1][x] && mod[y][x] == mod[y + 1][x + 1]) s += 3;
        }
        int total = size * size;
        int k = (Math.abs(dark * 20 - total * 10) + total - 1) / total - 1;
        return s + Math.max(0, k) * 10;
    }

    /** One row of modules as '#' and '.', for tests. */
    String row(int y) {
        StringBuilder b = new StringBuilder();
        for (int x = 0; x < size; x++) b.append(mod[y][x] ? '#' : '.');
        return b.toString();
    }
}
