package com.nokoding.deck;

import android.content.Context;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * 2.54: the receiver's side of phone music. The class behind this is found by name (MusicDoors), so the public build,
 * which leaves every PhoneMusic file out, has none of its routes. NoteServer only knows this.
 */
interface MusicDoor {
    boolean takes(String path);

    /**
     * The sender's address, rate and token are already checked.
     *
     * @return the answer, or null when the door keeps the socket and answers and closes it itself (the request that
     *         waits for keys, so it never holds one of the receiver's threads)
     */
    PackRoutes.Reply take(Context c, NoteHttp.Head head, InputStream body, Socket socket, OutputStream out, String deviceId, String deviceName);

    /** The receiver stops: close what is held and forget the phones. */
    void stop();

    /** Setup, PHONE MUSIC changed. */
    void changed(Context c);
}
