package com.nokoding.deck;

import java.util.ArrayList;
import java.util.Locale;

/**
 * 2.23 notifications: what one notification is, and the plain rules around it. Pure Java, no Android
 * types, so the JVM tests cover every decision. NoteHub (Android side) only feeds these functions.
 *
 * Time here is a monotonic millisecond clock the caller passes in (SystemClock.uptimeMillis on the box).
 * Note.whenMs is the notification's own wall clock time and is only ever shown.
 */
final class NoteModel {
    private NoteModel() {}

    static final int SRC_TV = 0, SRC_PHONE = 1;
    /** 2.64: an iPhone or iPad over Bluetooth. No reply and no way to open its app. */
    static final int SRC_IOS = 2;
    /** What the sender looks like: a direct message, a mention, or neither. */
    static final int PLAIN = 0, DM = 1, MENTION = 2;
    /** Per app wake rule. */
    static final int WAKE_NEVER = 0, WAKE_DM = 1, WAKE_ALWAYS = 2;
    static final String[] WAKE_NAMES = {"NEVER WAKE", "DM AND MENTION ONLY", "ALWAYS WAKE"};

    static final int MAX_TEXT = 400, MAX_STACK = 5, MAX_HISTORY = 50;
    static final long DEDUPE_MS = 3000;
    /** After Back collapses a card, a normal toast leaves after this long. */
    static final long COLLAPSED_LEAVE_MS = 3000;
    /** An expanded card with no key for this long folds back to the toast. */
    static final long EXPAND_IDLE_MS = 12000;
    static final long HOUR_MS = 3600_000L;

    static final int[] TOAST_SECONDS = {4, 6, 10, 15}, SCENE_SECONDS = {15, 30, 60, 120};
    static final int DEFAULT_TOAST_S = 6, DEFAULT_SCENE_S = 30, DEFAULT_PORT = 8765;
    static final int DND_OFF = 0, DND_HOUR = 1, DND_FOREVER = 2;
    static final String DISCORD = "com.discord";

    static final class Note {
        /** source + key, for example "tv:0|com.discord|42|null" or "ph:abc". */
        String id = "";
        int source = SRC_TV;
        String pkg = "", app = "", sender = "", conv = "", text = "";
        long whenMs;
        /** 2.38: the notification's subtext (a server or channel line). */
        String sub = "";
        /** 2.38 voice reply: the note has a reply action. replyKey and replyCollects are only for phone notes. */
        boolean canReply, replyCollects;
        String replyKey = "", deviceId = "";
        /** 2.43: where canReply came from (TV notes), the phone's Visor Link version code, why it sends no reply, and whether it can open apps. */
        String replySource = "", noReply = "";
        int linkV;
        boolean phoneOpens;
        /** 2.43: the part of the time that was left when the timer paused, -1 when there was none. */
        float pausedFrac = -1f;
        /** 2.38: Android side objects, opaque here: how to send a reply to a TV note, and the sender's picture. */
        Object replyHandle, avatar;
        boolean persistent, call, dm, mention, group;
        /** 2.64: the sender asked for no sound and no wake. */
        boolean silent;
        // state kept by NoteStore
        long postedAt, shownUntil, shownFrom;
        boolean toast, unread = true;

        Note() {}

        Note(int source, String key) {
            this.source = source;
            this.id = (source == SRC_PHONE ? "ph:" : source == SRC_IOS ? "ios:" : "tv:") + (key == null ? "" : key);
        }

        int kind() { return classify(dm, mention); }
    }

    // ------------------------------------------------------------------ text

    /** Caps a string: control characters become spaces, runs of spaces fold, the result is trimmed and cut to max. Never null. */
    static String clean(String s, int max) {
        if (s == null || max <= 0) return "";
        StringBuilder b = new StringBuilder(Math.min(s.length(), max));
        boolean sp = true;
        for (int i = 0; i < s.length() && b.length() < max; i++) {
            char c = s.charAt(i);
            if (c < 32 || c == 127 || c == 0x2028 || c == 0x2029 || (c >= 0x202A && c <= 0x202E) || (c >= 0x2066 && c <= 0x2069)) c = ' ';
            if (c == ' ') {
                if (sp) continue;
                sp = true;
            } else {
                sp = false;
            }
            b.append(c);
        }
        int n = b.length();
        while (n > 0 && b.charAt(n - 1) == ' ') n--;
        b.setLength(n);
        // do not cut a surrogate pair in half
        if (n > 0 && Character.isHighSurrogate(b.charAt(n - 1))) b.setLength(n - 1);
        return b.toString();
    }

