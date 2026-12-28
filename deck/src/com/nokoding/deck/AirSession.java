package com.nokoding.deck;

/**
 * What the AirPlay receiver should be showing, worked out from what the sender does. No Android imports.
 * A sender opens several connections and drops them again, so only "no connections at all" ends everything.
 * The service waits a moment before it closes the screen, so a sender that reconnects does not flash.
 * 2.46: the code is not part of this. It has its own life (AirCode), because a sender closes every connection
 * while its user types it.
 */
final class AirSession {
    static final int IDLE = 0, AUDIO = 2, MIRROR = 3, VIDEO = 4;
    /** How long nothing has to be happening before the screen closes and the last app comes back. */
    static final long END_GRACE_MS = 1500;

    private int connections;
    private boolean audio, mirror, video;

    int screen() {
        if (video) return VIDEO;
        if (mirror) return MIRROR;
        if (audio) return AUDIO;
        return IDLE;
    }

    int connections() {
        return connections;
    }

    boolean busy() {
        return screen() != IDLE;
    }

    void connected() {
        connections++;
    }

    void disconnected() {
        if (connections > 0) connections--;
        if (connections == 0) clear();
    }

    void mirrorStarted() {
        mirror = true;
        video = false;
    }

    void mirrorStopped() {
        mirror = false;
    }

    /** Sound arrived. During a mirror it is the mirror's sound and changes nothing. */
    void audioArrived() {
        audio = true;
    }

    void audioStopped() {
        audio = false;
    }

    void videoStarted() {
        video = true;
        mirror = false;
    }

    void videoStopped() {
        video = false;
    }

    /** Back was pressed, the sender was dropped or the server restarted. */
    void clear() {
        audio = mirror = video = false;
    }

    void reset() {
        connections = 0;
        clear();
    }
}
