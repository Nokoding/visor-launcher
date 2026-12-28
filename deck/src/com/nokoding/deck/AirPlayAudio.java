package com.nokoding.deck;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.SystemClock;

import java.nio.ByteBuffer;

/**
 * Plays the sender's sound: AAC through MediaCodec, ALAC through MediaCodec or (when the box has no ALAC
 * decoder) already decoded to PCM by the native side. Packets land in a fixed ring on the library's audio
 * thread and one player thread takes them out, so nothing is allocated per packet.
 */
final class AirPlayAudio {
    private static final int SLOTS = 768, SLOT_BYTES = 2048, RATE = AirMeta.AUDIO_RATE;
    private static final long MAX_AHEAD_NS = 5_000_000_000L;
    private static final long IDLE_STOP_MS = 30_000;

    private final AudioManager manager;
    private final AirPlayVideo.Log log;
    private final Object lock = new Object();
    // the ring, guarded by lock
    private final byte[][] data = new byte[SLOTS][SLOT_BYTES];
    private final int[] size = new int[SLOTS], kind = new int[SLOTS];
    private final long[] due = new long[SLOTS];
    private int head, count;
    private boolean flushAsked;
    private volatile int hold;
    private Thread thread;
    private ByteBuffer shared;          // audio thread of the library only
    private volatile float gain = 1f;
    private AudioFocusRequest focus;

    AirPlayAudio(AudioManager manager, AirPlayVideo.Log log) {
        this.manager = manager;
        this.log = log;
    }

    void buffer(ByteBuffer b) {
        shared = b;
    }

    /** 2.52.1 PICTURE TIMING SMOOTH: the sound of a mirror waits as long as the picture. Heard from the next start or gap on. */
    void hold(int ms) {
        hold = ms;
    }

    void volume(float db) {
        gain = AirMath.gain(db);
        synchronized (lock) {
            lock.notifyAll();
        }
    }

    /** The library's audio thread. */
    void packet(int length, int ct, long aheadNs) {
        ByteBuffer b = shared;
        if (b == null || length <= 0 || length > SLOT_BYTES || length > b.capacity()) return;
        synchronized (lock) {
            if (count == SLOTS) {
                head = (head + 1) % SLOTS; // far behind: drop the oldest
                count--;
            }
            int at = (head + count) % SLOTS;
            b.position(0);
            b.get(data[at], 0, length);
            b.position(0);
            if (!AirMath.audioLooksRight(ct, data[at][0])) return;
            size[at] = length;
            kind[at] = ct;
            due[at] = System.nanoTime() + Math.max(0, Math.min(MAX_AHEAD_NS, aheadNs)) + hold * 1_000_000L;
            count++;
            if (thread == null) start();
            lock.notifyAll();
        }
    }

    void flush() {
        synchronized (lock) {
            head = count = 0;
            flushAsked = true;
            lock.notifyAll();
        }
    }

