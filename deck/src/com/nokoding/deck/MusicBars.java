package com.nokoding.deck;

import android.content.Context;
import android.content.pm.PackageManager;
import android.media.audiofx.Visualizer;

/**
 * 2.49 MUSIC BARS: REAL. Android's Visualizer on the output mix (session 0). It needs RECORD_AUDIO and
 * MODIFY_AUDIO_SETTINGS. Android or the box may refuse it, and some players' sound reads as silence, so the screen
 * falls back to the made up CALM bars and the MUSIC BARS row says which of the two happened. Nothing is recorded or kept.
 */
final class MusicBars {
    static final String NOT_TRIED = "NOT TRIED YET", HEARD = "REAL BARS HEARD LAST TIME",
            NO_PERMISSION = "NO MICROPHONE PERMISSION, SHOWING CALM", REFUSED = "ANDROID REFUSED, SHOWING CALM",
            SILENT = "THE SOUND READS AS SILENCE, SHOWING CALM";
    /** What happened the last time, for the row. */
    static volatile String said = NOT_TRIED;

    private Visualizer v;
    private byte[] data;

    static boolean permitted(Context c) {
        return c.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    boolean open(Context c) {
        release();
        if (!permitted(c)) { say(c, NO_PERMISSION); return false; }
        try {
            v = new Visualizer(0);
            int[] range = Visualizer.getCaptureSizeRange();
            int size = Math.max(range[0], Math.min(range[1], 1024));
            v.setEnabled(false);
            v.setCaptureSize(size);
            data = new byte[size];
            if (v.setEnabled(true) != Visualizer.SUCCESS) throw new IllegalStateException("not enabled");
            return true;
        } catch (Throwable t) {
            release();
            say(c, REFUSED);
            return false;
        }
    }

    boolean isOpen() { return v != null; }

    /** Fills n bar heights. @return false when the sound is silent or could not be read */
    boolean read(float[] out, int n) {
        try {
            return v != null && v.getFft(data) == Visualizer.SUCCESS && MusicWave.fft(data, out, n);
        } catch (Throwable t) {
            return false;
        }
    }

    void release() {
        Visualizer x = v;
        v = null;
        data = null;
        if (x == null) return;
        try { x.setEnabled(false); } catch (Throwable ignored) {}
        try { x.release(); } catch (Throwable ignored) {}
    }

    /** Also kept for the next start, so the row can say it before anything played. Logged once per change, no titles. */
    static void say(Context c, String what) {
        if (what.equals(said)) return;
        said = what;
        try {
            c.getSharedPreferences("deck", Context.MODE_PRIVATE).edit().putString("musicBarsSaid", what).apply();
            LinkLog.get(c).add(LinkLogFmt.K_NOTE, "MUSIC BARS " + what);
        } catch (Throwable ignored) {}
    }
}
