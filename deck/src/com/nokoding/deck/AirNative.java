package com.nokoding.deck;

import java.nio.ByteBuffer;

/**
 * The door to libdeckair.so, the native half of the AirPlay receiver (deck/native).
 * Plain Java on purpose: deck/native/test runs it on a normal JVM.
 * The native code finds these names by text, so R8 must keep them (proguard-rules.pro).
 */
final class AirNative {
    private AirNative() {
    }

    /** Video reset kinds, as UxPlay's reset_type_t numbers them. */
    static final int RESET_NOHOLD = 0, RESET_RTP_SHUTDOWN = 1, RESET_HLS_SHUTDOWN = 2,
            RESET_HLS_EOS = 3, RESET_ON_VIDEO_PLAY = 4, RESET_RTP_TO_HLS = 5;

    /** Audio kinds, as AirPlay numbers them. PCM is what our own ALAC decoder hands over. */
    static final int CT_PCM = 0, CT_ALAC = 2, CT_AAC_LC = 4, CT_AAC_ELD = 8;

    /** Everything comes in on the library's own threads, never on the main thread. */
    interface Callbacks {
        void onLog(int level, String message);
        void onConnect();
        void onDisconnect();
        void onClient(String name, String model);
        void onPin(String pin);
        boolean isRegistered(String publicKey);
        void onRegister(String publicKey);
        void onFeedback();
        void onReset(int reason);
        void onVideoReset(int kind);
        void onVideoSize(boolean h265, int sourceWidth, int sourceHeight, int width, int height);
        /** The one buffer video arrives in. A new one replaces the old when a frame outgrows it. */
        void onVideoBuffer(ByteBuffer buffer);
        void onVideo(int length, boolean h265, long ptsUs);
        void onVideoPause();
        void onVideoResume();
        void onVideoFlush();
        void onMirrorRunning(boolean running);
        void onAudioBuffer(ByteBuffer buffer);
        void onAudioFormat(int ct, int samplesPerFrame, boolean usingScreen, boolean isMedia);
        /** aheadNs is how long from now this packet is meant to be heard. */
        void onAudio(int length, int ct, long aheadNs);
        void onAudioFlush();
        void onVolume(float db);
        double clientVolume();
        void onMetadata(byte[] dmap);
        void onCover(byte[] image);
        void onCoverStop();
        void onProgress(long start, long current, long end);
        void onPlay(String url, float startSeconds);
        void onSeek(float seconds);
        void onRate(float rate);
        void onStop();
    }

    static void load() {
        System.loadLibrary("deckair");
    }

    /**
     * Starts listening. name is UTF-8, hw is 6 bytes, pin true shows a code on the TV.
     * Returns the port, or a negative number when it could not start.
     */
    static int start(Callbacks callbacks, byte[] name, byte[] hw, String keyFile, boolean pin,
                     int width, int height, int fps, int audioDelayUs, boolean h265,
                     boolean decodeAlac, boolean debugLog) {
        return start(callbacks, name, hw, deviceId(hw), keyFile, pin ? 1 : 0, width, height, fps,
                audioDelayUs, h265, decodeAlac, debugLog ? 7 : 6);
    }

    static String deviceId(byte[] hw) {
        StringBuilder s = new StringBuilder();
        for (byte b : hw) {
            if (s.length() > 0) s.append(':');
            s.append(Character.forDigit((b >> 4) & 15, 16)).append(Character.forDigit(b & 15, 16));
        }
        return s.toString().toUpperCase(java.util.Locale.ROOT);
    }

    private static native int start(Callbacks callbacks, byte[] name, byte[] hw, String deviceId,
                                    String keyFile, int pin, int width, int height, int fps,
                                    int audioDelayUs, boolean h265, boolean decodeAlac, int logLevel);

    static native void stop();

    /** Drops every client and listens again. Not from inside a callback. */
    static native void reset();

    /** The TXT record to advertise: length prefixed "key=value" entries. */
    static native byte[] txt(boolean airplay);

    static native void hlsState(double duration, double position, float rate, double seekStart,
                                double seekDuration, boolean bufferEmpty, boolean bufferFull,
                                boolean finished);

    static native int alacDecode(byte[] packet, byte[] pcm);
}
