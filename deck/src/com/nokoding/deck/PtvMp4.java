package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 2.63 PLAY TEST: puts one of the CAST CHECK clips (raw H.264, one second) into an MP4 file, several times in a row, so
 * that any player takes it. The clips have no pictures out of order, so no time table beyond one length for all. Pure Java.
 */
final class PtvMp4 {
    private PtvMp4() {}

    static byte[] wrap(byte[] h264, int width, int height, int fps, int times) {
        int[] at = CastCheckClip.split(h264);
        byte[] sps = null, pps = null;
        List<byte[]> samples = new ArrayList<>();
        List<Integer> keys = new ArrayList<>();
        for (int p = 0; p + 1 < at.length; p++) {
            ByteArrayOutputStream s = new ByteArrayOutputStream();
            boolean key = false;
            int i = next(h264, at[p], at[p + 1]);
            while (i < at[p + 1]) {
                int from = i + 3, to = next(h264, from, at[p + 1]), end = to;
                while (end > from && h264[end - 1] == 0) end--;
                int type = h264[from] & 31;
                if (type == 7) sps = java.util.Arrays.copyOfRange(h264, from, end);
                else if (type == 8) pps = java.util.Arrays.copyOfRange(h264, from, end);
                else if (type != 9) {
                    u32(s, end - from);
                    s.write(h264, from, end - from);
                    key |= type == 5;
                }
                i = to;
            }
            samples.add(s.toByteArray());
            if (key) keys.add(p);
        }
        if (sps == null || pps == null || samples.isEmpty()) throw new IllegalArgumentException("not a clip");
        int n = samples.size() * times, tick = 90000 / fps, length = n * tick;
        byte[] ftyp = box("ftyp", ascii("isom"), num(512), ascii("isomavc1"));

        ByteArrayOutputStream sizes = new ByteArrayOutputStream(), sync = new ByteArrayOutputStream(), data = new ByteArrayOutputStream();
        for (int t = 0; t < times; t++) {
            for (byte[] s : samples) {
                u32(sizes, s.length);
                data.write(s, 0, s.length);
            }
            for (int k : keys) u32(sync, t * samples.size() + k + 1);
        }
        byte[] avcC = box("avcC", new byte[]{1, sps[1], sps[2], sps[3], (byte) 0xFF, (byte) 0xE1, (byte) (sps.length >> 8), (byte) sps.length},
                sps, new byte[]{1, (byte) (pps.length >> 8), (byte) pps.length}, pps);
        byte[] avc1 = box("avc1", new byte[6], u16(1), new byte[16], u16(width), u16(height), num(0x480000), num(0x480000), num(0),
                u16(1), new byte[32], u16(24), u16(0xFFFF), avcC);
        byte[] moov = null;
        for (int pass = 0, offset = 0; pass < 2; pass++) {
            byte[] stbl = box("stbl", box("stsd", num(0), num(1), avc1),
                    box("stts", num(0), num(1), num(n), num(tick)),
                    box("stss", num(0), num(keys.size() * times), sync.toByteArray()),
                    box("stsc", num(0), num(1), num(1), num(n), num(1)),
                    box("stsz", num(0), num(0), num(n), sizes.toByteArray()),
                    box("stco", num(0), num(1), num(offset)));
            byte[] minf = box("minf", box("vmhd", num(1), new byte[8]),
                    box("dinf", box("dref", num(0), num(1), box("url ", num(1)))), stbl);
            byte[] mdia = box("mdia", box("mdhd", num(0), num(0), num(0), num(90000), num(length), u16(0x55C4), u16(0)),
                    box("hdlr", num(0), num(0), ascii("vide"), new byte[12], new byte[1]), minf);
            byte[] tkhd = box("tkhd", num(3), num(0), num(0), num(1), num(0), num(length), new byte[8], u16(0), u16(0), u16(0), u16(0),
                    matrix(), num(width << 16), num(height << 16));
            moov = box("moov", box("mvhd", num(0), num(0), num(0), num(90000), num(length), num(0x10000), u16(0x100), new byte[10],
                    matrix(), new byte[24], num(2)), box("trak", tkhd, mdia));
            offset = ftyp.length + moov.length + 8;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] b : new byte[][]{ftyp, moov, box("mdat", data.toByteArray())}) out.write(b, 0, b.length);
        return out.toByteArray();
    }

    /** Where the next start code is, or end. */
    private static int next(byte[] d, int from, int end) {
        for (int i = from; i + 2 < end; i++) if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) return i;
        return end;
    }

    private static byte[] matrix() {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (int v : new int[]{0x10000, 0, 0, 0, 0x10000, 0, 0, 0, 0x40000000}) u32(o, v);
        return o.toByteArray();
    }

    private static void u32(ByteArrayOutputStream o, int v) {
        o.write(v >>> 24);
        o.write(v >>> 16);
        o.write(v >>> 8);
        o.write(v);
    }

    private static byte[] num(int v) { return new byte[]{(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v}; }

    private static byte[] u16(int v) { return new byte[]{(byte) (v >>> 8), (byte) v}; }

    private static byte[] ascii(String s) { return s.getBytes(java.nio.charset.StandardCharsets.US_ASCII); }

    private static byte[] box(String name, byte[]... parts) {
        int size = 8;
        for (byte[] p : parts) size += p.length;
        ByteArrayOutputStream o = new ByteArrayOutputStream(size);
        u32(o, size);
        o.write(ascii(name), 0, 4);
        for (byte[] p : parts) o.write(p, 0, p.length);
        return o.toByteArray();
    }
}
