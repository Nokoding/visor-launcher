package com.nokoding.deck;

import android.content.Context;

import java.net.InetAddress;
import java.util.List;

/**
 * 2.63 PLAY ON TV. The class behind this (PtvServe) is found by name (PlayDoors), so the public build, which leaves every
 * Ptv file out, has none of it. NoteServer and Setup only know this.
 */
interface PlayDoor {
    boolean takes(String path);

    /** POST, GET or DELETE /play, and POST /play/stop. The sender's address, rate and token are already checked. */
    PackRoutes.Reply take(Context c, String method, String path, String body, InetAddress peer, String deviceId, String deviceName);

    /** The players on this TV as {package, name}, the known ones first. */
    List<String[]> players(Context c);

    /** A package name, "ask" for every time, or "" when nothing was picked yet. */
    String chosen(Context c);

    void choose(Context c, String value);

    /** 2.67: the apps for "YOUTUBE" or "TWITCH" on this TV as {package, name}. */
    List<String[]> siteApps(Context c, String site);

    /** 2.67: the app picked for that site, "ask", or "". */
    String chosenSite(Context c, String site);

    void chooseSite(Context c, String site, String value);

    /** PLAY TEST. said gets one line, on the main thread. */
    void test(Context c, java.util.function.Consumer<String> said);
}
