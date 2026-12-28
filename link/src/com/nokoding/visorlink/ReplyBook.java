package com.nokoding.visorlink;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 1.3: what the phone remembers for voice reply. A map from note id to the live notification action (an opaque handle, so this
 * stays pure), the reply ids already handled, and the texts just sent, so the app's own echo is not mirrored back to the TV.
 * Memory only. All methods are thread safe.
 */
final class ReplyBook {
    static final int MAX_NOTES = 60, MAX_HANDLED = 100;
    static final long ECHO_MS = 60_000L;

    static final class Entry {
        final String replyKey;
        final Object handle;
        Entry(String replyKey, Object handle) { this.replyKey = replyKey; this.handle = handle; }
    }

    private static final class Echo {
        final String text;
        final long at;
        Echo(String text, long at) { this.text = text; this.at = at; }
    }

    private static <V> LinkedHashMap<String, V> capped(final int max) {
        return new LinkedHashMap<String, V>(16, 0.75f, false) {
            @Override protected boolean removeEldestEntry(Map.Entry<String, V> e) { return size() > max; }
        };
    }

    private final LinkedHashMap<String, Entry> notes = capped(MAX_NOTES);
    private final LinkedHashMap<String, Boolean> handled = capped(MAX_HANDLED);
    private final LinkedHashMap<String, Echo> echoes = capped(MAX_NOTES);
    private long lastRepliableAt = -1;
    private long lastSentAt = -1;

    /** 1.4: what OPEN APP on the TV can open for a note: its own tap action (opaque here) and its package. */
    static final class Target {
        final String pkg;
        final Object tap;
        Target(String pkg, Object tap) { this.pkg = pkg; this.tap = tap; }
    }

    private final LinkedHashMap<String, Target> targets = capped(MAX_NOTES);
    private final LinkedHashMap<String, Boolean> packages = capped(MAX_HANDLED);
    private final LinkedHashMap<String, Boolean> tapped = capped(MAX_HANDLED);

    /** Any note is being sent to the TV. It starts a fresh polling window, so an open request is heard. */
    synchronized void sent(String noteId, String pkg, Object tap, long now) {
        targets.remove(noteId);
        targets.put(noteId, new Target(pkg, tap));
        packages.put(pkg, true);
        lastSentAt = now;
    }

    synchronized Target target(String noteId) { return targets.get(noteId); }

    /** The TV may only open an app it got a note from, or one that is ticked for forwarding. */
    synchronized boolean allows(String pkg, java.util.Set<String> forwarded) {
        return pkg != null && !pkg.isEmpty() && (packages.containsKey(pkg) || (forwarded != null && forwarded.contains(pkg)));
    }

    synchronized long lastActivityAt() { return Math.max(lastSentAt, lastRepliableAt); }

    synchronized void markTapped(String id) { tapped.put(id, true); }

    synchronized boolean wasTapped(String id) { return tapped.containsKey(id); }

    /** A repliable note is being sent to the TV. It starts a fresh polling window. */
    synchronized void put(String noteId, String replyKey, Object handle, long now) {
        notes.remove(noteId); // back to the newest place
        notes.put(noteId, new Entry(replyKey, handle));
        lastRepliableAt = now;
    }

    /** The notification was posted again but not sent. Keeps the newest action, only for a note the TV already has. */
    synchronized void refresh(String noteId, String replyKey, Object handle) {
        if (notes.containsKey(noteId)) notes.put(noteId, new Entry(replyKey, handle));
    }

    /** The action for this note, or null when the notification is gone or the TV names another action. */
    synchronized Entry find(String noteId, String replyKey) {
        Entry e = notes.get(noteId);
        return e != null && e.replyKey.equals(replyKey) ? e : null;
    }

    synchronized void remove(String noteId) { notes.remove(noteId); targets.remove(noteId); }

    synchronized void clear() { notes.clear(); targets.clear(); packages.clear(); lastRepliableAt = -1; lastSentAt = -1; }

    synchronized boolean isEmpty() { return notes.isEmpty(); }

    synchronized int size() { return notes.size(); }

    /** When the last repliable note was sent, or -1. */
    synchronized long lastRepliableAt() { return lastRepliableAt; }

    /** null when this reply id is new, else what became of it the first time. */
    synchronized Boolean handled(String replyId) { return handled.get(replyId); }

    synchronized void markHandled(String replyId, boolean ok) { handled.put(replyId, ok); }

    synchronized void sentText(String noteId, String text, long now) { echoes.put(noteId, new Echo(text, now)); }

    /** True when the text of this notification is the reply the TV just sent through it. */
    synchronized boolean isEcho(String noteId, String text, long now) {
        Echo e = echoes.get(noteId);
        return e != null && text != null && now - e.at < ECHO_MS && text.trim().equals(e.text.trim());
    }
}
