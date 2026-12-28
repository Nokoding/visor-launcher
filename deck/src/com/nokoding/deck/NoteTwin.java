package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Locale;

/**
 * 2.64: the same alert can reach the TV twice: from the iPhone or iPad over Bluetooth, and from the Android phone or an
 * app on the TV. When the same title and text, or the same app with the same words, came from another source a moment
 * ago, the second is dropped. The same app alone is not enough: that could be the next message. Only pairs with an iPhone or iPad are touched. Pure, memory only, nothing is written down.
 */
final class NoteTwin {
    static final long WINDOW_MS = 15_000;
    private static final int MOST = 32;

    private static final class Seen {
        final int source;
        final String app, words, text;
        final long at;

        Seen(int source, String app, String words, String text, long at) {
            this.source = source;
            this.app = app;
            this.words = words;
            this.text = text;
            this.at = at;
        }
    }

    private final ArrayList<Seen> seen = new ArrayList<>();

    private static String plain(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT); }

    /** The same words, or one of them only cut short or with the sender in front. */
    static boolean alike(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return false;
        if (a.equals(b)) return true;
        String big = a.length() >= b.length() ? a : b, small = big == a ? b : a;
        while (small.endsWith("\u2026") || small.endsWith(".")) small = small.substring(0, small.length() - 1);
        return big.endsWith(": " + small) || (small.length() >= 12 && (big.startsWith(small) || big.endsWith(small)));
    }

    /** True when this note should be dropped. A note that is kept is remembered. */
    boolean drop(int source, String app, String title, String text, long now) {
        String a = plain(app), words = plain(text).isEmpty() ? "" : plain(title) + '\n' + plain(text);
        for (int i = seen.size() - 1; i >= 0; i--) {
            Seen s = seen.get(i);
            if (now - s.at > WINDOW_MS) { seen.remove(i); continue; }
            if (s.source == source || (source != NoteModel.SRC_IOS && s.source != NoteModel.SRC_IOS)) continue;
            if ((!a.isEmpty() && a.equals(s.app) && alike(plain(text), s.text)) || (!words.isEmpty() && words.equals(s.words))) return true;
        }
        seen.add(new Seen(source, a, words, plain(text), now));
        if (seen.size() > MOST) seen.remove(0);
        return false;
    }
}
