package com.nokoding.deck;

/**
 * 2.28: what a remote menu key does on its release inside Deck, as a pure decision. Menu, and a learned key, work the
 * same way: a short press opens Setup (or closes it, or leaves the control center for Setup), a hold of RemoteCcKey.HOLD_MS
 * opens the control center and the release after that hold does nothing more.
 */
final class RemoteMenuFlow {
    private RemoteMenuFlow() {}

    static final int NOTHING = 0, OPEN_SETUP = 1, CLOSE_SETUP = 2, QUICK_TO_SETUP = 3;

    /**
     * @param holdOpened the hold opened the control center (RemoteCcKey.takeUpFired), so this release is its end
     * @param quickOpen  the control center is open
     * @param setupOpen  the Setup panel is open
     */
    static int upAction(boolean holdOpened, boolean quickOpen, boolean setupOpen) {
        if (holdOpened) return NOTHING;
        if (quickOpen) return QUICK_TO_SETUP;
        return setupOpen ? CLOSE_SETUP : OPEN_SETUP;
    }

    /** What a pressed key does on the PRESS A KEY screen: "" when it can be saved, else the reason it cannot. */
    static String learnVerdict(long key) {
        if (!RemapKey.valid(key)) return "THAT KEY HAS NO CODE OR SCAN CODE";
        if (RemapKey.cls(key) == RemapKey.NAV) return "THE ARROW KEYS AND OK STEER THIS SCREEN, SO THEY CANNOT BE USED";
        if (RemapKey.protectedKey(key)) return "THAT KEY CANNOT BE USED";
        if (!RemapKey.isScan(key) && !NoteGate.validExpandKey(RemapKey.code(key))) return "THAT KEY CANNOT BE USED";
        return "";
    }
}
