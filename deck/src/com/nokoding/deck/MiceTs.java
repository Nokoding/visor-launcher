package com.nokoding.deck;

/**
 * Takes RTP packets apart: the RTP header, the MPEG transport stream packets inside (PAT, PMT, PES) and out come
 * whole H.264 access units and audio frames. Everything is assembled in buffers made once, so nothing is allocated
 * per packet. A lost packet drops the picture it belonged to and says so. No Android imports.
 */
final class MiceTs {
    interface Sink {
        /** One Annex B access unit at the start of data. The array is reused: copy before returning. */
        void video(byte[] data, int length, long ptsUs);

        /** One AAC frame with its ADTS header, or a run of little endian 16 bit stereo PCM. */
        void audio(boolean pcm, byte[] data, int offset, int length);

        /** Packets went missing, so the pictures that follow may be broken until the next key picture. */
        void lost();
    }

    static final int TS = 188, VIDEO_MAX = 1 << 20, AUDIO_MAX = 64 * 1024;
    private static final int H264 = 0x1b, AAC = 0x0f, LPCM = 0x83;

    private final Sink sink;
    private int pmtPid = -1, videoPid = -1, audioPid = -1;
    private boolean audioPcm;
    private int expectedSeq = -1;
    private final Pes video = new Pes(VIDEO_MAX), audio = new Pes(AUDIO_MAX);

    private static final class Pes {
        final byte[] data;
        int have, want, counter = -1;
        boolean open;
        long ptsUs;

        Pes(int size) {
            data = new byte[size];
        }
    }

    MiceTs(Sink sink) {
        this.sink = sink;
    }

    /** One UDP datagram. */
    void rtp(byte[] p, int length) {
        if (length < 12 || (p[0] & 0xC0) != 0x80) return;
        int head = 12 + 4 * (p[0] & 15);
        if ((p[0] & 0x10) != 0) {
            if (head + 4 > length) return;
            head += 4 + 4 * (((p[head + 2] & 255) << 8) | (p[head + 3] & 255));
        }
        int end = length;
        if ((p[0] & 0x20) != 0) end -= p[length - 1] & 255;
        int seq = ((p[2] & 255) << 8) | (p[3] & 255);
        if (expectedSeq >= 0 && seq != expectedSeq) {
            int ahead = (seq - expectedSeq) & 0xFFFF;
            if (ahead >= 0x8000) return; // late or a duplicate
            drop();
        }
        expectedSeq = (seq + 1) & 0xFFFF;
        for (int at = head; at + TS <= end; at += TS) packet(p, at);
    }

    private void drop() {
        video.open = audio.open = false;
        video.counter = audio.counter = -1;
        sink.lost();
    }

    private void packet(byte[] p, int at) {
        if (p[at] != 0x47) return;
        boolean start = (p[at + 1] & 0x40) != 0;
        int pid = ((p[at + 1] & 0x1F) << 8) | (p[at + 2] & 255);
        int control = (p[at + 3] >> 4) & 3, counter = p[at + 3] & 15;
        if ((control & 1) == 0) return; // no payload
        int from = at + 4, end = at + TS;
        if ((control & 2) != 0) from += 1 + (p[from] & 255);
        if (from >= end) return;
        if (pid == 0) {
            if (start) pat(p, from, end);
        } else if (pid == pmtPid) {
            if (start) pmt(p, from, end);
        } else if (pid == videoPid) {
            pes(video, p, from, end, start, counter, true);
        } else if (pid == audioPid) {
            pes(audio, p, from, end, start, counter, false);
        }
    }

    /** The section after the pointer field: returns where it starts, or -1. */
    private static int section(byte[] p, int from, int end, int table) {
        int at = from + 1 + (p[from] & 255);
        return at + 8 <= end && (p[at] & 255) == table ? at : -1;
    }

    private static int sectionEnd(byte[] p, int at, int end) {
        return Math.min(end, at + 3 + (((p[at + 1] & 15) << 8) | (p[at + 2] & 255)) - 4); // without the CRC
    }

