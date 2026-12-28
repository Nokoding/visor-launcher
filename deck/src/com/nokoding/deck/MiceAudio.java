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
 * Plays Miracast's sound: LPCM straight into an AudioTrack, AAC through MediaCodec first. Packets land in a small
 * fixed ring from the network thread and one player thread takes them out. When it falls behind, the oldest go:
 * a screen mirror wants little delay more than every sample.
 */
final class MiceAudio {
    private static final int SLOTS = 64, SLOT_BYTES = 8192;
    /** 2.51.1: more sound than this waiting is thrown away down to the second number. It was up to half a second. */
    static final int MOST_MS = 160, LEFT_MS = 60;

    private final AudioManager manager;
    private final AirPlayVideo.Log log;
    private final Object lock = new Object();
    private final byte[][] data = new byte[SLOTS][SLOT_BYTES];
    private final int[] size = new int[SLOTS];
    /** 2.52 SMOOTH: each packet waits this long before it is played, like the picture. 0 is QUICK. */
    private final long[] came = new long[SLOTS];
    private int hold;
    private int head, count, queued;
    private boolean pcm;
    private int rate = 48000;
    private Thread thread;
    private AudioFocusRequest focus;

    MiceAudio(AudioManager manager, AirPlayVideo.Log log) {
        this.manager = manager;
        this.log = log;
    }

    void hold(int ms) {
        synchronized (lock) {
            hold = ms;
            lock.notifyAll();
        }
    }

    /** Network thread. */
    void packet(boolean isPcm, int sampleRate, byte[] b, int offset, int length) {
        synchronized (lock) {
            pcm = isPcm;
            rate = sampleRate;
            while (length > 0) {
                int n = Math.min(length, SLOT_BYTES);
                if (count >= SLOTS || waiting() > MOST_MS + hold) {
                    while (count > 1 && (count >= SLOTS || waiting() > LEFT_MS + hold)) {
                        queued -= size[head];
                        head = (head + 1) % SLOTS;
                        count--;
                    }
                }
                int at = (head + count) % SLOTS;
                System.arraycopy(b, offset, data[at], 0, n);
                size[at] = n;
                came[at] = SystemClock.uptimeMillis();
                queued += n;
                count++;
                offset += n;
                length -= n;
            }
            if (thread == null) start();
            lock.notifyAll();
        }
    }

    /** How long the waiting sound plays, in ms. An AAC frame is 1024 samples. Under the lock. */
    private long waiting() {
        return pcm ? queued * 250L / Math.max(1, rate) : count * 1024000L / Math.max(1, rate);
    }

    void stop() {
        Thread t;
        synchronized (lock) {
            t = thread;
            thread = null;
            head = count = queued = 0;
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
        thread = new Thread("mice-audio") {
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
        byte[] packet = new byte[SLOT_BYTES], out = new byte[16 * 1024];
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long pts = 0;
        try {
            boolean raw;
            int hz;
            synchronized (lock) {
                raw = pcm;
                hz = rate;
            }
            AudioAttributes use = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build();
            if (manager != null) {
                focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(use)
                        .setOnAudioFocusChangeListener(change -> {
                        }).build();
                manager.requestAudioFocus(focus);
            }
            int min = AudioTrack.getMinBufferSize(hz, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(use)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(hz).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(Math.max(min * 2, 16 * 1024))
                    .build();
            track.play();
            if (!raw) {
                codec = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
                MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, hz, 2);
                f.setInteger(MediaFormat.KEY_IS_ADTS, 1);
                f.setByteBuffer("csd-0", ByteBuffer.wrap(new byte[] { 0x11, (byte) 0x90 })); // AAC LC 48 kHz stereo
                codec.configure(f, null, null, 0);
                codec.start();
            }
            while (true) {
                int length;
                synchronized (lock) {
                    if (thread != me) break;
                    if (count == 0) {
                        lock.wait(500);
                        continue;
                    }
                    if (hold > 0) {
                        long wait = came[head] + hold - SystemClock.uptimeMillis();
                        if (wait > 0) {
                            lock.wait(wait);
                            continue;
                        }
                    }
                    length = size[head];
                    queued -= length;
                    System.arraycopy(data[head], 0, packet, 0, length);
                    head = (head + 1) % SLOTS;
                    count--;
                }
                if (codec == null) {
                    track.write(packet, 0, length);
                    continue;
                }
                int in = codec.dequeueInputBuffer(20_000);
                if (in >= 0) {
                    ByteBuffer ib = codec.getInputBuffer(in);
                    ib.clear();
                    ib.put(packet, 0, length);
                    pts += 21333; // only the order matters
                    codec.queueInputBuffer(in, 0, length, pts, 0);
                }
                int o;
                while ((o = codec.dequeueOutputBuffer(info, in < 0 ? 10_000 : 0)) != MediaCodec.INFO_TRY_AGAIN_LATER) {
                    if (o < 0) continue;
                    ByteBuffer ob = codec.getOutputBuffer(o);
                    ob.position(info.offset);
                    int left = info.size;
                    while (left > 0) {
                        int n = Math.min(left, out.length);
                        ob.get(out, 0, n);
                        track.write(out, 0, n);
                        left -= n;
                    }
                    codec.releaseOutputBuffer(o, false);
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            log.line("MIRACAST audio failed: " + t.getClass().getSimpleName() + " " + t.getMessage());
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Throwable ignored) {
                    // it never started
                }
                codec.release();
            }
            if (track != null) track.release();
            if (manager != null && focus != null) manager.abandonAudioFocusRequest(focus);
            focus = null;
            synchronized (lock) {
                if (thread == me) thread = null;
            }
        }
    }
}
