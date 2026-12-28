package com.nokoding.deck;

import android.graphics.SurfaceTexture;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Decodes the mirrored screen (H.264 or H.265) straight onto a Surface. Frames arrive on the library's mirror
 * thread. Until the screen is on show the decoder draws into an unseen surface, so the first frame, the only
 * complete picture a sender is sure to send, is never lost. Nothing is allocated per frame.
 */
final class AirPlayVideo {
    interface Log {
        void line(String text);
    }

    /** 2.46: told the shape of the decoded picture, on the decoder's thread, when its first frame is out. */
    interface Shape {
        void shape(int width, int height);
    }

    private static final int MAX_INPUT = 1 << 20;
    private static final long WAIT_STEP_MS = 100, WAIT_MAX_MS = 3000;

    private final Object lock = new Object();
    private final Log log;
    private final ArrayBlockingQueue<Integer> free = new ArrayBlockingQueue<Integer>(64);
    private final int maxWidth, maxHeight;
    private ByteBuffer shared;          // mirror thread only
    private MediaCodec codec;           // guarded by lock
    private HandlerThread thread;
    private SurfaceTexture hiddenTexture;
    private Surface hidden, screen;
    private boolean h265Running;
    private volatile boolean open = true;
    private boolean needKey = true;     // mirror thread only
    /** 2.48: frames put on the visible surface, so a look for movement is only taken after a new one. */
    private volatile int shown;
    private int width, height;
    private final Shape listener;
    private int[] shapeNext;            // guarded by lock: the new shape, until a frame of it is out
    private boolean quick;
    private CastPacer pacer;            // guarded by lock: null means PICTURE TIMING QUICK
    /** 2.51.1: when each picture went into the decoder, to see how long it keeps them. Guarded by lock. */
    private final long[] inPts = new long[64], inAt = new long[64];
    private int inNext, delayed;
    private long delaySum, delayMost;
    private boolean adaptive;           // guarded by lock: the decoder takes a new size in place

    AirPlayVideo(int maxWidth, int maxHeight, Log log, Shape listener) {
        this.listener = listener;
        this.maxWidth = maxWidth;
        this.maxHeight = maxHeight;
        this.log = log;
        width = maxWidth;
        height = maxHeight;
    }

    int shown() {
        return shown;
    }

    void buffer(ByteBuffer b) {
        shared = b;
    }

    /** 2.51.1 Miracast: also use the settings of the chip makers that make a decoder give pictures out at once. */
    void quick() {
        quick = true;
    }

    /** 2.52 Miracast: PICTURE TIMING SMOOTH on or off, at any time. */
    void smooth(boolean on) {
        synchronized (lock) {
            if (on != (pacer != null)) pacer = on ? new CastPacer() : null;
        }
    }

    /** {late, skipped} since the last call, or null with QUICK. */
    int[] paced() {
        synchronized (lock) {
            return pacer == null ? null : new int[] {pacer.takeLate(), pacer.takeSkipped()};
        }
    }

    /** The decoder's delay since the last call: average and worst in ms, and how many pictures came out. */
    int[] delay() {
        synchronized (lock) {
            int[] r = {delayed == 0 ? 0 : (int) (delaySum / delayed), (int) delayMost, delayed};
            delayed = 0;
            delaySum = delayMost = 0;
            return r;
        }
    }

    private void out(long ptsUs) {
        for (int i = 0; i < inPts.length; i++) {
            if (inPts[i] != ptsUs || inAt[i] == 0) continue;
            long ms = android.os.SystemClock.uptimeMillis() - inAt[i];
            inAt[i] = 0;
            delayed++;
            delaySum += ms;
            delayMost = Math.max(delayMost, ms);
            return;
        }
    }

    void size(int w, int h) {
        synchronized (lock) {
            if (w > 0 && h > 0) {
                // a decoder that cannot change size in place starts again at the keyframe that follows
                if (codec != null && !adaptive && AirMath.reshaped(width, height, w, h)) {
                    log.line("video decoder restarting for " + w + "x" + h);
                    releaseLocked();
                }
                width = w;
                height = h;
            }
        }
    }

