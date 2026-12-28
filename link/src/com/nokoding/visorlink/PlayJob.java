package com.nokoding.visorlink;

import android.content.res.AssetFileDescriptor;
import android.net.Uri;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;

/**
 * 1.13 PLAY ON TV: one shared video or link and what became of it. A file is read through its descriptor, which stays open
 * after the sharing app's permission ends. The fields are set on the main thread once the job is handed over.
 */
final class PlayJob implements PlayServer.Source {
    static final int READING = 0, READY = 1, SENDING = 2, WAITING = 3, PLAYING = 4, FAILED = 5, STOPPED = 6, STOPPING = 7;

    int state = READING;
    /** A video file of the phone, else a link. */
    boolean file;
    /** A YouTube or Twitch page: the TV's app takes it, there is no player to pick. */
    boolean site;
    Uri uri;
    /** The link, "" for a file. */
    String url = "";
    String title = "", type = "", urlName = "";
    /** One line about the picture, "" when there is nothing to say. */
    String warning = "";
    /** 1.16 a web video the phone passes on to the TV, null when the TV fetches the link itself. */
    WebRelay relay;
    /** 1.16 kept beside a plain link, for when the TV's player cannot open it. */
    WebRelay spare;
    /** 1.16 the site took the link back: sending it again would not help. */
    boolean expired;
    /** 1.16 a shared page with no video link: the browser can look for one. */
    boolean browsable;
    /** The last answer in plain words. */
    String head = "", help = "";
    int what = -1;
    /** It played at least once: a later problem does not stop the file. */
    boolean played;
    /** Each send has its own number: an older one finds it changed and stops. */
    volatile int turn;
    /** 1.17 the send that CANCEL or STOP took back, and which of the two it was. */
    volatile int takenTurn = -1;
    volatile boolean takenStop;
    volatile PlayServer server;

    private AssetFileDescriptor afd;
    private FileChannel channel;
    private long start, size;

    /** It was handed to the session: its file and server are the session's to let go of. */
    boolean sent;

    /** True when the TV reads the video from this phone. */
    boolean fromPhone() { return file || relay != null; }

    /** True while the phone has to be there for the TV. */
    boolean serving() {
        PlayServer s = server;
        return fromPhone() && (state == SENDING || (s != null && !s.closed()));
    }

    /** 1.17 there is something on the TV, or on its way there, for a STOP button to end. */
    boolean canStop() {
        if (!sent || state == STOPPING) return false;
        if (state == PLAYING) return true;
        boolean asking = state == SENDING || state == WAITING;
        return asking ? played : serving();
    }

    synchronized void open(AssetFileDescriptor fd, FileChannel c, long from, long length) {
        afd = fd;
        channel = c;
        start = from;
        size = length;
    }

    synchronized boolean opened() { return channel != null; }

    @Override public long size() { return size; }

    @Override public int read(ByteBuffer into, long position) throws IOException {
        FileChannel c = channel;
        if (c == null || position >= size) return -1;
        if (into.remaining() > size - position) into.limit(into.position() + (int) (size - position));
        return c.read(into, start + position); // by position: several connections share one descriptor
    }

    void stopServer() {
        PlayServer s = server;
        server = null;
        if (s != null) s.close();
    }

    /** Lets go of the server and the file. */
    synchronized void release() {
        turn++;
        stopServer();
        try {
            if (channel != null) channel.close();
            if (afd != null) afd.close();
        } catch (IOException ignored) {
            // closed
        }
        channel = null;
        afd = null;
    }
}
