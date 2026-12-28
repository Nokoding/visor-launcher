package com.nokoding.deck;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.File;

/**
 * 2.26: plays the active preset's CALL sound once, for at most 30 seconds, when a call notification arrives. A new call
 * restarts it. Untested on a device. Any failure is swallowed and the caller falls back to the note tone.
 */
final class PackRingtone {
    private PackRingtone() {}

    static final long MAX_MS = 30_000;

    private static MediaPlayer player;
    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final Runnable STOP = PackRingtone::stop;

    /** True when the player started. volume is 0 to 1. Call on the main thread. */
    static synchronized boolean play(File f, float volume) {
        if (f == null || !f.isFile()) return false;
        stop();
        try {
            final MediaPlayer m = new MediaPlayer();
            m.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            m.setDataSource(f.getPath());
            float v = Math.max(0f, Math.min(1f, volume));
            m.setVolume(v, v);
            m.setLooping(false);
            m.setOnPreparedListener(MediaPlayer::start);
            m.setOnCompletionListener(mp -> stop());
            m.setOnErrorListener((mp, what, extra) -> { stop(); return true; });
            player = m;
            m.prepareAsync();
            H.postDelayed(STOP, MAX_MS);
            return true;
        } catch (Throwable t) {
            stop();
            return false;
        }
    }

    static synchronized void stop() {
        H.removeCallbacks(STOP);
        MediaPlayer m = player;
        player = null;
        if (m != null) {
            try { m.release(); } catch (Throwable ignored) { /* already gone */ }
        }
    }
}