    /** The visible surface, or null when it goes away. */
    void surface(Surface s) {
        synchronized (lock) {
            screen = s;
            if (codec == null) return;
            try {
                codec.setOutputSurface(s != null && s.isValid() ? s : hidden);
            } catch (Throwable t) {
                log.line("video surface change failed: " + t.getClass().getSimpleName());
                releaseLocked();
            }
        }
    }

    /** Mirror thread. The packet sits at the start of the shared buffer. */
    void frame(int length, boolean h265, long ptsUs) {
        ByteBuffer data = shared;
        if (!open || data == null || length > data.capacity()) return;
        MediaCodec c;
        synchronized (lock) {
            if (codec != null && h265Running != h265) releaseLocked();
            if (codec == null) {
                needKey = true;
                if (!AirMath.isKeyframe(data, length, h265) || !startLocked(h265)) return;
            }
            c = codec;
        }
        if (needKey && !AirMath.isKeyframe(data, length, h265)) return;
        try {
            Integer index = null;
            // waiting here slows the sender down, which is better than losing a frame the next ones build on
            for (long waited = 0; open && index == null && waited < WAIT_MAX_MS; waited += WAIT_STEP_MS) {
                index = free.poll(WAIT_STEP_MS, TimeUnit.MILLISECONDS);
            }
            synchronized (lock) {
                if (codec != c) return;
                if (index == null) {
                    log.line("video decoder stalled, restarting it");
                    releaseLocked();
                    return;
                }
                ByteBuffer in = c.getInputBuffer(index);
                if (in == null || length > in.capacity()) {
                    c.queueInputBuffer(index, 0, 0, ptsUs, 0);
                    needKey = true;
                    return;
                }
                in.clear();
                data.position(0);
                data.limit(length);
                in.put(data);
                data.clear();
                inPts[inNext] = ptsUs;
                inAt[inNext] = android.os.SystemClock.uptimeMillis();
                inNext = (inNext + 1) % inPts.length;
                c.queueInputBuffer(index, 0, length, ptsUs, 0);
                needKey = false;
            }
        } catch (Throwable t) {
            log.line("video decode failed: " + t.getClass().getSimpleName());
            synchronized (lock) {
                if (codec == c) releaseLocked();
            }
        }
    }

