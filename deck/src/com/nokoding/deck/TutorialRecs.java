package com.nokoding.deck;

import java.util.ArrayList;

/**
 * 2.41: the tutorial's recommendations, button to suggested actions. Pure Java, so the JVM tests check every row.
 * Buttons are named by the ids of the drawings (TutorialMap), not by key codes, because a button may send more than one
 * code. "other" is any button that is not on the drawing. Pad buttons start with "pad:" and are saved as combos.
 */
final class TutorialRecs {
    private TutorialRecs() {}

    static final int MIN = 3, MAX = 4;

    private static final String[] IDS = {
            "input", "account", "settings", "tv", "chup", "chdown", "voice", "mute", "volup", "voldown",
            "up", "down", "left", "right", "ok", "back", "home", "app1", "app2", "app3", "app4", "other",
            "pad:x", "pad:y", "pad:l1", "pad:r1", "pad:l2", "pad:r2", "pad:l3", "pad:r3", "pad:select", "pad:start"};

    private static final int[][] ACTIONS = {
            {RemapAction.DECK_PS, RemapAction.INPUT_PICKER, RemapAction.DECK_HOME, RemapAction.PREV_APP},
            {RemapAction.PREV_APP, RemapAction.RECENTS, RemapAction.DECK_SETUP, RemapAction.DECK_PS},
            {RemapAction.DECK_PS, RemapAction.DECK_SETUP, RemapAction.ANDROID_SETTINGS, RemapAction.SCREENSHOT},
            {RemapAction.DECK_HOME, RemapAction.PREV_APP, RemapAction.PLAY_PAUSE, RemapAction.DECK_PS},
            {RemapAction.NEXT, RemapAction.BRIGHT_UP, RemapAction.PREV_APP, RemapAction.DECK_PS},
            {RemapAction.PREV, RemapAction.BRIGHT_DOWN, RemapAction.PLAY_PAUSE, RemapAction.NIGHT_TOGGLE},
            {RemapAction.DECK_PS, RemapAction.PLAY_PAUSE, RemapAction.DECK_HOME, RemapAction.PREV_APP},
            {RemapAction.PLAY_PAUSE, RemapAction.NIGHT_TOGGLE, RemapAction.SCREENSHOT},
            {RemapAction.BRIGHT_UP, RemapAction.NEXT, RemapAction.DECK_PS},
            {RemapAction.BRIGHT_DOWN, RemapAction.PREV, RemapAction.PLAY_PAUSE},
            {RemapAction.DECK_PS, RemapAction.VOL_UP, RemapAction.BRIGHT_UP},
            {RemapAction.PLAY_PAUSE, RemapAction.VOL_DOWN, RemapAction.BRIGHT_DOWN},
            {RemapAction.KEY_RIGHT, RemapAction.PREV, RemapAction.PREV_APP},
            {RemapAction.KEY_LEFT, RemapAction.NEXT, RemapAction.PREV_APP},
            {RemapAction.KEY_BACK, RemapAction.DECK_PS, RemapAction.PLAY_PAUSE},
            {RemapAction.KEY_OK, RemapAction.DECK_HOME, RemapAction.PREV_APP},
            {RemapAction.DECK_HOME, RemapAction.DECK_PS, RemapAction.PREV_APP},
            {RemapAction.APP, RemapAction.DECK_PS, RemapAction.DECK_HOME, RemapAction.PREV_APP},
            {RemapAction.APP, RemapAction.DECK_PS, RemapAction.DECK_HOME, RemapAction.PREV_APP},
            {RemapAction.APP, RemapAction.DECK_PS, RemapAction.DECK_HOME, RemapAction.PREV_APP},
            {RemapAction.APP, RemapAction.DECK_PS, RemapAction.DECK_HOME, RemapAction.PREV_APP},
            {RemapAction.DECK_PS, RemapAction.DECK_HOME, RemapAction.PREV_APP, RemapAction.PLAY_PAUSE},
            {RemapAction.DECK_PS, RemapAction.SCREENSHOT, RemapAction.PLAY_PAUSE},
            {RemapAction.PREV_APP, RemapAction.RECENTS, RemapAction.DECK_HOME},
            {RemapAction.PREV, RemapAction.VOL_DOWN, RemapAction.BRIGHT_DOWN},
            {RemapAction.NEXT, RemapAction.VOL_UP, RemapAction.BRIGHT_UP},
            {RemapAction.PLAY_PAUSE, RemapAction.PREV_APP, RemapAction.DECK_HOME},
            {RemapAction.PLAY_PAUSE, RemapAction.NEXT, RemapAction.DECK_PS},
            {RemapAction.MUTE, RemapAction.PLAY_PAUSE, RemapAction.TOGGLE_PROFILE},
            {RemapAction.EXIT_GAME, RemapAction.PERF_TOGGLE, RemapAction.SCREENSHOT},
            {RemapAction.SCREENSHOT, RemapAction.NIGHT_TOGGLE, RemapAction.PERF_TOGGLE},
            {RemapAction.DECK_SETUP, RemapAction.DECK_PS, RemapAction.DECK_HOME}};

    private static final int[] FILL = {RemapAction.DECK_PS, RemapAction.DECK_HOME, RemapAction.PREV_APP, RemapAction.PLAY_PAUSE};

    static String[] ids() { return IDS.clone(); }

    /** The raw row, or the "other" row for an id the table does not know. */
    static int[] row(String id) {
        int other = 0;
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(id)) return ACTIONS[i].clone();
            if (IDS[i].equals("other")) other = i;
        }
        return ACTIONS[other].clone();
    }

    /**
     * What the card offers: MIN to MAX distinct actions that can really be set.
     * @param isLong the long press: reading a button as another one is a short press thing
     * @param inputs the box lists TV inputs, otherwise OPEN INPUT PICKER is left out
     * @param pad    a combo: no DEFAULT, no DO NOTHING, no INSIDE DECK keys
     */
    static int[] recommend(String id, long key, boolean isLong, boolean inputs, boolean pad) {
        ArrayList<Integer> out = new ArrayList<>();
        for (int a : row(id)) add(out, a, key, isLong, inputs, pad);
        for (int i = 0; out.size() < MIN && i < FILL.length; i++) add(out, FILL[i], key, isLong, inputs, pad);
        int[] r = new int[Math.min(MAX, out.size())];
        for (int i = 0; i < r.length; i++) r[i] = out.get(i);
        return r;
    }

    private static void add(ArrayList<Integer> out, int a, long key, boolean isLong, boolean inputs, boolean pad) {
        if (out.contains(a) || a == RemapAction.DEFAULT) return;
        if (a == RemapAction.INPUT_PICKER && !inputs) return;
        if (RemapAction.deckKey(a) && (isLong || pad)) return;
        if (!RemapAction.allowedFor(a, key)) return;
        out.add(a);
    }
}
