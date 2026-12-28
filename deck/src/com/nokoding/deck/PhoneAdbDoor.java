package com.nokoding.deck;

import android.content.Context;

import java.io.InputStream;
import java.util.ArrayList;

/**
 * 2.53: the phone's one tap for its ADB terminal. The class behind this (TvAdbServe) is found by name (PhoneAdbDoors),
 * so the public build, which leaves every TvAdb file out, has none of it. NoteServer and the ADB LAB only know this.
 */
interface PhoneAdbDoor {
    boolean takes(String path);

    /** The sender's address, rate and token are already checked. deviceId and deviceName are the paired phone's. */
    PackRoutes.Reply take(Context c, NoteHttp.Head head, InputStream body, String deviceId, String deviceName);

    /** The phones allowed to run commands, each {fingerprint, name, check code}. */
    ArrayList<String[]> phones(Context c);

    /** Forgets one and unpairs it in Android when that can be done. said gets one line, on the main thread. */
    void forget(Context c, String fingerprint, java.util.function.Consumer<String> said);
}
