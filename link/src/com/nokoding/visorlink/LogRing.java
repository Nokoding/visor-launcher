package com.nokoding.visorlink;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/** 1.3 LINK LOG, the pure part: the newest MAX lines. Callers never pass note text, titles or tokens. */
final class LogRing {
    static final int MAX = 200, MAX_LINE = 160;
    private final ArrayDeque<String> lines = new ArrayDeque<String>();

    synchronized void add(String line) {
        if (line == null) return;
        String s = line.replace('\n', ' ').replace('\r', ' ');
        lines.addLast(s.length() > MAX_LINE ? s.substring(0, MAX_LINE) : s);
        while (lines.size() > MAX) lines.removeFirst();
    }

    synchronized void load(String text) {
        lines.clear();
        if (text == null) return;
        for (String s : text.split("\n")) if (!s.isEmpty()) add(s);
    }

    synchronized String save() {
        StringBuilder b = new StringBuilder();
        for (String s : lines) b.append(s).append('\n');
        return b.toString();
    }

    synchronized List<String> newestFirst() {
        ArrayList<String> out = new ArrayList<String>(lines.size());
        for (java.util.Iterator<String> i = lines.descendingIterator(); i.hasNext(); ) out.add(i.next());
        return out;
    }

    synchronized void clear() { lines.clear(); }
}
