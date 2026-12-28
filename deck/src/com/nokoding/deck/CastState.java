package com.nokoding.deck;

/**
 * 2.46: what Deck's main process knows about the live cast, told by the ":cast" process: whether a sender is
 * connected, over which of the two, its name, its picture size and whether the mirror screen is in front. The
 * control center's AIRPLAY section and the PS key gate read it. No Android imports.
 */
final class CastState {
    /** The one Deck's main process uses. Main thread. */
    static final CastState NOW = new CastState();

    boolean on, mira, front;
    String who = "";
    int width, height;
    /** Whoever draws this (the open control center). */
    Runnable listener;

    /**
     * One message. A "gone" from the receiver that does not hold the state is ignored, unless it speaks for both.
     * @return true when something changed
     */
    boolean take(boolean fromMira, boolean connected, String name, int w, int h, boolean screenFront, boolean forBoth) {
        if (!connected) {
            if (!on || (!forBoth && fromMira != mira)) return false;
            on = front = false;
            who = "";
            width = height = 0;
            changed();
            return true;
        }
        String n = name == null ? "" : name;
        if (on && mira == fromMira && who.equals(n) && width == w && height == h && front == screenFront) return false;
        on = true;
        mira = fromMira;
        who = n;
        width = Math.max(0, w);
        height = Math.max(0, h);
        front = screenFront;
        changed();
        return true;
    }

    private void changed() {
        if (listener != null) listener.run();
    }

    /** True while the mirror screen is what the user sees: it is Deck's own, yet keys there are not for Deck's home. */
    boolean castScreen() {
        return on && front;
    }

    String title() {
        return mira ? "MIRACAST" : "AIRPLAY";
    }

    String sender() {
        if (!who.isEmpty()) return who;
        return mira ? "A COMPUTER" : "A SENDER";
    }

    String size() {
        return width > 0 && height > 0 ? width + " X " + height : "SOUND ONLY";
    }

    /** What the PICTURE FIT tile shows: only a picture wider than tall is stretched or zoomed. */
    String fitText(int mode) {
        String n = AirConfig.FIT_NAMES[AirMath.clampFit(mode)];
        return mode != AirMath.FIT && width > 0 && width <= height ? n + " (PORTRAIT: FIT)" : n;
    }
}
