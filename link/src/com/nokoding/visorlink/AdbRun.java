package com.nokoding.visorlink;

import java.io.Closeable;
import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.17 one ADB TERMINAL job and its way out. Every blocking step runs on its own thread with its own time limit. STOP, or the
 * limit, closes the job's sockets and ends the wait at once, also when the thread under it does not come back: a socket that
 * ignores its timeout can then not hold the screen. Pure Java.
 */
final class AdbRun {
    /** STOP was pressed. */
    static final class Stopped extends IOException {
        private static final long serialVersionUID = 1L;
        Stopped() { super("STOPPED"); }
    }

    interface Work<T> {
        T run() throws Exception;
    }

    private final List<Closeable> open = new ArrayList<>();
    private volatile boolean stopped;

    boolean stopped() { return stopped; }

    /** STOP. From any thread, returns at once. */
    void stop() {
        synchronized (this) {
            stopped = true;
            notifyAll();
        }
        drop();
    }

    /** What STOP and a time limit close. After STOP it is closed right away. */
    <T extends Closeable> T hold(T c) {
        synchronized (this) {
            open.add(c);
        }
        if (stopped) drop();
        return c;
    }

    /** The sockets are in use now: they stay open when the job goes on or ends. */
    synchronized void forget() { open.clear(); }

    /** Closes what is held, on its own thread: closing a TLS socket writes to the network and may wait. */
    void drop() {
        final List<Closeable> all;
        synchronized (this) {
            all = new ArrayList<>(open);
            open.clear();
        }
        if (all.isEmpty()) return;
        daemon("visorlink-adb-close", new Runnable() {
            @Override public void run() {
                // the newest first: the TLS layer before the socket under it
                for (int i = all.size() - 1; i >= 0; i--) close(all.get(i));
            }
        });
    }

    static void close(Closeable c) {
        try { c.close(); } catch (IOException | RuntimeException ignored) { /* closed */ }
    }

    static void daemon(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
    }

    /** Runs one step and waits at most limitMs for it. */
    <T> T step(long limitMs, final Work<T> w) throws Exception {
        if (stopped) throw new Stopped();
        final Object[] value = new Object[1];
        final Throwable[] failed = new Throwable[1];
        final boolean[] done = new boolean[1];
        daemon("visorlink-adb-step", new Runnable() {
            @Override public void run() {
                try {
                    value[0] = w.run();
                } catch (Throwable e) {
                    failed[0] = e;
                }
                synchronized (AdbRun.this) {
                    done[0] = true;
                    AdbRun.this.notifyAll();
                }
            }
        });
        long end = System.nanoTime() + limitMs * 1_000_000L;
        boolean finished;
        synchronized (this) {
            while (!done[0] && !stopped) {
                long left = (end - System.nanoTime()) / 1_000_000L;
                if (left <= 0) break;
                wait(left);
            }
            finished = done[0];
        }
        if (stopped) {
            drop();
            throw new Stopped();
        }
        if (!finished) {
            drop();
            throw new SocketTimeoutException("Read timed out");
        }
        if (failed[0] instanceof Exception) throw (Exception) failed[0];
        if (failed[0] != null) throw new IOException(failed[0].getClass().getSimpleName());
        @SuppressWarnings("unchecked") T t = (T) value[0];
        return t;
    }
}
