package com.nokoding.deck;

import android.content.Context;

import java.net.InetAddress;

/**
 * 2.62: the phone as mouse and keyboard. The class behind this (VmkServe) is found by name (PointerDoors), so the public
 * build, which leaves every Vmk file out, has none of it. NoteServer, NoteHub and Setup only know this.
 */
interface PointerDoor {
    boolean takes(String path);

    /** The sender's address, rate and token are already checked. */
    PackRoutes.Reply take(Context c, String method, String path, String body, InetAddress peer, String deviceId, String deviceName, String token);

    boolean allowed(Context c, String deviceId);

    /** The name of the phone in control, or null. */
    String controller();

    /** Takes the permission away and ends the control, for one device or, with null, for all. */
    void forget(Context c, String deviceId);

    /** The receiver stopped: end any control. */
    void stop();

    /** Puts the on-screen keyboard setting back if a crash left it changed. Returns at once. */
    void recover(Context c);

    /** MOUSE AND KEYBOARD CHECK. said gets one line, on the main thread. */
    void check(Context c, java.util.function.Consumer<String> said);
}
