package com.nokoding.deck;

/** One cast at a time across AirPlay and Miracast, which share the ":cast" process. No Android imports. */
final class CastTurn {
    private Object holder;

    /** True when who now has the screen and sound, or already had. */
    synchronized boolean claim(Object who) {
        if (holder == null) holder = who;
        return holder == who;
    }

    synchronized void release(Object who) {
        if (holder == who) holder = null;
    }

    synchronized Object holder() {
        return holder;
    }
}
