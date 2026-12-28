package com.nokoding.visorlink;

import java.util.ArrayDeque;

/**
 * 1.12 mouse and keyboard: what waits to be sent. Movement and scrolling are added up and leave at most 90 times a second.
 * Everything else leaves at once, after the movement that came before it, so a click lands where the pointer is. It knows what
 * is held, to let go of it at the end. Pure Java, the clock comes in with every call.
 */
final class CtlOutbox {
    static final long GAP_NS = 1_000_000_000L / 90 + 1;
    static final int MOST = 8000;

    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private long dx, dy, sv, sh;
    private long movedAt = Long.MIN_VALUE / 2;
    private int buttons;
    private final ArrayDeque<Integer> keys = new ArrayDeque<>(), media = new ArrayDeque<>();
    private boolean keyboard;

    synchronized void move(int x, int y) {
        dx += x;
        dy += y;
        notifyAll();
    }

    synchronized void scroll(int vertical, int horizontal) {
        sv += vertical;
        sh += horizontal;
        notifyAll();
    }

    synchronized void add(byte[] m) {
        if (queue.size() >= MOST) return;   // the connection is stuck, it ends by itself
        motion();
        track(m);
        queue.add(m);
        notifyAll();
    }

    private void track(byte[] m) {
        if (m[0] == CtlMsg.BUTTON) {
            int bit = 1 << m[1];
            buttons = m[2] == 1 ? buttons | bit : buttons & ~bit;
        } else if (m[0] == CtlMsg.KEY || m[0] == CtlMsg.MEDIA) {
            ArrayDeque<Integer> held = m[0] == CtlMsg.KEY ? keys : media;
            Integer u = ((m[1] & 255) << 8) | (m[2] & 255);
            held.remove(u);
            if (m[3] == 1) held.add(u);
        } else if (m[0] == CtlMsg.KEYBOARD) {
            keyboard = m[1] == 1;
        }
    }

    private static int clamp(long v) { return (int) Math.max(-32767, Math.min(32767, v)); }

    /** Puts the added up movement in the queue. */
    private void motion() {
        if (dx != 0 || dy != 0) {
            int x = clamp(dx), y = clamp(dy);
            queue.add(CtlMsg.move(x, y));
            dx -= x;
            dy -= y;
        }
        if (sv != 0 || sh != 0) {
            int v = clamp(sv), h = clamp(sh);
            queue.add(CtlMsg.scroll(v, h));
            sv -= v;
            sh -= h;
        }
    }

    /** The next message to send now, or null. */
    synchronized byte[] next(long now) {
        if (queue.isEmpty() && waiting() && now - movedAt >= GAP_NS) {
            motion();
            movedAt = now;
        }
        return queue.poll();
    }

    private boolean waiting() { return dx != 0 || dy != 0 || sv != 0 || sh != 0; }

    /** How long until next() may have something, at most the given time. Call with the lock held by the waiting thread. */
    synchronized long waitNs(long now, long most) {
        if (!queue.isEmpty()) return 0;
        if (waiting()) return Math.max(0, Math.min(most, movedAt + GAP_NS - now));
        return most;
    }

    /** Lets go of everything that is held and unplugs the keyboard. Movement still waiting is dropped. */
    synchronized void releaseAll() {
        dx = dy = sv = sh = 0;
        for (int b = 1; b <= 3; b++) if ((buttons & (1 << b)) != 0) add(CtlMsg.button(b, false));
        for (Integer u : keys.toArray(new Integer[0])) add(CtlMsg.key(u, false));
        for (Integer u : media.toArray(new Integer[0])) add(CtlMsg.media(u, false));
        if (keyboard) add(CtlMsg.keyboard(false));
    }
}
