package com.nokoding.deck;

import java.util.Locale;

/**
 * 2.52: what a Miracast session says about itself, for CAST CHECK and the STATUS row. It counts what the casting LOG
 * counts and only blames what the numbers can tell apart: a gap is something the network lost, a full queue with a
 * slow decoder is this TV, and a low picture rate is only judged over seconds in which pictures kept coming (a still
 * screen sends few). Pure Java.
 */
final class CastLast {
    /** A second with fewer pictures than this counts as a still screen. */
    static final int MOVING = 20;
    /** Less moving picture than this says nothing about the rate. */
    private static final long ENOUGH_MS = 5000;

    private long secondAt = -1, movingMs, movingPictures;
    private int inSecond, pictures, gaps, full, slowFull, fullSinceWindow, width, height, fps, delay;
    private long delaySum, delayCount;

    synchronized void format(int w, int h, int rate) {
        width = w;
        height = h;
        fps = rate;
    }

    synchronized void picture(long nowMs) {
        if (secondAt < 0) secondAt = nowMs;
        long ms = nowMs - secondAt;
        if (ms >= 1000) {
            if (inSecond * 1000L >= MOVING * ms) {
                movingMs += ms;
                movingPictures += inSecond;
            }
            secondAt = nowMs;
            inSecond = 0;
        }
        inSecond++;
        pictures++;
    }

    /** Something was missing from the network. */
    synchronized void gap() {
        gaps++;
    }

    /** The queue for the decoder was full and was thrown away. */
    synchronized void full() {
        full++;
        fullSinceWindow++;
    }

    /** One LOG window: how long the decoder kept a picture on average, in ms, and how many pictures it gave out. */
    synchronized void window(int decodeMs, int out) {
        delaySum += (long) decodeMs * out;
        delayCount += out;
        delay = delayCount == 0 ? 0 : (int) (delaySum / delayCount);
        // full while the decoder kept each picture for more than two picture times: it is the decoder
        if (fps > 0 && decodeMs > 2000 / fps) slowFull += fullSinceWindow;
        fullSinceWindow = 0;
    }

    synchronized boolean worthKeeping() {
        return pictures >= 100;
    }

    /** True when this TV's decoder kept losing pictures. */
    synchronized boolean decoderLoses() {
        return slowFull >= 3;
    }

    /** Pictures a second while the screen moved, or -1 when it mostly stood still. */
    synchronized int rate() {
        return movingMs < ENOUGH_MS ? -1 : (int) ((movingPictures * 1000 + movingMs / 2) / movingMs);
    }

    synchronized String sentence() {
        if (decoderLoses()) return "THIS TV'S DECODER COULD NOT KEEP UP AND PICTURES WERE DROPPED";
        if (gaps > 2) return "THE WI-FI LOST PICTURES " + gaps + " TIMES";
        if (full > 0) return "PICTURES PILED UP AND SOME WERE DROPPED, AND THE NUMBERS CANNOT TELL WHY";
        int rate = rate();
        if (rate < 0) return "THE SCREEN WAS MOSTLY STILL, SO THE PICTURE RATE SAYS NOTHING";
        if (fps > 0 && rate < fps * 9 / 10) {
            return "THE COMPUTER SENT " + rate + " OF " + fps + " PICTURES WHILE THE SCREEN MOVED, AS A VIDEO WITH FEWER PICTURES ALSO WOULD";
        }
        return "THE COMPUTER SENT " + rate + " OF " + fps + " PICTURES AND NOTHING KEPT GOING MISSING";
    }

    synchronized String numbers() {
        int rate = rate();
        return String.format(Locale.ROOT, "%dX%d AT %d, %s, %d GAPS, DECODER DELAY %d MS", width, height, fps,
                rate < 0 ? "MOSTLY STILL" : rate + " PICTURES A SECOND", gaps, delay);
    }

    /** The one line for STATUS when the chosen RESOLUTION is more than this TV's decoder manages, else empty. */
    static String stepDown(int res, boolean decoderLoses) {
        if (!decoderLoses || res == AirConfig.RES_720P60) return "";
        int down = res == AirConfig.RES_1080P60 ? AirConfig.RES_1080P30 : AirConfig.RES_720P60;
        return "THIS TV KEEPS LOSING PICTURES AT " + AirConfig.RES_NAMES[res] + ", TRY " + AirConfig.RES_NAMES[down];
    }

    /** The lines AirControl.LAST_FILE holds. */
    synchronized String file(int res) {
        return res + "\n" + stepDown(res, decoderLoses()) + "\n" + sentence() + "\n" + numbers() + "\n";
    }
}
