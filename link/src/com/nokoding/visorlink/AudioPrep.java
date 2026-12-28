package com.nokoding.visorlink;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * Packs, Android only: re-encodes audio to AAC in an m4a file with MediaCodec and MediaMuxer, the way AudioPlan decided.
 * Steps: MediaExtractor reads the first audio track, MediaCodec decodes it to 16 bit PCM (a raw wav track needs no decoder),
 * PcmConvert changes channels and rate, a second MediaCodec encodes AAC LC, MediaMuxer writes the m4a.
 *
 * NOT TESTED on a phone. Nothing here ran. The decisions (bitrate, length, rate) are in AudioPlan and PcmConvert, which have
 * JVM tests. Blocking: call it from a worker thread.
 */
final class AudioPrep {
    private AudioPrep() {}

    static final class Info {
        String mime = "";
        long durationMs;
        int channels = 2, sampleRate = 44100;
    }

    /** Reads the first audio track's format. Null when the file has no audio track the phone can read. */
    static Info probe(File f) {
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(f.getPath());
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat fm = ex.getTrackFormat(i);
                String mime = fm.getString(MediaFormat.KEY_MIME);
                if (mime == null || !mime.startsWith("audio/")) continue;
                Info in = new Info();
                in.mime = mime;
                if (fm.containsKey(MediaFormat.KEY_DURATION)) in.durationMs = fm.getLong(MediaFormat.KEY_DURATION) / 1000;
                if (fm.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) in.channels = fm.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                if (fm.containsKey(MediaFormat.KEY_SAMPLE_RATE)) in.sampleRate = fm.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                return in;
            }
            return null;
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            return null;
        } finally {
            ex.release();
        }
    }

    /** Decodes, converts and encodes. Returns null when it worked, else a short reason. */
    static String encode(File in, File out, AudioPlan.Decision d) {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null, enc = null;
        MediaMuxer mux = null;
        boolean muxStarted = false;
        try {
            ex.setDataSource(in.getPath());
            int track = -1;
            MediaFormat inFmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat fm = ex.getTrackFormat(i);
                String m = fm.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) { track = i; inFmt = fm; break; }
            }
            if (track < 0) return "NO AUDIO FOUND IN THIS FILE";
            ex.selectTrack(track);
            String mime = inFmt.getString(MediaFormat.KEY_MIME);
            int srcRate = inFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE) ? inFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int srcCh = inFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT) ? inFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;

            // 1. decode into one short array, at most maxSeconds of audio
            short[] pcm = new short[1 << 16];
            long n = 0;
            long limit = PcmConvert.limitSamples(d.maxSeconds, srcRate, srcCh);
            boolean raw = "audio/raw".equals(mime);
            if (!raw) {
                dec = MediaCodec.createDecoderByType(mime);
                dec.configure(inFmt, null, null, 0);
                dec.start();
            }
            ByteBuffer rawBuf = ByteBuffer.allocate(1 << 16);
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            int guard = 0;
            while (!outDone && n < limit && guard++ < 2_000_000) {
                if (raw) {
                    rawBuf.clear();
                    int got = ex.readSampleData(rawBuf, 0);
                    if (got < 0) break;
                    rawBuf.order(ByteOrder.LITTLE_ENDIAN);
                    rawBuf.limit(got);
                    rawBuf.position(0);
                    ShortBuffer sb = rawBuf.asShortBuffer();
                    int cnt = sb.remaining();
                    if (n + cnt > pcm.length) pcm = grow(pcm, n + cnt);
                    sb.get(pcm, (int) n, cnt);
                    n += cnt;
                    ex.advance();
                    continue;
                }
                if (!inDone) {
                    int ii = dec.dequeueInputBuffer(10_000);
                    if (ii >= 0) {
                        ByteBuffer b = dec.getInputBuffer(ii);
                        int got = ex.readSampleData(b, 0);
                        if (got < 0) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(ii, 0, got, ex.getSampleTime(), 0);
                            ex.advance();
                        }
                    }
                }
                int oi = dec.dequeueOutputBuffer(info, 10_000);
                if (oi >= 0) {
                    ByteBuffer ob = dec.getOutputBuffer(oi);
                    if (ob != null && info.size > 0) {
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ShortBuffer sb = ob.order(ByteOrder.nativeOrder()).asShortBuffer();
                        int cnt = sb.remaining();
                        if (n + cnt > pcm.length) pcm = grow(pcm, n + cnt);
                        sb.get(pcm, (int) n, cnt);
                        n += cnt;
                    }
                    dec.releaseOutputBuffer(oi, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) srcCh = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    limit = PcmConvert.limitSamples(d.maxSeconds, srcRate, srcCh);
                }
            }
            if (n <= 0) return "COULD NOT READ THE AUDIO";
            if (n > limit) n = limit;
            short[] src = new short[(int) n];
            System.arraycopy(pcm, 0, src, 0, (int) n);
            short[] conv = PcmConvert.convert(src, srcCh, d.channels, srcRate, d.sampleRate);
            if (conv.length == 0) return "COULD NOT CONVERT THE AUDIO";

            // 2. encode AAC LC and write the m4a
            MediaFormat outFmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, d.sampleRate, d.channels);
            outFmt.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
            outFmt.setInteger(MediaFormat.KEY_BIT_RATE, d.bitrate);
            outFmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 << 15);
            enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
            enc.configure(outFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            enc.start();
            if (out.exists() && !out.delete()) return "COULD NOT WRITE THE FILE";
            mux = new MediaMuxer(out.getPath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int muxTrack = -1;
            int pos = 0;
            boolean sentEos = false, encDone = false;
            MediaCodec.BufferInfo ei = new MediaCodec.BufferInfo();
            guard = 0;
            while (!encDone && guard++ < 2_000_000) {
                if (!sentEos) {
                    int ii = enc.dequeueInputBuffer(10_000);
                    if (ii >= 0) {
                        ByteBuffer b = enc.getInputBuffer(ii);
                        b.clear();
                        int room = b.capacity() / 2;
                        int take = Math.min(room, conv.length - pos);
                        long pts = (long) (pos / d.channels) * 1_000_000L / d.sampleRate;
                        if (take <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            sentEos = true;
                        } else {
                            b.order(ByteOrder.nativeOrder()).asShortBuffer().put(conv, pos, take);
                            enc.queueInputBuffer(ii, 0, take * 2, pts, 0);
                            pos += take;
                        }
                    }
                }
                int oi = enc.dequeueOutputBuffer(ei, 10_000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    muxTrack = mux.addTrack(enc.getOutputFormat());
                    mux.start();
                    muxStarted = true;
                } else if (oi >= 0) {
                    ByteBuffer ob = enc.getOutputBuffer(oi);
                    if ((ei.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) ei.size = 0;
                    if (ei.size > 0 && muxStarted && ob != null) {
                        ob.position(ei.offset);
                        ob.limit(ei.offset + ei.size);
                        mux.writeSampleData(muxTrack, ob, ei);
                    }
                    enc.releaseOutputBuffer(oi, false);
                    if ((ei.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) encDone = true;
                }
            }
            if (!muxStarted) return "THE ENCODER GAVE NO AUDIO";
            return null;
        } catch (IOException e) {
            return "COULD NOT CONVERT THIS AUDIO FILE";
        } catch (RuntimeException e) {
            return "COULD NOT CONVERT THIS AUDIO FILE";
        } finally {
            try { if (dec != null) { dec.stop(); dec.release(); } } catch (RuntimeException ignored) { /* already gone */ }
            try { if (enc != null) { enc.stop(); enc.release(); } } catch (RuntimeException ignored) { /* already gone */ }
            try { if (mux != null) { if (muxStarted) mux.stop(); mux.release(); } } catch (RuntimeException ignored) { /* already gone */ }
            ex.release();
        }
    }

    private static short[] grow(short[] a, long need) {
        long size = a.length;
        while (size < need) size *= 2;
        short[] b = new short[(int) size];
        System.arraycopy(a, 0, b, 0, a.length);
        return b;
    }
}