    // ------------------------------------------------------------------ rules

    static int classify(boolean dm, boolean mention) {
        if (mention) return MENTION;
        return dm ? DM : PLAIN;
    }

    /** Persistent notes never leave on a timer: an ongoing flag, a call, alarm, progress or transport category, or an app on the KEEP list. */
    static boolean persistent(boolean ongoing, String category, boolean keepApp) {
        if (ongoing || keepApp) return true;
        return "call".equals(category) || "alarm".equals(category) || "progress".equals(category) || "transport".equals(category);
    }

    static boolean isCall(String category) { return "call".equals(category); }

    private static boolean systemPackage(String pkg) {
        return pkg == null || pkg.isEmpty() || pkg.equals("android") || pkg.equals("com.android.systemui") || pkg.equals("com.google.android.tvlauncher");
    }

    /**
     * The TV listener's filter: true when Deck should ignore this notification. Deck's own, the system's,
     * group summaries, empty ones, ongoing ones (media sessions, downloads, running timers) unless they are a call,
     * an alarm or an app on KEEP, and the quiet system categories.
     */
    static boolean ignore(String pkg, String self, String category, boolean ongoing, boolean groupSummary, boolean emptyText, boolean keepApp) {
        if (systemPackage(pkg) || (self != null && self.equals(pkg))) return true;
        if (groupSummary || emptyText) return true;
        if (keepApp) return false;
        if ("call".equals(category) || "alarm".equals(category)) return false;
        if (ongoing) return true;
        return "transport".equals(category) || "progress".equals(category) || "sys".equals(category)
                || "service".equals(category) || "status".equals(category) || "err".equals(category);
    }

    /** The rule an app starts with: Discord wakes for DMs and mentions, every other app never wakes. */
    static int defaultRule(String pkg) { return DISCORD.equals(pkg) ? WAKE_DM : WAKE_NEVER; }

    /** The wake rule on its own, ignoring Do Not Disturb and mutes. */
    static boolean ruleAllows(int rule, boolean dm, boolean mention) {
        switch (rule) {
            case WAKE_ALWAYS: return true;
            case WAKE_DM: return dm || mention;
            default: return false;
        }
    }

    /** Whether this note may wake a sleeping TV. Do Not Disturb and a muted app always win. */
    static boolean mayWake(int rule, boolean dm, boolean mention, boolean dnd, boolean muted) {
        return !dnd && !muted && ruleAllows(rule, dm, mention);
    }

    /** Whether a pop up may show at all (on a TV that is already on). */
    static boolean mayPop(boolean enabled, boolean dnd, boolean muted) { return enabled && !dnd && !muted; }

    /** DND state from the stored value: 0 off, -1 until turned off, otherwise the wall clock time it ends. */
    static boolean dndActive(long until, long wallNow) { return until == -1 || (until > 0 && wallNow < until); }

    static long dndUntil(int mode, long wallNow) {
        switch (mode) {
            case DND_HOUR: return wallNow + HOUR_MS;
            case DND_FOREVER: return -1;
            default: return 0;
        }
    }

    static int dndMode(long until, long wallNow) {
        if (until == -1) return DND_FOREVER;
        return until > 0 && wallNow < until ? DND_HOUR : DND_OFF;
    }

    /** How long a normal toast shows, in ms. Persistent notes and calls return 0, which means no limit. */
    static long toastMs(boolean persistent, boolean call, int seconds) {
        if (persistent || call) return 0;
        return clampToast(seconds) * 1000L;
    }

    static int clampToast(int s) { return snap(s, TOAST_SECONDS, DEFAULT_TOAST_S); }

    static int clampScene(int s) { return snap(s, SCENE_SECONDS, DEFAULT_SCENE_S); }

    private static int snap(int s, int[] allowed, int def) {
        for (int a : allowed) if (a == s) return s;
        return def;
    }

