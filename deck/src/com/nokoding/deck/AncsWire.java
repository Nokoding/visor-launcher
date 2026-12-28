package com.nokoding.deck;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * 2.61: the bytes of Apple's notification service for accessories (ANCS), as a watch speaks them. Pure code, written from
 * Apple's published specification. Numbers are little endian. Names and words from a phone are never logged.
 */
final class AncsWire {
    private AncsWire() {}

    static final UUID SERVICE = UUID.fromString("7905F431-B5CE-4E99-A40F-4B1E122D00D0");
    static final UUID SOURCE = UUID.fromString("9FBF120D-6301-42D9-8C58-25E699A21DBD");
    static final UUID CONTROL = UUID.fromString("69D1D8F3-45E1-49A8-9821-9BBDFDAAD9D9");
    static final UUID DATA = UUID.fromString("22EAC6E9-24D6-4BB5-BE44-B36ACE7C7BFB");
    /** Apple's media service, for the title and the keys of what plays. */
    static final UUID MEDIA = UUID.fromString("89D3502B-0F36-433A-8EF4-C502AD55F8DC");
    static final UUID CCCD = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB");
    static final UUID KEYBOARD = UUID.fromString("00001812-0000-1000-8000-00805F9B34FB");

    static final int ADDED = 0, CHANGED = 1, REMOVED = 2;
    static final int SILENT = 1, EXISTING = 4;
    static final int APP = 0, TITLE = 1, SUBTITLE = 2, MESSAGE = 3;
    private static final int[] ASKED = {APP, TITLE, MESSAGE};
    private static final int TITLE_MOST = 64, MESSAGE_MOST = 256;
    /** No honest answer is longer than this. */
    private static final int ANSWER_MOST = 4096;

    /** One entry of the notification source: something came, changed or went. */
    static final class Event {
        final int kind, flags, category, uid;

        Event(int kind, int flags, int category, int uid) {
            this.kind = kind;
            this.flags = flags;
            this.category = category;
            this.uid = uid;
        }

        boolean existing() { return (flags & EXISTING) != 0; }
    }

    /** An answer that is complete. For an app's name only app and title are set, title being the name. */
    static final class Answer {
        final boolean name;
        final int uid;
        final String app, title, message;

        Answer(boolean name, int uid, String app, String title, String message) {
            this.name = name;
            this.uid = uid;
            this.app = app;
            this.title = title;
            this.message = message;
        }
    }

    /** Null when the bytes are not an event. */
    static Event event(byte[] b) {
        if (b == null || b.length < 8 || (b[0] & 255) > REMOVED) return null;
        return new Event(b[0], b[1] & 255, b[2] & 255, le32(b, 4));
    }

    private static int le32(byte[] b, int at) {
        return (b[at] & 255) | (b[at + 1] & 255) << 8 | (b[at + 2] & 255) << 16 | (b[at + 3] & 255) << 24;
    }

    /** Asks for the app, the title and the text of one notification. */
    static byte[] ask(int uid) {
        return new byte[]{0, (byte) uid, (byte) (uid >> 8), (byte) (uid >> 16), (byte) (uid >> 24),
                APP, TITLE, TITLE_MOST, 0, MESSAGE, (byte) MESSAGE_MOST, (byte) (MESSAGE_MOST >> 8)};
    }

    /** Asks for the name an app shows on the phone. */
    static byte[] askName(String app) {
        byte[] a = app.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[a.length + 3];
        out[0] = 1;
        System.arraycopy(a, 0, out, 1, a.length);
        return out;   // the 0 that ends the text, then attribute 0, the display name
    }

    /** Puts an answer together again: the phone cuts it at the size of one packet, anywhere. One answer at a time. */
    static final class Joiner {
        private final ByteArrayOutputStream got = new ByteArrayOutputStream();

        void clear() { got.reset(); }

        /** The answer once its last part is here, otherwise null. */
        Answer add(byte[] part) {
            if (part == null) return null;
            got.write(part, 0, part.length);
            byte[] b = got.toByteArray();
            if (b.length > ANSWER_MOST || (b.length > 0 && b[0] != 0 && b[0] != 1)) { clear(); return null; }
            Answer a = b.length == 0 ? null : b[0] == 0 ? note(b) : name(b);
            if (a != null) clear();
            return a;
        }
    }

    private static Answer note(byte[] b) {
        if (b.length < 5) return null;
        String[] v = new String[4];
        int at = 5;
        for (int i = 0; i < ASKED.length; i++) {
            if (at + 3 > b.length) return null;
            int id = b[at] & 255, n = (b[at + 1] & 255) | (b[at + 2] & 255) << 8;
            at += 3;
            if (at + n > b.length) return null;
            if (id < v.length) v[id] = new String(b, at, n, StandardCharsets.UTF_8);
            at += n;
        }
        return new Answer(false, le32(b, 1), or(v[APP]), or(v[TITLE]), or(v[MESSAGE]));
    }

    private static Answer name(byte[] b) {
        int end = 1;
        while (end < b.length && b[end] != 0) end++;
        if (end + 4 > b.length) return null;
        int n = (b[end + 2] & 255) | (b[end + 3] & 255) << 8;
        if (end + 4 + n > b.length) return null;
        return new Answer(true, 0, new String(b, 1, end - 1, StandardCharsets.UTF_8), new String(b, end + 4, n, StandardCharsets.UTF_8), "");
    }

    private static String or(String s) { return s == null ? "" : s; }
}
