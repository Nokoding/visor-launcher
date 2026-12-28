package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.List;

/** The commands typed in the ADB TERMINAL, newest last, with up and down walking. Pure Java. */
final class CommandHistory {
    static final int DEFAULT_MAX = 50;

    private final int max;
    private final List<String> items = new ArrayList<>();
    private int cursor;

    CommandHistory(int max) {
        this.max = Math.max(1, max);
    }

    /** Remembers a command. Empty text and a repeat of the last command are ignored. The cursor goes past the end. */
    void add(String cmd) {
        String c = cmd == null ? "" : cmd.trim();
        if (!c.isEmpty() && !c.contains("\n") && (items.isEmpty() || !items.get(items.size() - 1).equals(c))) {
            items.add(c);
            while (items.size() > max) items.remove(0);
        }
        cursor = items.size();
    }

    /** The next older command, or null when there is none at all. At the oldest it stays there. */
    String previous() {
        if (items.isEmpty()) return null;
        if (cursor > 0) cursor--;
        return items.get(cursor);
    }

    /** The next newer command, or "" once past the newest (an empty command line). Null when there is no history. */
    String next() {
        if (items.isEmpty()) return null;
        if (cursor < items.size() - 1) {
            cursor++;
            return items.get(cursor);
        }
        cursor = items.size();
        return "";
    }

    void clear() {
        items.clear();
        cursor = 0;
    }

    int size() { return items.size(); }

    List<String> items() { return new ArrayList<>(items); }

    /** One command per line, for private preferences. */
    String serialize() {
        StringBuilder b = new StringBuilder();
        for (String s : items) b.append(s).append('\n');
        return b.toString();
    }

    static CommandHistory parse(String stored, int max) {
        CommandHistory h = new CommandHistory(max);
        if (stored != null) {
            for (String line : stored.split("\n")) h.add(line);
        }
        return h;
    }
}
