package com.nokoding.visorlink;

/**
 * 1.12 mouse and keyboard: what a phone keyboard does to a text field, as backspaces and new text for the TV. It holds the last
 * characters typed, in memory only, because phone keyboards rewrite the word they are still composing. The cursor is always at
 * the end. Pure Java. Never stored, never logged.
 */
final class TypedText {
    static final int KEEP = 200, MOST_AT_ONCE = 500;

    /** What the TV has to do. */
    static final class Edit {
        final int back, forward;
        final String type;
        Edit(int back, int forward, String type) {
            this.back = back;
            this.forward = forward;
            this.type = type;
        }
    }

    private static final Edit NOTHING = new Edit(0, 0, "");

    private final StringBuilder text = new StringBuilder();
    private int from = -1, to = -1;

    /** The text is finished: it replaces what was composing. */
    Edit commit(String s) {
        Edit e = from < 0 ? replace(text.length(), text.length(), s) : replace(from, to, s);
        from = to = -1;
        trim();
        return e;
    }

    /** The word as it is so far: it replaces what was composing and stays open. */
    Edit compose(String s) {
        int a = from < 0 ? text.length() : from, b = from < 0 ? text.length() : to;
        Edit e = replace(a, b, s);
        from = s.isEmpty() ? -1 : a;
        to = s.isEmpty() ? -1 : a + s.length();
        trim();
        return e;
    }

    void finish() { from = to = -1; }

    /** The keyboard opens an earlier word again. */
    void region(int a, int b) {
        int x = Math.max(0, Math.min(Math.min(a, b), text.length())), y = Math.max(0, Math.min(Math.max(a, b), text.length()));
        from = x == y ? -1 : x;
        to = x == y ? -1 : y;
    }

    /** Delete around the cursor, in chars (or in code points). What is older than the kept text is deleted too. */
    Edit delete(int before, int after, boolean codePoints) {
        before = Math.max(0, Math.min(MOST_AT_ONCE, before));
        after = Math.max(0, Math.min(MOST_AT_ONCE, after));
        int len = text.length(), at = len, keys = 0, left = before;
        while (left > 0 && at > 0) {
            int cp = text.codePointBefore(at);
            at -= Character.charCount(cp);
            left -= codePoints ? 1 : Character.charCount(cp);
            keys++;
        }
        keys += Math.max(0, left);
        text.setLength(at);
        from = to = -1;
        return new Edit(keys, after, "");
    }

    /** Enter, an arrow or a new field: what was there cannot be edited any more. */
    void clear() {
        text.setLength(0);
        from = to = -1;
    }

    /** The end of the text, for the keyboard that asks what is before the cursor. */
    String before(int n) {
        int len = text.length();
        return text.substring(len - Math.max(0, Math.min(n, len)));
    }

    int length() { return text.length(); }

    private Edit replace(int a, int b, String s) {
        String old = text.toString();
        String now = old.substring(0, a) + s + old.substring(b);
        if (now.equals(old)) return NOTHING;
        int same = 0, max = Math.min(old.length(), now.length());
        while (same < max && old.charAt(same) == now.charAt(same)) same++;
        if (same > 0 && Character.isHighSurrogate(old.charAt(same - 1))) same--;
        int back = old.codePointCount(same, old.length());
        String type = now.substring(same);
        text.setLength(0);
        text.append(now);
        return new Edit(back, 0, type);
    }

    private void trim() {
        int over = text.length() - KEEP;
        if (over <= 0) return;
        if (from >= 0 && from < over) over = from;
        if (over > 0 && over < text.length() && Character.isLowSurrogate(text.charAt(over))) over--;
        if (over <= 0) return;
        text.delete(0, over);
        if (from >= 0) {
            from -= over;
            to -= over;
        }
    }
}
