package com.nokoding.deck;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 2.40: when the resource meters read, and how a new value gets on screen. CPU, RAM, storage and temperature are read every
 * 5 seconds, and right away when an app close finishes. Network speed and FPS stay at once a second. Pure Java.
 */
final class MeterPlan {
    private MeterPlan() {}

    static final long SLOW_MS = 5000;
    /** The second reading of a fresh sampler, which gives the first CPU number. */
    static final long FIRST_MS = 300;
    /** How long after a close the refresh reads, so Android has let go of the memory. */
    static final long SETTLE_MS = 500;
    /** A CPU share over less time than this is noise, so the last one stays. */
    static final long MIN_CPU_MS = 250;
    /** The glide from the old value to the new one, ease-out. */
    static final long ANIM_MS = 400;

    static long delay(boolean first) { return first ? FIRST_MS : SLOW_MS; }

    /** A reading that failed (below 0) leaves the last value on screen. */
    static float keep(float last, float fresh) { return fresh >= 0 ? fresh : last; }

    static int keepTemp(int last, int fresh) { return fresh != MeterMath.NO_TEMP ? fresh : last; }

    /** Shows or hides a meter. It starts hidden once, and a meter that is already shown never fades in again. */
    static void show(KnobMath.Ease in, boolean has, long now, boolean instant) {
        if (!in.isSet()) in.set(0f, now, 0, false);
        in.set(has ? 1f : 0f, now, 250, instant);
    }

    // ------------------------------------------------------------------ "an app was closed, read now"

    private static final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
    private static volatile int generation;

    static int generation() { return generation; }

    static void listen(Runnable r) { listeners.addIfAbsent(r); }

    static void unlisten(Runnable r) { listeners.remove(r); }

    static synchronized void closed() {
        generation++;
        for (Runnable r : listeners) r.run();
    }

    /** The home panel's slow readings, asked about once a second. */
    static final class Gate {
        private long last;
        private int count, seen = generation();

        boolean due(long now, int gen) {
            boolean forced = gen != seen;
            // the first two ticks both read, so the CPU number shows after a second; ticks jitter, hence the half second
            if (!forced && count >= 2 && now - last < SLOW_MS - 500) return false;
            seen = gen;
            last = now;
            count++;
            return true;
        }
    }
}
