package com.nokoding.deck;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/** Runs the real native server on a PC and prints what the callbacks receive, for client.py. */
public final class AirHostBridge implements AirNative.Callbacks {
    private final Set<String> registered = new HashSet<String>();
    private ByteBuffer audio;

    private static synchronized void say(String line) {
        System.out.println("EV " + line);
        System.out.flush();
    }

    public static void run(String[] args) throws Exception {
        boolean pin = args.length > 1 && args[1].equals("pin");
        AirNative.load();
        AirHostBridge b = new AirHostBridge();
        byte[] hw = { 2, 0x11, 0x22, 0x33, 0x44, 0x55 };
        int port = AirNative.start(b, "Deck Test".getBytes(StandardCharsets.UTF_8), hw,
                args[0] + "/pairing.key", pin, 1280, 720, 30, 250000, false, true,
                System.getenv("AIR_DEBUG") != null);
        say("port " + port);
        say("txt-raop " + new String(AirNative.txt(false), StandardCharsets.ISO_8859_1).replaceAll("[\\x00-\\x1f\\x7f-\\uffff]", "|"));
        say("txt-airplay " + new String(AirNative.txt(true), StandardCharsets.ISO_8859_1).replaceAll("[\\x00-\\x1f\\x7f-\\uffff]", "|"));
        // an uncompressed ("escape") ALAC frame of two sample frames
        byte[] pcm = new byte[1408];
        int n = AirNative.alacDecode(alacFrame(2, 2, new int[] { 1000, -1000, 32767, -32768 }), pcm);
        say("alac " + n + " " + sample(pcm, 0) + " " + sample(pcm, 1) + " " + sample(pcm, 2) + " " + sample(pcm, 3));
        // a frame that claims to be longer than the decoder's buffers must be refused (CVE-2021-0674)
        say("alac-long " + AirNative.alacDecode(alacFrame(100000, 2, new int[] { 1, 2, 3, 4 }), pcm));

        BufferedReader in = new BufferedReader(new InputStreamReader(System.in));
        String line;
        while ((line = in.readLine()) != null) {
            String[] w = line.split(" ");
            if (w[0].equals("quit")) break;
            if (w[0].equals("reset")) {
                AirNative.reset();
                say("reset-done");
            }
            if (w[0].equals("hls")) {
                AirNative.hlsState(Double.parseDouble(w[1]), Double.parseDouble(w[2]), Float.parseFloat(w[3]),
                        0, Double.parseDouble(w[1]), false, false, w[4].equals("1"));
                say("hls-set");
            }
        }
        AirNative.stop();
        say("stopped");
    }

    private static int sample(byte[] p, int i) {
        return (short) ((p[2 * i] & 255) | (p[2 * i + 1] << 8));
    }

    /** ALAC channel pair element, escape coded, with an explicit frame count. */
    private static byte[] alacFrame(int count, int inBuffer, int[] samples) {
        byte[] out = new byte[64];
        int[] at = { 0 };
        bits(out, at, 1, 3);        // ID_CPE
        bits(out, at, 0, 4);        // element instance
        bits(out, at, 0, 12);       // unused header
        bits(out, at, 9, 4);        // partial frame, no shift, escape
        bits(out, at, count >>> 16, 16);
        bits(out, at, count & 0xffff, 16);
        for (int s : samples) bits(out, at, s & 0xffff, 16);
        bits(out, at, 7, 3);        // ID_END
        return java.util.Arrays.copyOf(out, (at[0] + 7) / 8);
    }

    private static void bits(byte[] out, int[] at, int value, int n) {
        for (int i = n - 1; i >= 0; i--, at[0]++) {
            if (((value >>> i) & 1) != 0) out[at[0] >> 3] |= (byte) (0x80 >>> (at[0] & 7));
        }
    }

    public void onLog(int level, String message) {
        if (level <= 4 || System.getenv("AIR_DEBUG") != null) say("log " + level + " " + message);
    }
    public void onConnect() { say("connect"); }
    public void onDisconnect() { say("disconnect"); }
    public void onClient(String name, String model) { say("client " + name + " / " + model); }
    public void onPin(String pin) { say("pin " + pin); }
    public boolean isRegistered(String k) { say("isRegistered " + registered.contains(k)); return registered.contains(k); }
    public void onRegister(String k) { registered.add(k); say("register " + k); }
    public void onFeedback() { say("feedback"); }
    public void onReset(int reason) { say("reset " + reason); }
    public void onVideoReset(int kind) { say("videoReset " + kind); }
    public void onVideoSize(boolean h265, int sw, int sh, int w, int h) { say("videoSize " + w + " " + h); }
    public void onVideoBuffer(ByteBuffer b) { say("videoBuffer " + b.capacity()); }
    public void onVideo(int length, boolean h265, long ptsUs) { say("video " + length); }
    public void onVideoPause() { say("videoPause"); }
    public void onVideoResume() { say("videoResume"); }
    public void onVideoFlush() { }
    public void onMirrorRunning(boolean running) { say("mirrorRunning " + running); }
    public void onAudioBuffer(ByteBuffer b) { audio = b; say("audioBuffer " + b.capacity()); }
    public void onAudioFormat(int ct, int spf, boolean screen, boolean media) { say("audioFormat " + ct + " " + spf); }
    public void onAudio(int length, int ct, long aheadNs) { say("audio " + length + " " + ct); }
    public void onAudioFlush() { say("audioFlush"); }
    public void onVolume(float db) { say("volume " + db); }
    public double clientVolume() { return -12.5; }
    public void onMetadata(byte[] d) { say("metadata " + d.length); }
    public void onCover(byte[] d) { say("cover " + d.length); }
    public void onCoverStop() { }
    public void onProgress(long s, long c, long e) { say("progress " + s + " " + c + " " + e); }
    public void onPlay(String url, float start) { say("play " + url + " " + start); }
    public void onSeek(float s) { say("seek " + s); }
    public void onRate(float r) { say("rate " + r); }
    public void onStop() { say("stop"); }
}
