package com.nokoding.deck;

import java.util.Locale;

/**
 * 2.67 mouse and keyboard: is a text field focused on the TV? Pure Java. It is fed only focus and window events, with the
 * package, the class and, for a field, its kind. It never sees what a field holds. "On" is told at once, "off" waits a
 * moment and asks the field again first, so a window that blinks or the TV's own keyboard opening does not close the
 * phone's keyboard.
 */
final class VmkFocus {
    static final int UNKNOWN = 0, TEXT = 1, NUMBER = 2, WEB = 3, SEARCH = 4, PASSWORD = 5;
    static final long LOST_MS = 1_200, KEYBOARD_MS = 3_000;

    interface Out {
        /** Send FOCUS to the phone. */
        void focus(boolean on, int kind);
        /** Call due() again in this long. */
        void later(long ms);
        /** True while the field last reported still has the input focus. */
        boolean still();
    }

    private final Out out;
    private boolean on;
    private int kind;
    /** The app the field is in. */
    private String owner = "";
    private long lostAt, holdUntil;

    VmkFocus(Out out) { this.out = out; }

    /** True when this view class can be a text field. Asked first, so most focus moves cost nothing more. */
    static boolean field(CharSequence cls) {
        if (cls == null) return false;
        String c = cls.toString();
        return c.contains("EditText") || c.contains("AutoComplete");
    }

    /** The kind from a field's input type (android.text.InputType) and its hint, which is the app's own label. */
    static int kind(int inputType, boolean password, CharSequence hint) {
        int cls = inputType & 0xF, var = inputType & 0xFF0;
        if (password || (cls == 1 && (var == 0x80 || var == 0x90 || var == 0xE0)) || (cls == 2 && var == 0x10)) return PASSWORD;
        if (cls == 2 || cls == 3) return NUMBER;
        if (cls == 1 && var == 0x10) return WEB;
        if ((cls == 1 && var == 0xB0) || (hint != null && hint.toString().toLowerCase(Locale.ROOT).contains("search"))) return SEARCH;
        return cls == 1 ? TEXT : UNKNOWN;
    }

    /** A text field has the focus now. */
    void fieldFocused(String pkg, int k) {
        owner = pkg;
        lostAt = 0;
        if (on && kind == k) return;
        on = true;
        kind = k;
        out.focus(true, k);
    }

    /** Something that is no text field took the focus. */
    void otherFocused(long now) { maybeLost(now); }

    /** Another window came up. One of the field's own app changes nothing by itself unless the field is gone later. */
    void window(long now) { maybeLost(now); }

    /** The phone opened or closed its keyboard: the TV's screens may rebuild, so nothing is called lost for a while. */
    void keyboard(long now) {
        holdUntil = now + KEYBOARD_MS;
        if (lostAt != 0 && lostAt < holdUntil) lostAt = holdUntil;
    }

    private void maybeLost(long now) {
        if (!on || lostAt != 0) return;
        lostAt = Math.max(now + LOST_MS, holdUntil);
        out.later(lostAt - now);
    }

    void due(long now) {
        if (lostAt == 0) return;
        if (now < lostAt) {
            out.later(lostAt - now);
            return;
        }
        lostAt = 0;
        if (!on || out.still()) return;
        on = false;
        kind = 0;
        out.focus(false, UNKNOWN);
    }

    String owner() { return owner; }
}
