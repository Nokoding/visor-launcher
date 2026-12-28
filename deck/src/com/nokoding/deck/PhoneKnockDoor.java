package com.nokoding.deck;

import java.net.InetAddress;

/**
 * 2.57: getting a paired phone's attention (KnockServe). Found by name, so the public build, which leaves every Knock file
 * out, has no such socket code. NoteServer and NoteHub only know this.
 */
interface PhoneKnockDoor {
    /** A request with this phone's token arrived from this address. app is its X-Visor-App header, null when absent. */
    void heard(String deviceId, InetAddress peer, String app);
    /** The phone's Visor Link version: "" when it sent none (older than 1.9), null when it was not heard from yet. */
    String version(String deviceId);
    /** GET /replies from this phone: the knocking stops. True when the answer must carry the Spotify ask. */
    boolean asks(String deviceId, boolean understands);
    /** A voice reply or an open request waits for this phone. */
    void waits(String deviceId);
    void stop();

    /** The one for this build, or null. */
    static PhoneKnockDoor get() {
        try {
            return (PhoneKnockDoor) Class.forName("com.nokoding.deck.KnockServe").getDeclaredMethod("get").invoke(null);
        } catch (ReflectiveOperationException | RuntimeException notInThisBuild) {
            return null;
        }
    }
}
