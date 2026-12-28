package com.nokoding.visorlink;

/**
 * Packs: what to do with one audio file before it goes to the TV. Pure Java, so the numbers are tested. The MediaCodec
 * work that carries it out is in AudioPrep (Android only).
 *
 * Under the size threshold and already wav, ogg, mp3 or m4a: send as it is. Anything else is re-encoded to AAC in an m4a
 * file with the length cut to the slot's limit. The bitrate aims at the target size, clamped to the min and max. With the
 * length limits the aim is above the max, so the max is what is used. If the estimate is still over the TV cap, REFUSE.
 */
final class AudioPlan {
    private AudioPlan() {}

    static final int COPY = 0, ENCODE = 1, REFUSE = 2;

    static final class Decision {
        int action;
        int bitrate, channels, sampleRate, maxSeconds;
        long estimate;
        String why = "";
    }

    static Decision decide(boolean call, String ext, long bytes, long durationMs, int channels, int sampleRate) {
        Decision d = new Decision();
        long asIs = call ? PackLimits.CALL_AS_IS : PackLimits.SOUND_AS_IS;
        long target = call ? PackLimits.CALL_TARGET : PackLimits.SOUND_TARGET;
        long cap = call ? PackLimits.CAP_CALL : PackLimits.CAP_SOUND;
        d.maxSeconds = call ? PackLimits.CALL_MAX_SECONDS : PackLimits.EVENT_MAX_SECONDS;
        boolean okExt = false;
        for (String e : PackLimits.SOUND_EXTS) if (e.equals(ext)) okExt = true;
        if (okExt && bytes > 0 && bytes <= asIs) {
            d.action = COPY;
            d.estimate = bytes;
            return d;
        }
        d.action = ENCODE;
        d.channels = channels >= 2 ? 2 : 1;
        d.sampleRate = sampleRate <= 0 || sampleRate > PackLimits.MAX_SAMPLE_RATE ? PackLimits.MAX_SAMPLE_RATE : sampleRate;
        double secs = durationMs <= 0 ? d.maxSeconds : Math.min(durationMs / 1000.0, d.maxSeconds);
        if (secs < 0.05) secs = 0.05;
        int min = d.channels == 2 ? PackLimits.BR_MIN_STEREO : PackLimits.BR_MIN_MONO;
        int max = d.channels == 2 ? PackLimits.BR_MAX_STEREO : PackLimits.BR_MAX_MONO;
        long want = (long) (target * 8 / secs);
        d.bitrate = (int) Math.max(min, Math.min(max, want));
        d.estimate = (long) (d.bitrate * secs / 8 * 1.05) + 2048;   // a little for the container
        if (d.estimate > cap) {
            d.action = REFUSE;
            d.why = "TOO LONG TO FIT, EVEN AT THE LOWEST QUALITY";
        }
        return d;
    }
}
