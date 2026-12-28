package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 2.42 smart import: what the review screen shows and saves. Every Deck sound has a list of choices: BUILT-IN first, then the
 * files that match it (best first), then every other audio file of the pack. Pure Java (org.json), so the JVM tests cover it.
 */
final class SmartReview {
    static final int NONE = 0, LOW = 1, HIGH = 2;
    static final String[] MARKS = {"NONE", "LOW", "HIGH"};
    /** The pack.json member that says a person chose these files in Deck: only its mappings count. */
    static final String PICKS = "deck_picks";

    final String pack;
    /** By event: the files to step through. Index 0 is null, which is Deck's own sound. */
    final String[][] options = new String[SoundMap.EVENTS.length][];
    /** By event: the confidence of each option. */
    private final int[][] conf = new int[SoundMap.EVENTS.length][];
    private final int[] sel = new int[SoundMap.EVENTS.length], start = new int[SoundMap.EVENTS.length];
    private String author = "", version = "";

    private SmartReview(String pack) { this.pack = pack; }

    /** The pack's audio files that Deck can name, in a fixed order. */
    static String[] audio(String[] files) {
        ArrayList<String> out = new ArrayList<>();
        if (files != null) for (String f : files) {
            if (!SoundMap.packPath(f)) continue;
            String l = f.toLowerCase(Locale.ROOT);
            for (String e : SoundMap.EXTS) if (l.endsWith(e)) { out.add(f); break; }
        }
        String[] a = out.toArray(new String[0]);
        Arrays.sort(a, String.CASE_INSENSITIVE_ORDER);
        return a;
    }

    /** A name Deck already knows: one of its own, or a Steam Deck one. */
    static boolean known(String file) {
        String stem = SteamSounds.stem(file);
        if (SoundMap.index(stem) >= 0 || stem.startsWith("deck_ui_") || stem.startsWith("confirmation_")) return true;
        for (String[] names : SteamSounds.NAMES) for (String n : names) if (SteamSounds.stem(n).equals(stem)) return true;
        return false;
    }

    static boolean saved(String json) {
        JSONObject o = parse(json);
        return o != null && o.optBoolean(PICKS, false);
    }

