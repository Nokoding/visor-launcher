package com.nokoding.deck;

import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;
import android.view.Surface;

/**
 * AirPlay video (the AirPlay button in YouTube): the sender hands over an address and the TV plays it, with
 * Android's own MediaPlayer, which reads HLS. Main thread only. The sender asks for the position every
 * second; rather than answer from here, each change is handed to the native side, which counts on from it.
 */
final class AirPlayHls {
    interface Host {
        void videoSizeKnown(int width, int height);
        void videoEnded(boolean failed);
    }

    private final Host host;
    private final AirPlayVideo.Log log;
    private MediaPlayer player;
    private Surface surface;
    private boolean prepared, wantPlay = true, buffering;
    private float pendingSeek = -1;

    AirPlayHls(Host host, AirPlayVideo.Log log) {
        this.host = host;
        this.log = log;
    }

    boolean active() {
        return player != null;
    }

    void play(android.content.Context c, String url, float startSeconds) {
        release();
        wantPlay = true;
        pendingSeek = startSeconds;
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build());
            if (surface != null) player.setSurface(surface);
            player.setOnPreparedListener(p -> {
                prepared = true;
                if (pendingSeek > 0.5f) p.seekTo((long) (pendingSeek * 1000), MediaPlayer.SEEK_CLOSEST_SYNC);
                pendingSeek = -1;
                if (wantPlay) p.start();
                report(false);
            });
            player.setOnSeekCompleteListener(p -> report(false));
            player.setOnVideoSizeChangedListener((p, w, h) -> host.videoSizeKnown(w, h));
            player.setOnInfoListener((p, what, extra) -> {
                if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) buffering = true;
                else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END) buffering = false;
                else return false;
                report(false);
                return false;
            });
            player.setOnCompletionListener(p -> {
                report(true);
                host.videoEnded(false);
            });
            player.setOnErrorListener((p, what, extra) -> {
                log.line("video address could not be played (" + what + ", " + extra + ")");
                report(true);
                host.videoEnded(true);
                return true;
            });
            player.setDataSource(c, Uri.parse(url));
            player.prepareAsync();
        } catch (Throwable t) {
            log.line("video could not start: " + t.getClass().getSimpleName());
            report(true);
            host.videoEnded(true);
        }
    }

    void surface(Surface s) {
        surface = s;
        if (player == null) return;
        try {
            player.setSurface(s);
        } catch (Throwable t) {
            log.line("video surface change failed: " + t.getClass().getSimpleName());
        }
    }

    void seek(float seconds) {
        if (!prepared) {
            pendingSeek = seconds;
            return;
        }
        player.seekTo((long) (Math.max(0, seconds) * 1000), MediaPlayer.SEEK_CLOSEST_SYNC);
    }

    /** 1 plays, 0 pauses: what the sender sends, and what OK on the remote does. */
    void rate(float rate) {
        wantPlay = rate > 0;
        if (!prepared) return;
        if (wantPlay) player.start();
        else player.pause();
        report(false);
    }

    void toggle() {
        rate(wantPlay ? 0 : 1);
    }

    private void report(boolean finished) {
        double duration = 0, position = 0;
        boolean playing = false;
        if (prepared && player != null) {
            try {
                duration = Math.max(0, player.getDuration()) / 1000.0;
                position = Math.max(0, player.getCurrentPosition()) / 1000.0;
                playing = wantPlay && !buffering;
            } catch (IllegalStateException ignored) {
                // between states: the next event reports again
            }
        }
        AirNative.hlsState(duration, position, playing ? 1f : 0f, 0, duration, buffering, false, finished);
    }

    void release() {
        MediaPlayer p = player;
        player = null;
        prepared = buffering = false;
        pendingSeek = -1;
        if (p == null) return;
        p.setSurface(null);
        p.release();
    }
}
