package com.nokoding.deck;

/**
 * 2.32: what Deck does with a note that just arrived, as one pure function. It used to be an if chain inside NoteHub.accept, with the
 * reason in a string. Now the state goes in and the surface, the wake, the scene source, the transition, the return path and the words
 * for the LAB and the LINK LOG come out, so every state can be tested and one failure explains itself from the log.
 *
 * Order of the rules (the same as 2.31, plus the preview): notifications off, then Do Not Disturb or a muted app (list only), then a
 * running screensaver (a scene inside it), then a screen that is off (a wake scene if the rule allows and the overlay service runs),
 * then the overlay service off (list only), else a toast over whatever is in front.
 */
final class NoteDecision {
    private NoteDecision() {}

    static final int DREAM_NONE = 0, DREAM_REAL = 1, DREAM_PREVIEW = 2;
    static final int FRONT_UNKNOWN = 0, FRONT_DECK = 1, FRONT_OTHER = 2;
    /** Surfaces. */
    static final int S_LIST = 0, S_DREAM_SCENE = 1, S_WAKE_SCENE = 2, S_TOAST = 3;
    static final String[] SURFACE_NAMES = {"LIST ONLY", "SCENE IN THE SCREENSAVER", "WAKE SCENE", "TOAST"};
    /** Transitions that start because of the note. */
    static final int T_NONE = 0, T_DREAM_IN = 1, T_WAKE_IN = 2;
    static final String[] TRANSITION_NAMES = {"NONE", "SCREENSAVER TO SCENE", "WAKE IN"};
    /** Where the scene goes when the cards are done. */
    static final int R_NONE = 0, R_DREAM = 1, R_SLEEP_OR_SYSTEM = 2;
    static final String[] RETURN_NAMES = {"NONE", "BACK TO THE SCREENSAVER", "SLEEP IF VISOR WOKE THE TV, ELSE THE APP UNDER IT"};

    static final class In {
        boolean enabled = true, dnd, muted;
        int dream = DREAM_NONE;
        /** The screensaver has a surface that can show cards. */
        boolean dreamSurface = true;
        /** PowerManager.isInteractive(): true for awake and for dreaming. */
        boolean interactive = true;
        /** The app's rule allows a wake for this note (NoteModel.mayWake). */
        boolean mayWake;
        String ruleName = "";
        /** PsService runs, so the overlay window exists. */
        boolean overlay;
        /** The wake scene is already up. */
        boolean sceneUp;
        /** Cards are already showing in the screensaver. */
        boolean cardsUp;
        int front = FRONT_UNKNOWN;
        /** Reduce effects (no transition at all). */
        boolean reduce;
    }

    static final class Out {
        boolean pop, wake;
        int surface = S_LIST, source = SceneSource.NONE, transition = T_NONE, ret = R_NONE;
        /** The LAB and LINK LOG words. The first part of them is the same text 2.23 to 2.31 wrote. */
        String result = "";
        /** What state the TV was in when the note arrived, in words. */
        String state = "";
    }

    static String stateText(In in) {
        if (in.dream == DREAM_REAL) return "SCREENSAVER RUNNING";
        if (in.dream == DREAM_PREVIEW) return "SCREENSAVER PREVIEW RUNNING";
        if (!in.interactive) return "SCREEN OFF";
        String f = in.front == FRONT_DECK ? "VISOR IN FRONT" : (in.front == FRONT_OTHER ? "ANOTHER APP IN FRONT" : "FRONT APP UNKNOWN");
        return "SCREEN ON, " + f + (in.sceneUp ? ", WAKE SCENE UP" : "");
    }

    static Out decide(In in) {
        Out o = new Out();
        o.state = stateText(in);
        if (!in.enabled) { o.result = "NOTIFICATIONS ARE OFF IN SETUP"; return o; }
        boolean dreaming = in.dream != DREAM_NONE;
        if (in.dnd || in.muted) {
            o.result = in.dnd ? "LIST ONLY (DO NOT DISTURB)" : "LIST ONLY (APP MUTED)";
            return o;
        }
        o.pop = true;
        if (dreaming) {
            if (!in.dreamSurface) { o.pop = false; o.result = "LIST ONLY (SCREENSAVER HAS NO CARDS)"; return o; }
            o.result = "SHOWN IN THE SCREENSAVER";
            o.surface = S_DREAM_SCENE;
            o.source = SceneSource.DREAM;
            o.transition = in.cardsUp || in.reduce ? T_NONE : T_DREAM_IN;
            o.ret = R_DREAM;
            return o;
        }
        if (!in.interactive) {
            o.wake = in.mayWake && in.overlay;
            if (o.wake) {
                o.result = "WAKES THE TV (" + in.ruleName + ")";
                o.surface = S_WAKE_SCENE;
                o.source = SceneSource.OFF_SCREEN;
                o.transition = T_WAKE_IN;
                o.ret = R_SLEEP_OR_SYSTEM;
            } else {
                o.pop = false;
                o.result = !in.overlay ? "LIST ONLY (TV ASLEEP, OVERLAY SERVICE IS OFF)" : "LIST ONLY (TV ASLEEP, RULE " + in.ruleName + ")";
            }
            return o;
        }
        if (!in.overlay) {
            o.pop = false;
            o.result = "LIST ONLY (OVERLAY SERVICE IS OFF, SEE SETUP)";
            return o;
        }
        o.result = "SHOWN AS A TOAST";
        if (in.sceneUp) {
            o.surface = S_WAKE_SCENE;
            o.source = SceneSource.OFF_SCREEN;
            o.ret = R_SLEEP_OR_SYSTEM;
        } else {
            o.surface = S_TOAST;
        }
        return o;
    }

    /** One LINK LOG line (no note text, no token): the package, the state, the decision, the transition and the return path. */
    static String logLine(String pkg, In in, Out o, String styleText) {
        StringBuilder b = new StringBuilder("NOTE ARRIVED FROM ").append(LinkLogFmt.safePath(pkg));
        b.append("  STATE ").append(o.state);
        b.append("  DECISION ").append(o.result);
        b.append("  SURFACE ").append(SURFACE_NAMES[o.surface]);
        b.append("  TRANSITION ").append(o.transition == T_NONE ? "NONE" : TRANSITION_NAMES[o.transition] + (styleText == null || styleText.isEmpty() ? "" : " " + styleText));
        if (o.pop) b.append("  THEN ").append(RETURN_NAMES[o.ret]);
        return b.toString();
    }
}