    private void pat(byte[] p, int from, int end) {
        int at = section(p, from, end, 0);
        if (at < 0) return;
        int stop = sectionEnd(p, at, end);
        for (int i = at + 8; i + 4 <= stop; i += 4) {
            int program = ((p[i] & 255) << 8) | (p[i + 1] & 255);
            if (program != 0) {
                pmtPid = ((p[i + 2] & 0x1F) << 8) | (p[i + 3] & 255);
                return;
            }
        }
    }

    private void pmt(byte[] p, int from, int end) {
        int at = section(p, from, end, 2);
        if (at < 0 || at + 12 > end) return;
        int stop = sectionEnd(p, at, end);
        for (int i = at + 12 + (((p[at + 10] & 15) << 8) | (p[at + 11] & 255)); i + 5 <= stop;
                i += 5 + (((p[i + 3] & 15) << 8) | (p[i + 4] & 255))) {
            int type = p[i] & 255, pid = ((p[i + 1] & 0x1F) << 8) | (p[i + 2] & 255);
            if (type == H264) videoPid = pid;
            else if (type == AAC || type == LPCM) {
                audioPid = pid;
                audioPcm = type == LPCM;
            }
        }
    }

    private void pes(Pes s, byte[] p, int from, int end, boolean start, int counter, boolean isVideo) {
        if (s.counter >= 0 && !start) {
            if (counter == s.counter) return; // a repeated packet
            if (counter != ((s.counter + 1) & 15)) {
                s.open = false;
                sink.lost();
            }
        }
        s.counter = counter;
        if (start) {
            if (s.open) finish(s, isVideo); // video packets give no length: the next one ends them
            s.open = false;
            if (from + 9 > end || p[from] != 0 || p[from + 1] != 0 || p[from + 2] != 1) return;
            int length = ((p[from + 4] & 255) << 8) | (p[from + 5] & 255);
            int header = 9 + (p[from + 8] & 255);
            if (from + header > end) return;
            s.ptsUs = (p[from + 7] & 0x80) != 0 && (p[from + 8] & 255) >= 5 ? pts(p, from + 9) * 100 / 9 : s.ptsUs;
            s.want = length == 0 ? 0 : length - (header - 6);
            s.have = 0;
            s.open = true;
            from += header;
        }
        if (!s.open) return;
        int n = end - from;
        if (s.want > 0) n = Math.min(n, s.want - s.have);
        if (n < 0 || s.have + n > s.data.length) {
            s.open = false;
            sink.lost();
            return;
        }
        System.arraycopy(p, from, s.data, s.have, n);
        s.have += n;
        if (s.want > 0 && s.have >= s.want) {
            finish(s, isVideo);
            s.open = false;
        }
    }

    private void finish(Pes s, boolean isVideo) {
        if (s.have <= 0) return;
        if (isVideo) {
            sink.video(s.data, s.have, s.ptsUs);
        } else if (audioPcm) {
            // 4 header bytes (stream id 0xA0, frame count, emphasis, format), then big endian samples
            if (s.have <= 4) return;
            int n = (s.have - 4) & ~1;
            for (int i = 4; i < 4 + n; i += 2) {
                byte t = s.data[i];
                s.data[i] = s.data[i + 1];
                s.data[i + 1] = t;
            }
            sink.audio(true, s.data, 4, n);
        } else {
            int at = 0;
            while (at + 7 <= s.have && (s.data[at] & 255) == 0xFF && (s.data[at + 1] & 0xF0) == 0xF0) {
                int n = ((s.data[at + 3] & 3) << 11) | ((s.data[at + 4] & 255) << 3) | ((s.data[at + 5] & 255) >> 5);
                if (n < 7 || at + n > s.have) break;
                sink.audio(false, s.data, at, n);
                at += n;
            }
        }
    }

    private static long pts(byte[] p, int at) {
        return ((long) (p[at] & 0x0E) << 29) | ((p[at + 1] & 255) << 22) | ((p[at + 2] & 0xFE) << 14)
                | ((p[at + 3] & 255) << 7) | ((p[at + 4] & 0xFE) >> 1);
    }
}
