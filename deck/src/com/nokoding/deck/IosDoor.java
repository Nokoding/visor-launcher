package com.nokoding.deck;

import android.content.Context;

/**
 * 2.64: the way from the parts that are in every build to IPHONE AND IPAD ALERTS, which only the private build has.
 * IosDoors finds it by name. Every call is made on the main thread.
 */
interface IosDoor {
    String PREF_ON = "iosAlerts", PREF_DEVICE = "iosDevice";

    /** Starts or stops the link to match the settings and what Bluetooth allows. */
    void sync(Context c);

    /** The switch is on and this box could do it, so the quiet keep alive service should run. */
    boolean wanted(Context c);

    /** A few words for Setup: on or off, and why it cannot run. */
    String status(Context c);

    /** True when a paired device is there and Deck may use Bluetooth, so nothing needs the pairing screen. */
    boolean ready(Context c);
}
