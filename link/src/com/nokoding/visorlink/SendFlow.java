package com.nokoding.visorlink;

/**
 * What happens to one note between the sender thread picking it up and the word that goes on the result line. Pure Java: the
 * network, the search for a moved TV and the clock are interfaces, so the JVM tests drive every path.
 *
 * Steps: send to the cached address on the warm connection. No answer on a connection that was reused: the TV closed it while it
 * sat idle, send again on a new one at once. No answer because nobody picked up at the address: ask the resolver for the TV once
 * (cooldown in AddressCache), and if it found the TV send again there. A TCP connection that was made but got no answer, or a 429
 * (the TV allows 10 requests a second), waits RETRY_MS and tries one more time. Nothing waits before the first send.
 */
final class SendFlow {
    static final long RETRY_MS = 300;
    /** The most time a search for a moved TV may take in front of a note. */
    static final long REFRESH_MS = 3000;

    /** The transport. WarmHttp in the app, a fake in the tests. */
    interface Net {
        WarmHttp.Reply post(String ip, int port, String token, String json);
        /** Closes the warm connection. */
        void drop();
    }

    /** Looks for the TV when the cached address does not answer. Returns the new address, or null. Blocks up to maxMs. */
    interface Resolver {
        AddressCache.Addr refresh(String token, long maxMs);
    }

    interface Env {
        long now();
        void sleep(long ms);
    }

    /** The outcome. word is one of the LinkResult words. */
    static final class Result {
        String word = LinkResult.TV_NOT_FOUND;
        int status = -1;
        /** From the listener callback (t0) to the end, in ms. */
        long ms;
        int attempts;
        boolean reused;
        boolean refreshed;
        /** Set when the TV was found at another address. The caller stores it. */
        AddressCache.Addr moved;

        boolean sent() { return LinkResult.SENT.equals(word); }
        boolean retried() { return attempts > 1; }
    }

    private final AddressCache cache;
    private final Net net;
    private final Resolver resolver;
    private final Env env;

    SendFlow(AddressCache cache, Net net, Resolver resolver, Env env) {
        this.cache = cache;
        this.net = net;
        this.resolver = resolver;
        this.env = env;
    }

    /** Sends one note body. t0 is env.now() at the moment the notification listener was called. */
    Result note(String token, String json, long t0) {
        Result res = new Result();
        AddressCache.Addr a = cache.current();
        if (a == null) {
            res.word = LinkResult.TV_NOT_FOUND;
            res.ms = env.now() - t0;
            return res;
        }
        WarmHttp.Reply r = attempt(res, a, token, json);

        if (!r.answered() && r.reused) {
            // The warm connection went stale. A fresh one costs one round trip, no waiting.
            net.drop();
            r = attempt(res, a, token, json);
        }
        if (!r.answered() && r.connected) {
            // The TV took the connection and then said nothing (it may be busy): one more try shortly.
            net.drop();
            env.sleep(RETRY_MS);
            r = attempt(res, a, token, json);
        } else if (!r.answered()) {
            // Nobody at this address. Look for the TV, once per cooldown.
            net.drop();
            cache.failed(env.now());
            if (cache.shouldRefresh(env.now())) {
                cache.refreshStarted(env.now());
                AddressCache.Addr found = resolver == null ? null : resolver.refresh(token, REFRESH_MS);
                if (found != null) {
                    res.refreshed = true;
                    if (!found.same(a)) {
                        cache.refreshed(found.ip, found.port, env.now());
                        res.moved = found;
                    }
                    r = attempt(res, found, token, json);
                }
            }
        }
        if (r.answered() && r.status == 429) {
            env.sleep(RETRY_MS);
            r = attempt(res, cache.current() == null ? a : cache.current(), token, json);
        }
        res.status = r.status;
        res.reused = r.reused;
        res.word = r.answered() ? LinkResult.fromNote(r.status) : LinkResult.TV_NOT_FOUND;
        if (r.answered()) cache.confirm(env.now());
        res.ms = env.now() - t0;
        return res;
    }

    private WarmHttp.Reply attempt(Result res, AddressCache.Addr a, String token, String json) {
        res.attempts++;
        return net.post(a.ip, a.port, token, json);
    }
}
