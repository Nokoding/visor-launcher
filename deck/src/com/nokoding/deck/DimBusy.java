package com.nokoding.deck;

/**
 * 2.31 idle dim: the rules for when the screen counts as busy and must not dim. Pure Java.
 */
final class DimBusy {
    private DimBusy() {}

    /** android.media.session.PlaybackState values, copied so this class stays pure. */
    static final int STATE_PLAYING = 3, STATE_FAST_FORWARDING = 4, STATE_REWINDING = 5, STATE_BUFFERING = 6;

    /** True for a playback state that means the screen is being watched. */
    static boolean playing(int state) {
        return state == STATE_PLAYING || state == STATE_BUFFERING || state == STATE_FAST_FORWARDING || state == STATE_REWINDING;
    }

    /** True if any of the first n states plays. */
    static boolean anyPlaying(int[] states, int n) {
        if (states == null) return false;
        for (int i = 0, m = Math.min(n, states.length); i < m; i++) if (playing(states[i])) return true;
        return false;
    }

    /**
     * @param media     a media session plays or buffers, or audio is playing when no session can be read
     * @param scene     the wake scene (or the Deck screensaver) is up
     * @param keep      a game profile KEEP or REVERT prompt shows
     * @param game      a game is in front (its sticks cannot be seen from here, so it must not dim)
     * @param prompt    another prompt that needs the picture (the PS menu or the control center is open)
     */
    static boolean busy(boolean media, boolean scene, boolean keep, boolean game, boolean prompt) {
        return media || scene || keep || game || prompt;
    }
}
