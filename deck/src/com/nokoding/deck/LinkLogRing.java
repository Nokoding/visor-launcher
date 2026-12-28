package com.nokoding.deck;

import java.util.ArrayList;

/**
 * 2.29: the ring buffer behind the LINK LOG. It keeps the newest lines and drops the oldest. Pure Java, no Android types.
 * A line is cleaned when it goes in (one line, plain printable text, at most LINE_MAX characters), so the saved file can
 * never hold a line break from outside, and a long value cannot grow the file.
 */
final class LinkLogRing {
    static final int DEFAULT_MAX = 400, LINE_MAX = 200;

    private final String[] buf;
    private int head, size;   // head is the oldest line

    LinkLogRing(int max) { buf = new String[Math.max(1, max)]; }

    int capacity() { return buf.length; }

    int size() { return size; }

    /** One line of plain text: no line breaks or control characters, no long dashes, trimmed, cut to LINE_MAX. Never null. */
    static String clean(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(Math.min(s.length(), LINE_MAX + 4));
        boolean space = false;
        for (int i = 0; i < s.length() && b.length() < LINE_MAX; i++) {
            char c = s.charAt(i);
            if (c == '\u2014' || c == '\u2013') c = '-';
            if (c < 32 || c == 127 || Character.isISOControl(c)) c = ' ';
            if (c == ' ') {
                if (space || b.length() == 0) continue;
                space = true;
            } else {
                space = false;
            }
            b.append(c);
        }
        int n = b.length();
        while (n > 0 && b.charAt(n - 1) == ' ') n--;
        b.setLength(n);
        return b.toString();
    }

    /** Adds a line. Returns the cleaned line that was stored, or null when nothing was left of it. */
    String add(String line) {
        String c = clean(line);
        if (c.isEmpty()) return null;
        if (size < buf.length) {
            buf[(head + size) % buf.length] = c;
            size++;
        } else {
            buf[head] = c;
            head = (head + 1) % buf.length;
        }
        return c;
    }

    /** 0 is the oldest line. Null outside the range. */
    String get(int i) { return i < 0 || i >= size ? null : buf[(head + i) % buf.length]; }

    /** The newest lines first, at most limit of them. */
    ArrayList<String> newestFirst(int limit) {
        ArrayList<String> out = new ArrayList<>();
        for (int i = size - 1; i >= 0 && out.size() < limit; i--) out.add(get(i));
        return out;
    }

    void clear() {
        java.util.Arrays.fill(buf, null);
        head = 0;
        size = 0;
    }

    /** The whole ring as text, oldest first, one line each. */
    String toText() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < size; i++) b.append(get(i)).append('\n');
        return b.toString();
    }

    /** Reads text made by toText, or an appended file, keeping the newest max lines. Bad lines are cleaned, empty ones skipped. */
    static LinkLogRing fromText(String text, int max) {
        LinkLogRing r = new LinkLogRing(max);
        if (text == null) return r;
        int from = 0, n = text.length();
        while (from < n) {
            int to = text.indexOf('\n', from);
            if (to < 0) to = n;
            r.add(text.substring(from, to));
            from = to + 1;
        }
        return r;
    }
}