    static int stepOf(int s, int[] allowed) {
        for (int i = 0; i < allowed.length; i++) if (allowed[i] == s) return i;
        return -1;
    }

    static int clampPort(int p) { return p >= 1024 && p <= 65535 ? p : DEFAULT_PORT; }

    /** Time text for a card from the note's wall clock: "09:41" or "9:41 PM". */
    static String timeText(long whenMs, long zoneOffsetMs, boolean is24) {
        if (whenMs <= 0) return "";
        long sec = Math.floorMod(Math.floorDiv(whenMs + zoneOffsetMs, 1000L), 86400L);
        int h = (int) (sec / 3600), m = (int) (sec / 60 % 60);
        if (is24) return String.format(Locale.ROOT, "%02d:%02d", h, m);
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return String.format(Locale.ROOT, "%d:%02d %s", h12, m, h < 12 ? "AM" : "PM");
    }

    // ------------------------------------------------------------------ the list

    /** Result of NoteStore.post. */
    static final int ADDED = 0, UPDATED = 1;

    /**
     * The notes Deck holds: newest first, at most MAX_HISTORY. A subset is "toasting": the pop up stack,
     * at most MAX_STACK, newest on top. Pure: callers pass the monotonic clock.
     */
    static final class Store {
        final ArrayList<Note> list = new ArrayList<>();

        Note find(String id) {
            if (id == null) return null;
            for (Note n : list) if (n.id.equals(id)) return n;
            return null;
        }

        /** The newest note with this id (a repeat of the same key inside DEDUPE_MS updates it). */
        private Note recent(String id, long now) {
            for (Note n : list) if (n.id.equals(id)) return now - n.postedAt <= DEDUPE_MS ? n : null;
            return null;
        }

        /**
         * Adds a note, or updates the card of the same key that came less than DEDUPE_MS ago.
         * @param toast  show it in the pop up stack
         * @param limitMs how long, 0 for no limit (persistent)
         * @return ADDED or UPDATED
         */
        int post(Note n, long now, boolean toast, long limitMs) {
            Note old = recent(n.id, now);
            // 2.43: a later post that brings the reply action updates the card that is still up, it is not a second card
            if (old == null && n.canReply) { Note up = find(n.id); if (up != null && up.toast && !up.canReply) old = up; }
            int res = ADDED;
            if (old != null) {
                list.remove(old);
                old.sender = n.sender; old.conv = n.conv; old.text = n.text; old.app = n.app; old.pkg = n.pkg;
                old.whenMs = n.whenMs; old.dm = n.dm; old.mention = n.mention; old.group = n.group;
                old.persistent = n.persistent; old.call = n.call; old.silent = n.silent;
                old.sub = n.sub; old.deviceId = n.deviceId; old.avatar = n.avatar;
                old.linkV = n.linkV; old.phoneOpens = n.phoneOpens;
                // 2.43: a TV app's update without its reply action keeps the one the card already had
                if (n.canReply || n.source == SRC_PHONE || !old.canReply) {
                    old.canReply = n.canReply; old.replyCollects = n.replyCollects; old.replyKey = n.replyKey; old.replyHandle = n.replyHandle;
                    old.replySource = n.replySource; old.noReply = n.noReply;
                }
                old.unread = true;
                n = old;
                res = UPDATED;
            }
            n.postedAt = now;
            n.toast = toast;
            n.shownUntil = toast && limitMs > 0 ? now + limitMs : 0;
            n.shownFrom = now;
            n.pausedFrac = -1f;
            list.add(0, n);
            while (list.size() > MAX_HISTORY) list.remove(list.size() - 1);
            trimStack();
            return res;
        }

        /** More than MAX_STACK pop ups: the oldest ones stay in the list but leave the stack. */
        private void trimStack() {
            int seen = 0;
            for (Note n : list) {
                if (!n.toast) continue;
                if (++seen > MAX_STACK) n.toast = false;
            }
        }

        /** The pop up stack, newest first. */
        ArrayList<Note> toasts() {
            ArrayList<Note> out = new ArrayList<>();
            for (Note n : list) if (n.toast) out.add(n);
            return out;
        }

        int toastCount() {
            int c = 0;
            for (Note n : list) if (n.toast) c++;
            return c;
        }

