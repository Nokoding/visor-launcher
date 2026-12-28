package com.nokoding.deck;

import java.nio.ByteBuffer;

/**
 * The queue between the thread that reads the network and the thread that feeds the decoder: one byte ring made
 * once, holding whole pictures. The network thread never waits. No Android imports.
 */
final class MiceRing {
    private final byte[] bytes;
    private final int[] lengths;
    private final long[] times;
    private int head, count, readAt, used;
    private boolean closed;

    MiceRing(int size, int frames) {
        bytes = new byte[size];
        lengths = new int[frames];
        times = new long[frames];
    }

    /** False when there is no room: everything queued is thrown away, since later pictures build on it. */
    synchronized boolean put(byte[] data, int length, long ptsUs) {
        if (closed || length <= 0) return true;
        if (count == lengths.length || length > bytes.length - used) {
            clear();
            return false;
        }
        int at = (readAt + used) % bytes.length;
        int first = Math.min(length, bytes.length - at);
        System.arraycopy(data, 0, bytes, at, first);
        System.arraycopy(data, first, bytes, 0, length - first);
        int slot = (head + count) % lengths.length;
        lengths[slot] = length;
        times[slot] = ptsUs;
        used += length;
        count++;
        notifyAll();
        return true;
    }

    /**
     * Waits for the next picture and copies it to the start of into. Returns its length and writes its time into
     * pts[0]; 0 after waitMs with nothing, -1 once closed.
     */
    synchronized int take(ByteBuffer into, long[] pts, long waitMs) throws InterruptedException {
        if (count == 0 && !closed) wait(waitMs);
        if (closed) return -1;
        if (count == 0) return 0;
        int length = lengths[head];
        int first = Math.min(length, bytes.length - readAt);
        into.clear();
        if (length <= into.capacity()) {
            into.put(bytes, readAt, first);
            into.put(bytes, 0, length - first);
        }
        pts[0] = times[head];
        head = (head + 1) % lengths.length;
        count--;
        readAt = (readAt + length) % bytes.length;
        used -= length;
        return length <= into.capacity() ? length : 0;
    }

    /** Pictures waiting for the decoder. */
    synchronized int size() {
        return count;
    }

    synchronized void clear() {
        head = count = readAt = used = 0;
    }

    synchronized void close() {
        closed = true;
        notifyAll();
    }
}