    private boolean startLocked(boolean h265) {
        String mime = h265 ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
        MediaCodec c = null;
        try {
            if (thread == null) {
                thread = new HandlerThread("air-video", android.os.Process.THREAD_PRIORITY_DISPLAY);
                thread.start();
                hiddenTexture = new SurfaceTexture(false);
                hidden = new Surface(hiddenTexture);
            }
            c = MediaCodec.createDecoderByType(mime);
            final MediaCodec mine = c;
            c.setCallback(new MediaCodec.Callback() {
                @Override
                public void onInputBufferAvailable(MediaCodec mc, int index) {
                    synchronized (lock) {
                        if (codec == mine) free.offer(index);
                    }
                }

                @Override
                public void onOutputBufferAvailable(MediaCodec mc, int index, MediaCodec.BufferInfo info) {
                    synchronized (lock) {
                        if (codec != mine) return;
                        out(info.presentationTimeUs);
                        try {
                            boolean show = screen != null && info.size > 0;
                            if (show && pacer != null) {
                                long at = pacer.schedule(info.presentationTimeUs, System.nanoTime());
                                show = at != CastPacer.SKIP;
                                if (show) mc.releaseOutputBuffer(index, at);
                                else mc.releaseOutputBuffer(index, false);
                            } else {
                                mc.releaseOutputBuffer(index, show);
                            }
                            if (show) shown = (shown + 1) & 0x7FFFFFFF;
                        } catch (Throwable ignored) {
                            // the codec is on its way out
                        }
                        if (shapeNext != null && info.size > 0 && listener != null) {
                            listener.shape(shapeNext[0], shapeNext[1]);
                            shapeNext = null;
                        }
                    }
                }

                @Override
                public void onError(MediaCodec mc, MediaCodec.CodecException e) {
                    log.line("video decoder error: " + e.getDiagnosticInfo());
                    synchronized (lock) {
                        if (codec == mine) releaseLocked();
                    }
                }

                @Override
                public void onOutputFormatChanged(MediaCodec mc, MediaFormat format) {
                    synchronized (lock) {
                        if (codec != mine) return;     // a late word from a released decoder
                        shapeNext = AirMath.shape(number(format, MediaFormat.KEY_WIDTH), number(format, MediaFormat.KEY_HEIGHT),
                                number(format, "crop-left"), number(format, "crop-right"),
                                number(format, "crop-top"), number(format, "crop-bottom"));
                    }
                }
            }, new Handler(thread.getLooper()));
            MediaFormat f = format(mime, width, height, maxWidth, maxHeight);
            free.clear();
            if (pacer != null) pacer = new CastPacer(); // a new session has its own clock
            adaptive = c.getCodecInfo().getCapabilitiesForType(mime)
                    .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_AdaptivePlayback);
            String how = quick ? quicken(c, f, mime) : "";
            Surface to = screen != null && screen.isValid() ? screen : hidden;
            try {
                c.configure(f, to, null, 0);
            } catch (RuntimeException refused) {
                if (how.isEmpty()) throw refused;
                log.line("the decoder refused the low delay settings");
                quick = false;
                c.release();
                return startLocked(h265);
            }
            codec = c;
            h265Running = h265;
            c.start();
            log.line("video decoder started " + mime + " " + width + "x" + height + how);
            return true;
        } catch (Throwable t) {
            log.line("no video decoder for " + mime + ": " + t.getClass().getSimpleName());
            codec = null;
            if (c != null) c.release();
            return false;
        }
    }

    /** 2.52: the format a cast's decoder is set up with. CAST CHECK uses it too. */
    static MediaFormat format(String mime, int width, int height, int maxWidth, int maxHeight) {
        MediaFormat f = MediaFormat.createVideoFormat(mime, width, height);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MAX_INPUT);
        // the larger side both ways, so a turned (portrait) picture fits as well as a landscape one
        f.setInteger(MediaFormat.KEY_MAX_WIDTH, Math.max(maxWidth, maxHeight));
        f.setInteger(MediaFormat.KEY_MAX_HEIGHT, Math.max(maxWidth, maxHeight));
        if (Build.VERSION.SDK_INT >= 30) f.setInteger(MediaFormat.KEY_LOW_LATENCY, 1);
        return f;
    }

    /** Asks for low delay the way this decoder knows. Returns what it did, for the log. */
    static String quicken(MediaCodec c, MediaFormat f, String mime) {
        String name = c.getName();
        f.setInteger(MediaFormat.KEY_PRIORITY, 0); // real time
        if (Build.VERSION.SDK_INT >= 30 && c.getCodecInfo().getCapabilitiesForType(mime)
                .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) return ", " + name + ", low delay";
        f.setInteger("vdec-lowlatency", 1);
        String own = "vendor.low-latency.enable";
        boolean has = Build.VERSION.SDK_INT >= 31 && c.getSupportedVendorParameters().contains(own);
        if (has) f.setInteger(own, 1);
        return ", " + name + (has ? ", its own low delay" : ", no low delay mode of its own");
    }

    private static int number(MediaFormat f, String key) {
        return f.containsKey(key) ? f.getInteger(key) : -1;
    }

    private void releaseLocked() {
        MediaCodec c = codec;
        codec = null;
        shapeNext = null;
        free.clear();
        if (c == null) return;
        try {
            c.stop();
        } catch (Throwable ignored) {
            // already broken
        }
        c.release();
    }

    /** Ends this stream's decoder. The object can be used again for the next one. */
    void stop() {
        synchronized (lock) {
            releaseLocked();
        }
    }

    void destroy() {
        open = false;
        synchronized (lock) {
            releaseLocked();
            screen = null;
            if (hidden != null) hidden.release();
            if (hiddenTexture != null) hiddenTexture.release();
            hidden = null;
            hiddenTexture = null;
            if (thread != null) thread.quitSafely();
            thread = null;
        }
    }
}