        void markAllRead() {
            for (Note n : list) n.unread = false;
        }

        int unread() {
            int c = 0;
            for (Note n : list) if (n.unread) c++;
            return c;
        }

        /** Takes a note out of the pop up stack. It stays in the list. */
        boolean dismiss(String id) {
            Note n = find(id);
            if (n == null || !n.toast) return false;
            n.toast = false;
            n.pausedFrac = -1f;
            n.shownUntil = 0;
            return true;
        }

        boolean remove(String id) {
            Note n = find(id);
            return n != null && list.remove(n);
        }

        /** Removes every note of an app (after MUTE). @return how many. */
        int removeToastsOf(String pkg) {
            int c = 0;
            for (Note n : list) if (n.toast && n.pkg.equals(pkg)) { n.toast = false; n.shownUntil = 0; c++; }
            return c;
        }

        void clear() { list.clear(); }

        void clearToasts() { for (Note n : list) { n.toast = false; n.shownUntil = 0; } }

        /** Pop ups whose time is up leave the stack. @return true if any left. */
        boolean expire(long now) {
            boolean any = false;
            for (Note n : list) {
                if (n.toast && n.shownUntil > 0 && now >= n.shownUntil) { n.toast = false; n.shownUntil = 0; any = true; }
            }
            return any;
        }

        /** 2.32: the pop ups whose time is up at now, the ones expire(now) is about to take out. The caller starts the clear animation for them first. */
        ArrayList<Note> expiring(long now) {
            ArrayList<Note> out = new ArrayList<>();
            for (Note n : list) if (n.toast && n.shownUntil > 0 && now >= n.shownUntil) out.add(n);
            return out;
        }

        /** The soonest end among timed pop ups, or -1 when none has a timer. */
        long nextExpiry() {
            long best = -1;
            for (Note n : list) if (n.toast && n.shownUntil > 0 && (best < 0 || n.shownUntil < best)) best = n.shownUntil;
            return best;
        }

        /**
         * Starts a timer of limitMs on one pop up. After a pause the fill goes on from where it stopped and reaches the end
         * at the new time, so it never jumps back.
         */
        private static void arm(Note n, long now, long limitMs) {
            float left = n.shownUntil == 0 ? n.pausedFrac : -1f;
            n.pausedFrac = -1f;
            if (limitMs <= 0) { n.shownUntil = 0; n.shownFrom = now; return; }
            n.shownUntil = now + limitMs;
            n.shownFrom = left > 0.02f && left <= 1f ? n.shownUntil - Math.round(limitMs / (double) left) : now;
        }

        /** Back collapsed the card: every normal pop up leaves after COLLAPSED_LEAVE_MS. Persistent ones stay. */
        void leaveSoon(long now) {
            for (Note n : list) if (n.toast && !n.persistent && !n.call) arm(n, now, COLLAPSED_LEAVE_MS);
        }

        /** The user touched a card: normal pop ups wait again for a full toast time. */
        void rearm(long now, long limitMs) {
            for (Note n : list) if (n.toast && !n.persistent && !n.call) arm(n, now, limitMs);
        }

        /** An expanded card or an open flyout waits for the user: nothing times out, the fill stands still. */
        void freeze(long now) {
            for (Note n : list) {
                if (!n.toast || n.shownUntil <= 0) continue;
                n.pausedFrac = NoteDrain.fraction(n.shownUntil, n.shownFrom, n.pausedFrac, now);
                n.shownUntil = 0;
            }
        }

        /**
         * 2.43: nothing holds the cards any more, so no timed pop up may be left without a timer. A failed OPEN APP used to
         * close the flyout and leave the card frozen for good. @return true when a timer was started
         */
        boolean settle(boolean held, long now, long limitMs) {
            if (held || limitMs <= 0) return false;
            boolean any = false;
            for (Note n : list) {
                if (!n.toast || n.persistent || n.call || n.shownUntil != 0) continue;
                arm(n, now, limitMs);
                any = true;
            }
            return any;
        }

        int indexOfToast(String id) {
            int i = 0;
            for (Note n : list) {
                if (!n.toast) continue;
                if (n.id.equals(id)) return i;
                i++;
            }
            return -1;
        }
    }
}
