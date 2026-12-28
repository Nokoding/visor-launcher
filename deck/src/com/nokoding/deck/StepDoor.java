package com.nokoding.deck;

import android.content.Context;

/**
 * 2.65 TV STEPS. The class behind this (TvStepServe) is found by name, so the public build, which leaves every TvStep
 * file out, has none of it. NoteServer only knows this. Contract: docs/specs/tv-steps.md.
 */
abstract class StepDoor {
    abstract boolean takes(String path);

    /** The path as the LINK LOG may keep it: request ids are left out. */
    abstract String logPath(String path);

    /** The sender's address, rate and token are already checked. */
    abstract StepAnswer take(Context c, String method, String path, String deviceId, String deviceName);

    private static boolean tried;
    private static StepDoor door;

    static synchronized StepDoor get() {
        if (!tried) {
            tried = true;
            try {
                door = (StepDoor) Class.forName("com.nokoding.deck.TvStepServe").getDeclaredConstructor().newInstance();
            } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
                door = null;
            }
        }
        return door;
    }
}
