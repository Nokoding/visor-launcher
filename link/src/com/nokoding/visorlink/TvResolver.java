package com.nokoding.visorlink;

import android.content.Context;
import android.os.SystemClock;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * Finds the TV again when the cached address stops answering (the router gave the box a new address). It runs the same mDNS
 * search as FIND TV for a few seconds and accepts a candidate only when GET /ping with this phone's token answers 2xx there, so
 * another Deck TV on the network can never be taken for this one, and a 401 from a stranger never clears the pairing.
 * Used by the note lane after a failure, and by the network change check. Blocking.
 */
final class TvResolver implements SendFlow.Resolver {
    private static final int PING_MS = 800;

    private final Context app;

    TvResolver(Context c) {
        app = c.getApplicationContext();
    }

    @Override
    public AddressCache.Addr refresh(String token, long maxMs) {
        if (Token.headerValue(token) == null) return null;
        final BlockingQueue<String[]> found = new LinkedBlockingQueue<String[]>();
        Discovery d = new Discovery(app, new Discovery.Listener() {
            @Override public void onFound(String name, String host, int port) { found.offer(new String[] {host, String.valueOf(port)}); }
            @Override public void onLost(String name) { }
            @Override public void onStopped() { }
        });
        if (!d.start()) return null;
        try {
            long end = SystemClock.elapsedRealtime() + maxMs;
            while (true) {
                long left = end - SystemClock.elapsedRealtime();
                if (left <= 0) return null;
                String[] c = found.poll(left, TimeUnit.MILLISECONDS);
                if (c == null) return null;
                int port = Address.parsePort(c[1], -1);
                if (port < 0 || !Address.isPrivateHost(c[0])) continue;
                if (LinkResult.PAIRED.equals(TvClient.ping(c[0], port, token, PING_MS))) return new AddressCache.Addr(c[0], port);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            d.stop();
        }
    }
}
