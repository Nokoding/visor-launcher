package com.nokoding.deck;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 2.42 smart import: guesses which Deck sound a file is from the words in its name. No AI. A name is split on _ - . spaces,
 * camelCase and digits, each word adds points to the sounds it suggests, and the best sound wins. A file whose best score is
 * shared by two sounds, or that has no known word, is left out. Pure Java.
 */
final class SmartMatch {
    private SmartMatch() {}

    /** Points from which a guess is HIGH. */
    static final int SURE = 5;

    private static final class Word {
        final int ev, points;
        Word(int ev, int points) { this.ev = ev; this.points = points; }
    }

    private static final HashMap<String, List<Word>> WORDS = new HashMap<>();

    private static void of(int ev, int points, String... words) {
        for (String w : words) {
            List<Word> l = WORDS.get(w);
            if (l == null) WORDS.put(w, l = new ArrayList<>());
            l.add(new Word(ev, points));
        }
    }

    static {
        of(SoundMap.MOVE, 6, "navigation", "navigate", "move", "movement");
        of(SoundMap.MOVE, 5, "nav", "cursor");
        of(SoundMap.MOVE, 4, "hover", "focus");
        of(SoundMap.MOVE, 3, "scroll", "tick", "arrow");
        of(SoundMap.WHEEL_TICK, 6, "wheel");
        of(SoundMap.WHEEL_TICK, 5, "detent");
        of(SoundMap.WHEEL_TICK, 4, "scroll");
        of(SoundMap.WHEEL_TICK, 3, "dial");
        of(SoundMap.WHEEL_TICK, 2, "tile");
        of(SoundMap.WHEEL_TICK, 1, "tick");
        of(SoundMap.SELECT, 6, "select", "ok", "okay");
        of(SoundMap.SELECT, 5, "confirm", "accept", "activate", "activation", "enter", "return", "decide", "choose");
        of(SoundMap.SELECT, 4, "click");
        of(SoundMap.SELECT, 2, "press", "confirmation");
        of(SoundMap.BACK, 6, "back");
        of(SoundMap.BACK, 5, "cancel");
        of(SoundMap.BACK, 4, "delete", "exit", "dismiss");
        of(SoundMap.BACK, 3, "close", "previous");
        of(SoundMap.MENU_OPEN, 4, "open", "popup");
        of(SoundMap.MENU_OPEN, 3, "show", "modal");
        of(SoundMap.MENU_OPEN, 2, "menu");
        of(SoundMap.MENU_CLOSE, 4, "hide");
        of(SoundMap.MENU_CLOSE, 2, "close");
        of(SoundMap.MENU_CLOSE, 1, "menu", "modal");
        of(SoundMap.LOCK_ON, 6, "lockon", "reticle");
        of(SoundMap.LOCK_ON, 5, "target");
        of(SoundMap.LOCK_ON, 4, "lock");
        of(SoundMap.LAUNCH, 6, "launch");
        of(SoundMap.LAUNCH, 5, "boot", "startup");
        of(SoundMap.LAUNCH, 3, "start");
        of(SoundMap.LAUNCH, 1, "game");
        of(SoundMap.ERROR, 6, "error");
        of(SoundMap.ERROR, 5, "err", "deny", "denied", "negative", "fail", "failed", "failure", "invalid", "reject");
        of(SoundMap.ERROR, 4, "wrong", "bumper", "critical");
        of(SoundMap.ERROR, 3, "warning");
        of(SoundMap.MODE_GAMEPAD, 6, "gamepad");
        of(SoundMap.MODE_GAMEPAD, 5, "controller", "joystick");
        of(SoundMap.MODE_REMOTE, 6, "remote");
        of(SoundMap.TOGGLE, 6, "toggle");
        of(SoundMap.TOGGLE, 5, "switch");
        of(SoundMap.TOGGLE, 4, "checkbox");
        of(SoundMap.TOGGLE, 3, "tab");
        of(SoundMap.PACK_LOADED, 5, "loaded");
        of(SoundMap.PACK_LOADED, 4, "positive", "success");
        of(SoundMap.TEST_COMPLETE, 6, "achievement", "trophy");
        of(SoundMap.TEST_COMPLETE, 5, "fanfare");
        of(SoundMap.TEST_COMPLETE, 4, "complete", "completed");
        of(SoundMap.TEST_COMPLETE, 2, "success");
        of(SoundMap.TYPE_TICK, 6, "typing");
        of(SoundMap.TYPE_TICK, 5, "type", "keyboard", "spacebar");
        of(SoundMap.TYPE_TICK, 3, "keypress");
        of(SoundMap.TYPE_TICK, 2, "key");
        of(SoundMap.FLYOUT_OPEN, 5, "flyout");
        of(SoundMap.FLYOUT_OPEN, 4, "drawer");
        of(SoundMap.FLYOUT_OPEN, 2, "fly", "side", "panel");
        of(SoundMap.FLYOUT_CLOSE, 4, "flyout");
        of(SoundMap.FLYOUT_CLOSE, 3, "drawer");
        of(SoundMap.FLYOUT_CLOSE, 2, "fly", "side", "panel");
        of(SoundMap.NOTE, 6, "toast", "notification", "notif", "notify");
        of(SoundMap.NOTE, 5, "note", "message", "msg");
        of(SoundMap.NOTE, 4, "ping", "alert", "mention");
        of(SoundMap.NOTE, 3, "chime", "bell", "ding");
        of(SoundMap.LISTEN_START, 5, "listen", "mic", "microphone");
        of(SoundMap.LISTEN_START, 4, "voice", "record", "recording");
        of(SoundMap.LISTEN_STOP, 4, "listen", "mic", "microphone");
        of(SoundMap.LISTEN_STOP, 3, "voice", "record", "recording");
    }