    private static JSONObject parse(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            return new JSONObject(json.startsWith("\uFEFF") ? json.substring(1) : json);
        } catch (Exception bad) {
            return null;
        }
    }

    /**
     * True when a pack should go through the review: it has no pack.json and some file name Deck does not know, or its
     * pack.json and names give Deck no sound at all. A pack saved by the review, or a music pack, never does.
     */
    static boolean needed(String packName, String[] files, String json) {
        String[] a = audio(files);
        if (a.length == 0) return false;
        if (json == null) {
            for (String f : a) if (!known(f)) return true;
            return false;
        }
        if (saved(json)) return false;
        SoundMap m = SoundMap.resolve(packName, files, json);
        return !m.music && m.found() == 0;
    }

    /** files are the pack's usable files (relative paths), json its pack.json or null. */
    static SmartReview of(String packName, String[] files, String json) {
        SmartReview r = new SmartReview(packName);
        String[] a = audio(files);
        boolean saved = saved(json);
        // exact names first (or what was saved before), the words only fill what is left
        SoundMap exact = SoundMap.resolve(packName, a, saved ? json : null);
        JSONObject o = parse(json);
        if (o != null) {
            r.author = o.optString("author", "");
            r.version = o.optString("version", "");
        }
        int[][] scores = new int[a.length][], best = new int[a.length][];
        for (int i = 0; i < a.length; i++) {
            scores[i] = SmartMatch.score(a[i]);
            // a file with a name Deck knows is what that name says, so its words do not move it elsewhere
            best[i] = known(a[i]) ? new int[0] : SmartMatch.best(scores[i]);
        }
        for (int ev = 0; ev < SoundMap.EVENTS.length; ev++) {
            final int e = ev;
            ArrayList<Integer> match = new ArrayList<>();
            for (int i = 0; i < a.length; i++) for (int b : best[i]) if (b == ev) match.add(i);
            // more points first, then the shorter name, then the alphabet
            match.sort((x, y) -> scores[x][e] != scores[y][e] ? scores[y][e] - scores[x][e]
                    : SmartMatch.tokens(a[x]).size() != SmartMatch.tokens(a[y]).size() ? SmartMatch.tokens(a[x]).size() - SmartMatch.tokens(a[y]).size()
                    : a[x].compareToIgnoreCase(a[y]));
            LinkedHashSet<String> list = new LinkedHashSet<>();
            String first = exact.file[ev];
            if (first != null) list.add(first);
            for (int i : match) list.add(a[i]);
            int matched = list.size();
            for (String f : a) list.add(f);
            String[] opt = new String[list.size() + 1];
            int[] c = new int[opt.length];
            int k = 1;
            for (String f : list) {
                opt[k] = f;
                if (f.equals(first)) c[k] = HIGH;
                else c[k] = k <= matched && scores[indexOf(a, f)][ev] >= SmartMatch.SURE ? HIGH : LOW;
                k++;
            }
            // two files with the same points: Deck takes one and is not sure of it
            if (first == null && match.size() > 1 && scores[match.get(0)][ev] == scores[match.get(1)][ev]) c[1] = LOW;
            r.options[ev] = opt;
            r.conf[ev] = c;
            // a saved BUILT-IN stays BUILT-IN
            r.sel[ev] = first != null || (!saved && !match.isEmpty()) ? 1 : 0;
            r.start[ev] = r.sel[ev];
        }
        return r;
    }

    private static int indexOf(String[] a, String f) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(f)) return i;
        return -1;
    }

    int selected(int ev) { return sel[ev]; }

    void select(int ev, int i) { if (i >= 0 && i < options[ev].length) sel[ev] = i; }

    /** The chosen file, or null for Deck's own sound. */
    String file(int ev) { return options[ev][sel[ev]]; }

    int confidence(int ev) { return conf[ev][sel[ev]]; }

    /** PUT IT BACK: every sound as it was when the screen opened. */
    void reset() { System.arraycopy(start, 0, sel, 0, sel.length); }

    int found() {
        int n = 0;
        for (int i = 0; i < sel.length; i++) if (file(i) != null) n++;
        return n;
    }

    /** The row values of one sound: the confidence mark first, so a long name never hides it. */
    String[] choices(int ev) {
        String[] out = new String[options[ev].length];
        for (int i = 0; i < out.length; i++) {
            String f = options[ev][i];
            out[i] = f == null ? MARKS[NONE] + "  BUILT-IN" : MARKS[conf[ev][i]] + "  " + f.substring(f.lastIndexOf('/') + 1).toUpperCase(Locale.ROOT);
        }
        return out;
    }

    /** The pack.json to save: the standard form, one mappings entry per Deck sound. */
    String json() {
        try {
            JSONObject o = new JSONObject(), m = new JSONObject();
            o.put("name", pack);
            if (!author.isEmpty()) o.put("author", author);
            if (!version.isEmpty()) o.put("version", version);
            o.put("manifest_version", 2);
            o.put(PICKS, true);
            for (int i = 0; i < SoundMap.EVENTS.length; i++) {
                JSONArray a = new JSONArray();
                if (file(i) != null) a.put(file(i));
                m.put(SoundMap.EVENTS[i] + ".wav", a);
            }
            o.put("mappings", m);
            return o.toString(2);
        } catch (Exception impossible) {
            return null;
        }
    }

    /** The sections of the review screen, so no tab is a long list. */
    static final String[] TABS = {"MOVING", "MENUS", "ALERTS", "OTHER"};
    static final int[][] TAB_EVENTS = {
            {SoundMap.MOVE, SoundMap.WHEEL_TICK, SoundMap.SELECT, SoundMap.BACK, SoundMap.LOCK_ON, SoundMap.TYPE_TICK},
            {SoundMap.MENU_OPEN, SoundMap.MENU_CLOSE, SoundMap.FLYOUT_OPEN, SoundMap.FLYOUT_CLOSE, SoundMap.TOGGLE, SoundMap.SLIDER_UP, SoundMap.SLIDER_DOWN},
            {SoundMap.LAUNCH, SoundMap.ERROR, SoundMap.NOTE, SoundMap.LISTEN_START, SoundMap.LISTEN_STOP},
            {SoundMap.PACK_LOADED, SoundMap.TEST_COMPLETE, SoundMap.MODE_GAMEPAD, SoundMap.MODE_REMOTE}};

    static String label(int ev) { return SoundMap.EVENTS[ev].replace('_', ' ').toUpperCase(Locale.ROOT); }
}
