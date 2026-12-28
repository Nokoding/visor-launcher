package com.nokoding.visorlink;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 1.11: messages on their way to the Echo. Pure Java. A burst is joined into one question (SETTLE_MS), and the next question
 * waits GAP_MS, because the Echo is still listening for a yes and Voice Monkey counts every question.
 */
final class AlexaQueue {
    static final long SETTLE_MS = 4_000, GAP_MS = 60_000, OLD_MS = 10 * 60_000;
    static final int MAX = 40;

    private final List<AlexaSpeech.Item> items = new ArrayList<>();
    private long asked = Long.MIN_VALUE / 2;

    synchronized void add(AlexaSpeech.Item i) {
        if (items.size() >= MAX) items.remove(0);
        items.add(i);
    }

    /** The notification is gone: it was read or swept away on the phone, so nobody has to be asked. */
    synchronized void remove(String key) {
        for (Iterator<AlexaSpeech.Item> it = items.iterator(); it.hasNext(); ) if (it.next().key.equals(key)) it.remove();
    }

    synchronized void clear() { items.clear(); }

    /** Milliseconds until a question is due, 0 for now, -1 when nothing waits. */
    synchronized long dueIn(long now) {
        for (Iterator<AlexaSpeech.Item> it = items.iterator(); it.hasNext(); ) if (now - it.next().at > OLD_MS) it.remove();
        if (items.isEmpty()) return -1;
        return Math.max(0, Math.max(items.get(0).at + SETTLE_MS, asked + GAP_MS) - now);
    }

    /** Everything that waits, when it is due. The gap starts here. */
    synchronized List<AlexaSpeech.Item> take(long now) {
        List<AlexaSpeech.Item> out = new ArrayList<>();
        if (dueIn(now) != 0) return out;
        out.addAll(items);
        items.clear();
        asked = now;
        return out;
    }
}
