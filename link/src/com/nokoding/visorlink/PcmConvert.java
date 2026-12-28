package com.nokoding.visorlink;

/** Packs: turns decoded 16 bit PCM into the channel count and sample rate the encoder was asked for. Pure Java, tested. */
final class PcmConvert {
    private PcmConvert() {}

    /**
     * @param src interleaved samples
     * @param srcCh channels in src (1 or more)
     * @param dstCh 1 or 2. Two or more source channels to one: the first two are averaged. More than two to two: the first two are kept.
     *              One to two: the sample is copied to both.
     * Linear resampling when the rates differ.
     */
    static short[] convert(short[] src, int srcCh, int dstCh, int srcRate, int dstRate) {
        if (src == null || srcCh < 1 || dstCh < 1 || dstCh > 2 || srcRate < 1 || dstRate < 1) return new short[0];
        int frames = src.length / srcCh;
        short[][] ch = new short[dstCh][frames];
        for (int f = 0; f < frames; f++) {
            int b = f * srcCh;
            if (dstCh == 1) {
                ch[0][f] = srcCh == 1 ? src[b] : (short) ((src[b] + src[b + 1]) / 2);
            } else if (srcCh == 1) {
                ch[0][f] = src[b];
                ch[1][f] = src[b];
            } else {
                ch[0][f] = src[b];
                ch[1][f] = src[b + 1];
            }
        }
        int outFrames = srcRate == dstRate ? frames : (int) ((long) frames * dstRate / srcRate);
        short[] out = new short[outFrames * dstCh];
        for (int f = 0; f < outFrames; f++) {
            for (int c = 0; c < dstCh; c++) {
                short v;
                if (srcRate == dstRate) {
                    v = ch[c][f];
                } else {
                    double pos = (double) f * srcRate / dstRate;
                    int i = (int) pos;
                    double frac = pos - i;
                    short a = ch[c][Math.min(i, frames - 1)];
                    short bb = ch[c][Math.min(i + 1, frames - 1)];
                    v = (short) Math.round(a + (bb - a) * frac);
                }
                out[f * dstCh + c] = v;
            }
        }
        return out;
    }

    /** The most samples to keep for a length limit: seconds of audio at the source rate and channel count. */
    static long limitSamples(int seconds, int srcRate, int srcCh) {
        return (long) seconds * srcRate * srcCh;
    }
}
