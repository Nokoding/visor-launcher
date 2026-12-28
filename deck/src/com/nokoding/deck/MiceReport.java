package com.nokoding.deck;

import java.util.Locale;

/** 2.51.1: one line for the casting LOG that says how a Miracast session runs. Numbers only. Pure Java. */
final class MiceReport {
    private MiceReport() {
    }

    /** 2.52.1 AirPlay mirroring: the same, where nothing is lost but pictures can be held up. */
    static String air(long ms, int in, int out, long bytes, long still, int decode, int decodeWorst) {
        double s = Math.max(1, ms) / 1000.0;
        return String.format(Locale.ROOT, "%.0f pictures a second in, %.0f out, %.1f Mbit, longest wait for one %d ms, decoder %d ms (worst %d)",
                in / s, out / s, bytes * 8 / s / 1e6, still, decode, decodeWorst);
    }

    /**
     * @param in      pictures that arrived
     * @param out     pictures the decoder gave out
     * @param gaps    times something was missing
     * @param waiting the most pictures that waited for the decoder at once
     * @param decode  how long the decoder kept a picture, average and worst, in ms
     */
    static String text(long ms, int in, int out, long bytes, int gaps, int waiting, int decode, int decodeWorst) {
        double s = Math.max(1, ms) / 1000.0;
        return String.format(Locale.ROOT, "%.0f pictures a second in, %.0f out, %.1f Mbit, %d gaps, up to %d waiting, decoder %d ms (worst %d)",
                in / s, out / s, bytes * 8 / s / 1e6, gaps, waiting, decode, decodeWorst);
    }

    /** 2.52: what PICTURE TIMING SMOOTH adds to the line: {late, skipped}, or null with QUICK. */
    static String paced(int[] lateSkipped) {
        return lateSkipped == null ? "" : ", smooth: " + lateSkipped[0] + " late, " + lateSkipped[1] + " skipped";
    }
}