    private static final String[] KNOB = {"slider", "volume", "vol", "knob", "brightness"};
    private static final String[] MIC = {"listen", "listening", "mic", "microphone", "voice", "record", "recording"};

    /** The words of a file name, lower case, without the folder, the audio ending and numbers. */
    static List<String> tokens(String path) {
        ArrayList<String> out = new ArrayList<>();
        if (path == null) return out;
        String n = path.substring(path.lastIndexOf('/') + 1);
        String low = n.toLowerCase(Locale.ROOT);
        for (String e : SoundMap.EXTS) if (low.endsWith(e)) { n = n.substring(0, n.length() - e.length()); break; }
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (!Character.isLetter(c)) { flush(out, b); continue; }
            if (b.length() > 0 && Character.isUpperCase(c)) {
                boolean afterLower = Character.isLowerCase(n.charAt(i - 1));
                boolean endOfCaps = Character.isUpperCase(n.charAt(i - 1)) && i + 1 < n.length() && Character.isLowerCase(n.charAt(i + 1));
                if (afterLower || endOfCaps) flush(out, b);
            }
            b.append(c);
        }
        flush(out, b);
        return out;
    }

    private static void flush(List<String> out, StringBuilder b) {
        if (b.length() == 0) return;
        out.add(b.toString().toLowerCase(Locale.ROOT));
        b.setLength(0);
    }

    private static boolean any(Set<String> t, String... words) {
        for (String w : words) if (t.contains(w)) return true;
        return false;
    }

    /** The points of a file name for every sound, by SoundMap event index. */
    static int[] score(String path) {
        int[] s = new int[SoundMap.EVENTS.length];
        Set<String> t = new HashSet<>(tokens(path));
        for (String w : t) {
            List<Word> l = WORDS.get(w);
            if (l != null) for (Word x : l) s[x.ev] += x.points;
        }
        // words that only mean something together
        if (any(t, "menu", "modal", "popup") && any(t, "close", "hide")) s[SoundMap.MENU_CLOSE] += 4;
        boolean drawer = any(t, "flyout", "drawer", "fly", "panel");
        if (drawer && any(t, "open", "in", "show")) s[SoundMap.FLYOUT_OPEN] += 5;
        if (drawer && any(t, "close", "out", "hide")) s[SoundMap.FLYOUT_CLOSE] += 5;
        if (any(t, MIC) && any(t, "start", "on", "begin")) s[SoundMap.LISTEN_START] += 6;
        if (any(t, MIC) && any(t, "stop", "off", "end")) s[SoundMap.LISTEN_STOP] += 8;
        if (any(t, "lock") && any(t, "on")) s[SoundMap.LOCK_ON] += 3;
        if (any(t, "keypress") && any(t, "standard")) s[SoundMap.TYPE_TICK] += 2;
        if (any(t, KNOB)) {
            s[SoundMap.SLIDER_UP] += 5;
            s[SoundMap.SLIDER_DOWN] += 5;
            if (any(t, "up", "increase", "raise", "plus")) s[SoundMap.SLIDER_UP] += 4;
            if (any(t, "down", "decrease", "lower", "minus")) s[SoundMap.SLIDER_DOWN] += 4;
        }
        return s;
    }

    /**
     * The sounds a file is matched to: the one with the most points, or none when two share the top or nothing scored. The one
     * exception: a volume or knob file that says neither up nor down fills both knobs.
     */
    static int[] best(int[] s) {
        int top = 0, n = 0, ev = -1;
        for (int i = 0; i < s.length; i++) {
            if (s[i] > top) { top = s[i]; n = 1; ev = i; }
            else if (s[i] == top && top > 0) n++;
        }
        if (top <= 0) return new int[0];
        if (n == 1) return new int[]{ev};
        if (n == 2 && s[SoundMap.SLIDER_UP] == top && s[SoundMap.SLIDER_DOWN] == top) return new int[]{SoundMap.SLIDER_UP, SoundMap.SLIDER_DOWN};
        return new int[0];
    }
}
