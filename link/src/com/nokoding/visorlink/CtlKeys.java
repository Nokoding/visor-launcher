package com.nokoding.visorlink;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.12 mouse and keyboard: what was typed on the phone as messages for the TV. A character that a US keyboard has goes as its
 * HID key, everything else as TEXT. Pure Java. Nothing here is stored or logged.
 */
final class CtlKeys {
    private CtlKeys() {}

    static final int SHIFT = 0x100;
    /** A longer piece than this at once is a paste, and goes as TEXT. */
    static final int PASTE_FROM = 40;

    private static final String PLAIN = "-=[]\\;'`,./", SHIFTED = "_+{}|:\"~<>?";
    private static final int[] PUNCT = {0x2D, 0x2E, 0x2F, 0x30, 0x31, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38};
    private static final String DIGITS = "1234567890", OVER_DIGITS = "!@#$%^&*()";

    /** The HID usage of a character on a US keyboard, with SHIFT added when it needs it. -1 when there is no key. */
    static int usage(char c) {
        if (c >= 'a' && c <= 'z') return 0x04 + c - 'a';
        if (c >= 'A' && c <= 'Z') return SHIFT | (0x04 + c - 'A');
        if (c == ' ') return 0x2C;
        if (c == '\n') return CtlMsg.ENTER;
        if (c == '\t') return CtlMsg.TAB;
        int i = DIGITS.indexOf(c);
        if (i >= 0) return 0x1E + i;
        i = OVER_DIGITS.indexOf(c);
        if (i >= 0) return SHIFT | (0x1E + i);
        i = PLAIN.indexOf(c);
        if (i >= 0) return PUNCT[i];
        i = SHIFTED.indexOf(c);
        if (i >= 0) return SHIFT | PUNCT[i];
        return -1;
    }

    /** Down and up, with shift around it when the usage says so. */
    static void tap(int usage, List<byte[]> out) {
        boolean shift = (usage & SHIFT) != 0;
        int u = usage & ~SHIFT;
        if (shift) out.add(CtlMsg.key(CtlMsg.LEFT_SHIFT, true));
        out.add(CtlMsg.key(u, true));
        out.add(CtlMsg.key(u, false));
        if (shift) out.add(CtlMsg.key(CtlMsg.LEFT_SHIFT, false));
    }

    /**
     * Adds the messages for some typed text. canPaste is the TV's "text" answer: without it what has no key is left out.
     * Returns how many characters were left out.
     */
    static int type(String s, boolean canPaste, List<byte[]> out) {
        if (s == null || s.isEmpty()) return 0;
        s = s.replace("\r\n", "\n").replace('\r', '\n');
        if (canPaste && s.length() > PASTE_FROM) {
            paste(s, out);
            return 0;
        }
        int left = 0;
        StringBuilder other = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            i += Character.charCount(cp);
            int u = cp < 128 ? usage((char) cp) : -1;
            if (u < 0) {
                // control characters and half a surrogate pair are not text
                boolean real = cp >= 32 && cp != 127 && (cp < 0xD800 || cp > 0xDFFF);
                if (real && canPaste) other.appendCodePoint(cp);
                else if (real) left++;
                continue;
            }
            flush(other, out);
            tap(u, out);
        }
        flush(other, out);
        return left;
    }

    private static void flush(StringBuilder other, List<byte[]> out) {
        if (other.length() == 0) return;
        paste(other.toString(), out);
        other.setLength(0);
    }

    /** TEXT messages of at most 1000 bytes, never cut inside a character. */
    static void paste(String s, List<byte[]> out) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        for (int from = 0; from < b.length; ) {
            int end = Math.min(b.length, from + CtlMsg.TEXT_MAX);
            while (end < b.length && (b[end] & 0xC0) == 0x80) end--;
            out.add(CtlMsg.text(b, from, end - from));
            from = end;
        }
    }

    /** The messages for one change of the phone's text field: backspaces, forward deletes, then the new text. */
    static List<byte[]> edit(TypedText.Edit e, boolean canPaste) {
        ArrayList<byte[]> out = new ArrayList<>();
        for (int i = 0; i < e.back; i++) tap(CtlMsg.BACKSPACE, out);
        for (int i = 0; i < e.forward; i++) tap(CtlMsg.DELETE, out);
        type(e.type, canPaste, out);
        return out;
    }
}