    /** Ends playback and frees the track and decoder. The next packet starts them again. */
    void stop() {
        Thread t;
        synchronized (lock) {
            t = thread;
            thread = null;
            head = count = 0;
            lock.notifyAll();
        }
        if (t != null) {
            try {
                t.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void start() {
        thread = new Thread("air-audio") {
            @Override
            public void run() {
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
                play(this);
            }
        };
        thread.start();
    }

    private void play(Thread me) {
        AudioTrack track = null;
        MediaCodec codec = null;
        int codecKind = -1;
        byte[] packet = new byte[SLOT_BYTES];
        byte[] pcm = new byte[16 * 1024];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        float applied = -1;
        boolean waitForDue = true;
        long pts = 0, lastPacket = SystemClock.elapsedRealtime();
        try {
            takeFocus();
            int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(attributes())
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(RATE)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(Math.max(min * 2, 16 * 1024))
                    .build();
            track.play();
            while (true) {
                int length, ct;
                synchronized (lock) {
                    if (thread != me) break;
                    if (flushAsked) {
                        flushAsked = false;
                        track.pause();
                        track.flush();
                        track.play();
                        if (codec != null) codec.flush();
                        waitForDue = true;
                    }
                    if (count == 0) {
                        if (SystemClock.elapsedRealtime() - lastPacket > IDLE_STOP_MS) {
                            thread = null;
                            break;
                        }
                        waitForDue = true; // after a gap, line up with the sender's clock again
                        lock.wait(500);
                        continue;
                    }
                    if (waitForDue) {
                        long ms = (due[head] - System.nanoTime()) / 1_000_000;
                        if (ms > 5) {
                            lock.wait(Math.min(ms, 500));
                            continue;
                        }
                        waitForDue = false;
                    }
                    length = size[head];
                    ct = kind[head];
                    System.arraycopy(data[head], 0, packet, 0, length);
                    head = (head + 1) % SLOTS;
                    count--;
                }
                lastPacket = SystemClock.elapsedRealtime();
                if (gain != applied) {
                    applied = gain;
                    track.setVolume(applied);
                }
                if (ct == AirNative.CT_PCM) {
                    track.write(packet, 0, length);
                    continue;
                }
                if (ct != codecKind) {
                    release(codec);
                    codec = null;
                    codecKind = ct;
                    codec = open(ct);
                }
                if (codec == null) continue;
                int in = codec.dequeueInputBuffer(20_000);
                if (in >= 0) {
                    ByteBuffer ib = codec.getInputBuffer(in);
                    ib.clear();
                    ib.put(packet, 0, length);
                    pts += 8000; // only the order matters
                    codec.queueInputBuffer(in, 0, length, pts, 0);
                }
                int out;
                while ((out = codec.dequeueOutputBuffer(info, in < 0 ? 10_000 : 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (out < 0) continue;
                    ByteBuffer ob = codec.getOutputBuffer(out);
                    ob.position(info.offset);
                    int left = info.size;
                    while (left > 0) {
                        int n = Math.min(left, pcm.length);
                        ob.get(pcm, 0, n);
                        track.write(pcm, 0, n);
                        left -= n;
                    }
                    codec.releaseOutputBuffer(out, false);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            log.line("audio failed: " + t.getClass().getSimpleName() + " " + t.getMessage());
        } finally {
            release(codec);
            if (track != null) track.release();
            dropFocus();
            synchronized (lock) {
                if (thread == me) thread = null;
            }
        }
    }

    private static void release(MediaCodec c) {
        if (c == null) return;
        try {
            c.stop();
        } catch (Throwable ignored) {
            // it never started
        }
        c.release();
    }

    private MediaCodec open(int ct) {
        String mime = ct == AirNative.CT_ALAC ? "audio/alac" : MediaFormat.MIMETYPE_AUDIO_AAC;
        MediaCodec c = null;
        try {
            c = MediaCodec.createDecoderByType(mime);
            MediaFormat f = MediaFormat.createAudioFormat(mime, RATE, 2);
            f.setByteBuffer("csd-0", ByteBuffer.wrap(ct == AirNative.CT_ALAC ? AirMath.alacConfig() : AirMath.aacConfig(ct)));
            c.configure(f, null, null, 0);
            c.start();
            log.line("audio decoder started, type " + ct);
            return c;
        } catch (Throwable t) {
            log.line("no audio decoder for type " + ct + ": " + t.getClass().getSimpleName());
            if (c != null) c.release();
            return null;
        }
    }

    private static AudioAttributes attributes() {
        return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();
    }

    /** So that whatever was playing on the TV pauses, and carries on after. */
    private void takeFocus() {
        if (manager == null) return;
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(attributes())
                .setOnAudioFocusChangeListener(change -> {
                })
                .build();
        manager.requestAudioFocus(focus);
    }

    private void dropFocus() {
        if (manager != null && focus != null) manager.abandonAudioFocusRequest(focus);
        focus = null;
    }
}
