package com.nokoding.deck;

/**
 * 2.27 ADB LAB: the plain answer to "did AUTO READ see the pairing dialog", from what the watcher met. Pure Java.
 * It separates the cases the user needs to tell apart on the real TV: nothing opened yet, Android hands no text tree
 * to the service, the tree has no text, the text is there but is not the dialog, the dialog is only half readable,
 * and the port and code were read.
 */
final class AdbLabState {
    private AdbLabState() {}

    static final int IDLE = 0, WATCHING = 1, NO_TREE = 2, NO_TEXT = 3, NO_INFO = 4, PARTIAL = 5, READ_OK = 6;
    static final String[] TEXT = {
            "NOT WATCHING",
            "WATCHING. NO SETTINGS WINDOW SEEN YET",
            "BLOCKED: ANDROID GIVES THE SERVICE NO TEXT TREE FOR THE APP WINDOW",
            "BLOCKED OR EMPTY: THE SETTINGS WINDOW HAS NO TEXT",
            "SETTINGS TEXT SEEN, BUT NO PAIRING DIALOG YET",
            "PAIRING DIALOG SEEN, BUT THE PORT OR THE CODE COULD NOT BE READ",
            "READ: PORT AND CODE FOUND"};

    /**
     * @param watching     the watcher is on
     * @param settingsSeen a window of a Settings package with a text tree was met
     * @param blankWindows app windows met that gave no tree at all
     * @param maxTexts     the most text nodes any Settings window had
     * @param pairing      a pairing dialog was recognised
     * @param complete     port and code were both read
     */
    static int classify(boolean watching, boolean settingsSeen, int blankWindows, int maxTexts, boolean pairing, boolean complete) {
        if (complete) return READ_OK;
        if (!watching && !settingsSeen && blankWindows == 0) return IDLE;
        if (!settingsSeen) return blankWindows > 0 ? NO_TREE : WATCHING;
        if (maxTexts == 0) return NO_TEXT;
        if (pairing) return PARTIAL;
        return NO_INFO;
    }

    static String text(int state) { return state < 0 || state >= TEXT.length ? TEXT[0] : TEXT[state]; }
}
