package com.nokoding.deck;

import android.content.ComponentName;
import android.content.Context;
import android.media.AudioManager;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;

import java.util.List;

/**
 * 2.31 idle dim: is something playing? Idle dim must not run over a video.
 *
 * The first source is the active media sessions, read with Deck's notification listener (DeckNoteService) as the
 * caller: MediaSessionManager.getActiveSessions only answers a notification listener that Android has enabled. A
 * session in the PLAYING or BUFFERING state counts (DimBusy). When the listener is not enabled the call throws a
 * SecurityException, and then the second source carries it: AudioManager.isMusicActive, which needs no permission
 * and is true while any app plays media audio. A video with no sound and no listener grant is the one case neither
 * can see. The public Visor build has no listener at all, so it only has the audio source.
 *
 * UNVERIFIED on the TV. The answer is cached for two seconds, so a polling timer costs one binder call now and then.
 */
final class DimMedia {
    private DimMedia() {}

    private static long at = -100000;
    private static boolean last;
    /** "SESSIONS", "AUDIO ONLY (LISTENER OFF)" or "NO ANSWER": for the DIM TEST row. */
    static volatile String source = "NOT ASKED YET";

    static boolean playing(Context c, long now) {
        if (now - at < 2000 && now >= at) return last;
        at = now;
        boolean sessions = false, haveSessions = false;
        try {
            MediaSessionManager m = (MediaSessionManager) c.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (m != null) {
                List<MediaController> l = m.getActiveSessions(new ComponentName(c, DeckNoteService.class));
                haveSessions = true;
                if (l != null) {
                    int[] st = new int[l.size()];
                    int n = 0;
                    for (MediaController mc : l) {
                        PlaybackState ps = mc == null ? null : mc.getPlaybackState();
                        st[n++] = ps == null ? 0 : ps.getState();
                    }
                    sessions = DimBusy.anyPlaying(st, n);
                }
            }
        } catch (Throwable t) {
            haveSessions = false;   // SecurityException when the listener is not enabled
        }
        boolean audio = false;
        try {
            AudioManager am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
            audio = am != null && am.isMusicActive();
        } catch (Throwable ignored) {}
        source = haveSessions ? "SESSIONS" : "AUDIO ONLY (LISTENER OFF)";
        last = sessions || audio;
        return last;
    }

    static void forget() { at = -100000; }
}
