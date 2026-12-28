package com.nokoding.deck;

/**
 * 2.49 music screen: when it may show and what a key does on it. Pure Java.
 *
 * MUSIC SCREEN AFTER opens the screen over another app, so it is strict: never over a video, a game, a prompt, a note
 * scene, a cast picture, or while someone is using the remote.
 */
final class MusicGate {
    private MusicGate() {}

    static final int[] AFTER_MIN = {0, 1, 2, 5, 10};
    static final String[] AFTER_NAMES = {"OFF", "1 MINUTE", "2 MINUTES", "5 MINUTES", "10 MINUTES"};
    static final int AFTER_DEFAULT = 2;

    static final String P_ON = "musicScreen", P_STYLE = "musicStyle", P_AFTER = "musicAfter", P_BARS = "musicBars";

    static int clampAfter(int i) { return i < 0 || i >= AFTER_MIN.length ? AFTER_DEFAULT : i; }

    static long afterMs(int i) { return AFTER_MIN[clampAfter(i)] * 60000L; }

    /** Inside the screensaver: the music screen takes the clock's place unless something that comes first is up. */
    static boolean inSaver(boolean enabled, boolean haveMusic, boolean noteScene, boolean codeCard, boolean castPicture) {
        return enabled && haveMusic && !noteScene && !codeCard && !castPicture;
    }

    /** What Deck knows when it thinks about covering another app. */
    static final class Over {
        boolean enabled, screenOn, playing, dreaming;
        /** The PS menu or control center, a KEEP prompt, a keypad, a voice reply, a flyout, a learn screen, a Deck panel or test. */
        boolean prompt;
        boolean noteScene, noteCards, codeCard, castPicture, game;
        /** A video app or a session that is not music is playing, or a video app is in front. */
        boolean video;
        /** The app in front is not known. */
        boolean frontUnknown;
        int after = AFTER_DEFAULT;
        long idleMs;
    }

    /** Everything that keeps the screen away, or takes it down when it is already there. */
    static boolean blocked(Over o) {
        return !o.enabled || !o.screenOn || o.dreaming || o.prompt || o.noteScene || o.codeCard || o.castPicture || o.game || o.video;
    }

    static boolean open(Over o) {
        long need = afterMs(o.after);
        return need > 0 && !blocked(o) && !o.noteCards && !o.frontUnknown && o.playing && o.idleMs >= need;
    }

    // ------------------------------------------------------------------ keys

    static final int ACT_TOGGLE = 1, ACT_PREV = 2, ACT_NEXT = 3, ACT_VOL_UP = 4, ACT_VOL_DOWN = 5,
            ACT_LEAVE = 6,
            /** A volume key of the remote: the system handles it, the screen stays. */
            ACT_VOLUME_KEY = 7,
            /** Home, the PS button, the menu key, power: the screen leaves and the key goes on as usual. */
            ACT_LEAVE_PASS = 8,
            /** 2.54: ten seconds back or forward. Only music on a phone has these. */
            ACT_BACK = 9, ACT_FWD = 10;
    static final long SEEK_MS = 10_000L;

    /**
     * 2.54: when the phone is what plays, the remote's volume keys turn the phone's volume and rewind and fast forward
     * seek. Every other key is as before. code is the android.view.KeyEvent key code.
     */
    static int forPhone(int act, int code) {
        if (act == ACT_VOLUME_KEY && code == 24) return ACT_VOL_UP;
        if (act == ACT_VOLUME_KEY && code == 25) return ACT_VOL_DOWN;
        if (act == ACT_PREV && code == 89) return ACT_BACK;
        if (act == ACT_NEXT && code == 90) return ACT_FWD;
        return act;
    }

    /** android.view.KeyEvent key codes, copied. menuKey: the key is the one that opens the control center. */
    static int key(int code, boolean menuKey) {
        if (menuKey) return ACT_LEAVE_PASS;
        switch (code) {
            case 23: case 66: case 160: case 96:          // DPAD_CENTER, ENTER, NUMPAD_ENTER, BUTTON_A
            case 85: case 126: case 127: return ACT_TOGGLE;   // MEDIA_PLAY_PAUSE, PLAY, PAUSE
            case 21: case 88: case 89: return ACT_PREV;       // DPAD_LEFT, MEDIA_PREVIOUS, REWIND
            case 22: case 87: case 90: return ACT_NEXT;       // DPAD_RIGHT, MEDIA_NEXT, FAST_FORWARD
            case 19: return ACT_VOL_UP;
            case 20: return ACT_VOL_DOWN;
            case 24: case 25: case 164: return ACT_VOLUME_KEY;
            case 3: case 26: case 82: case 110: case 176: case 223: return ACT_LEAVE_PASS;   // HOME, POWER, MENU, BUTTON_MODE, SETTINGS, SLEEP
            default: return ACT_LEAVE;
        }
    }

    /** A gamepad's D-pad axes as a key: 0 for centred. */
    static int hat(float x, float y) {
        if (x < -0.5f) return ACT_PREV;
        if (x > 0.5f) return ACT_NEXT;
        if (y < -0.5f) return ACT_VOL_UP;
        if (y > 0.5f) return ACT_VOL_DOWN;
        return 0;
    }

    static boolean stays(int act) { return act >= ACT_TOGGLE && act <= ACT_VOL_DOWN || act == ACT_VOLUME_KEY || act == ACT_BACK || act == ACT_FWD; }

    static final String HINT = "OK PLAY OR PAUSE     LEFT PREVIOUS     RIGHT NEXT     UP DOWN VOLUME     BACK LEAVE";
    static final String HINT_PHONE = "OK PLAY OR PAUSE     LEFT PREVIOUS     RIGHT NEXT     UP DOWN PHONE VOLUME     BACK LEAVE";
    static final String HINT_AIRPLAY = "AIRPLAY: PLAY AND SKIP ON THE SENDER     UP DOWN VOLUME     BACK LEAVE";
}
