package com.nokoding.deck;

/**
 * 2.67 PLAY ON TV: the phone's STOP. Pure Java, the TV comes in as Tv. It only ever acts on the one app Deck opened for
 * that phone. First the player's own stop (its media session), then leaving it with Home when it is the app in front, and
 * only when that is not enough or cannot be seen, a force stop through Deck's own adb. A game is never touched, and nothing
 * but the player is ever left or closed, so a game or a call in front stays as it is.
 */
final class PtvStop {
    private PtvStop() {}

    /** What the player's media session says. UNKNOWN: Deck may not read sessions. */
    static final int UNKNOWN = -1, NONE = 0, QUIET = 1, PLAYING = 2;
    static final String STOPPED = "stopped", NOTHING = "nothing", STILL = "still";
    static final String SESSION = "session", LEFT = "left", CLOSED = "closed";

    interface Tv {
        int session(String pkg);
        /** stop is false for pause, for a player that ignores stop. */
        void tell(String pkg, boolean stop);
        /** The package in front, or null when the overlay service cannot say. */
        String front();
        /** True when Home was pressed. */
        boolean home();
        /** True when anything plays sound. */
        boolean sound();
        /** True when adb did it. */
        boolean forceStop(String pkg);
        void sleep(long ms);
    }

    static final class Result {
        final String state, how;

        Result(String state, String how) {
            this.state = state;
            this.how = how;
        }
    }

    static Result run(String pkg, Tv tv) {
        int s = tv.session(pkg);
        String front = tv.front();
        boolean inFront = pkg.equals(front);
        // closed already, or another app took its place
        if (!inFront && s != PLAYING && front != null) return new Result(NOTHING, "");
        boolean had = s == PLAYING || s == QUIET;
        if (had) {
            tv.tell(pkg, true);
            tv.sleep(700);
            if (tv.session(pkg) == PLAYING) {
                tv.tell(pkg, false);
                tv.sleep(500);
            }
        }
        boolean left = false;
        if (pkg.equals(tv.front()) && tv.home()) {
            left = true;
            tv.sleep(900);
        }
        s = tv.session(pkg);
        // the player had a session and it no longer plays: that is proof enough
        if (had && s != PLAYING && s != UNKNOWN) return new Result(STOPPED, left ? LEFT : SESSION);
        if (tv.forceStop(pkg)) return new Result(STOPPED, CLOSED);
        // no adb: out of sight and silent is as far as it can be seen
        if (left && !pkg.equals(tv.front()) && s != PLAYING && !tv.sound()) return new Result(STOPPED, LEFT);
        return new Result(STILL, "");
    }
}
