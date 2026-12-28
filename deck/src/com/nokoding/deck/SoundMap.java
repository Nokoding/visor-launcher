package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Maps UI events to files in a sound pack folder. Since 2.40 the pack format is the DeckThemes AudioLoader one: a pack.json
 * with name, author, version, ignore and mappings, and Steam Deck file names (SteamSounds). Deck's own event names
 * (move.wav, listen_start.ogg, ...) work in the same pack and win over the Steam names. Older Deck packs (pack.json with
 * "map" and "volume", or files named after events) are still read the same way. Events the pack lacks fall back to the
 * built in tone. Uses only org.json, so it runs on the JVM tests too.
 */
final class SoundMap {
    static final int MOVE = 0, WHEEL_TICK = 1, SELECT = 2, BACK = 3, MENU_OPEN = 4, MENU_CLOSE = 5,
            LOCK_ON = 6, LAUNCH = 7, ERROR = 8, MODE_GAMEPAD = 9, MODE_REMOTE = 10, TOGGLE = 11, PACK_LOADED = 12,
            TEST_COMPLETE = 13, TYPE_TICK = 14, FLYOUT_OPEN = 15, FLYOUT_CLOSE = 16, NOTE = 17, LISTEN_START = 18, LISTEN_STOP = 19,
            SLIDER_UP = 20, SLIDER_DOWN = 21;
    static final String[] EVENTS = {"move", "wheel_tick", "select", "back", "menu_open", "menu_close",
            "lock_on", "launch", "error", "mode_gamepad", "mode_remote", "toggle", "pack_loaded", "test_complete",
            "type_tick", "flyout_open", "flyout_close", "note", "listen_start", "listen_stop",
            "slider_up", "slider_down"};
    /** Volume of the built in tones. */
    static final float[] BUILTIN_VOL = {0.5f, 0.45f, 0.7f, 0.6f, 0.6f, 0.55f, 0.35f, 0.7f, 0.7f, 0.7f, 0.7f, 0.5f, 0.6f, 0.6f, 0.22f, 0.45f, 0.4f, 0.5f, 0.55f, 0.55f, 0.5f, 0.5f};
    static final String[] EXTS = {".wav", ".ogg", ".mp3", ".m4a"};
    /** How many random choices one event keeps (a DeckThemes mapping may list several files). */
    static final int MAX_VARIANTS = 4;

    String name, author = "", version = "";
    /** The pack uses the old Deck "map" form. */
    boolean legacy;
    /** An AudioLoader music pack: Deck plays no music. */
    boolean music;
    /** The first file of each event, or null. */
    final String[] file = new String[EVENTS.length];
    /** Every file of each event (one is picked at random), or null. */
    final String[][] files = new String[EVENTS.length][];
    final float[] volume = new float[EVENTS.length];

    static int index(String event) {
        for (int i = 0; i < EVENTS.length; i++) if (EVENTS[i].equals(event)) return i;
        return -1;
    }

    int found() {
        int n = 0;
        for (String f : file) if (f != null) n++;
        return n;
    }

    static boolean plainName(String s) {
        return s != null && !s.isEmpty() && s.indexOf('/') < 0 && s.indexOf('\\') < 0 && !s.contains("..");
    }

    /** A path inside a pack folder: at most two folders deep, no way out. */
    static boolean packPath(String s) {
        if (s == null || s.isEmpty() || s.startsWith("/") || s.indexOf('\\') >= 0) return false;
        String[] seg = s.split("/", -1);
        if (seg.length > 3) return false;
        for (String x : seg) if (x.isEmpty() || x.startsWith(".")) return false;
        return true;
    }

    private static boolean audio(String f) {
        String l = f.toLowerCase(Locale.ROOT);
        for (String e : EXTS) if (l.endsWith(e)) return true;
        return false;
    }

    private static String byStem(HashMap<String, String> lower, String stem) {
        for (String ext : EXTS) {
            String f = lower.get(stem + ext);
            if (f != null) return f;
        }
        return null;
    }

    /** The files a mappings entry names that are really there. */
    private static List<String> mapped(JSONObject mappings, String key, HashMap<String, String> lower) {
        ArrayList<String> out = new ArrayList<>();
        JSONArray a = mappings == null ? null : mappings.optJSONArray(key);
        for (int i = 0; a != null && i < a.length() && out.size() < MAX_VARIANTS; i++) {
            String want = a.optString(i, "");
            if (want.startsWith("./")) want = want.substring(2);
            if (!packPath(want) || !audio(want)) continue;
            String f = lower.get(want.toLowerCase(Locale.ROOT));
            if (f != null) out.add(f);
        }
        return out;
    }

    /** files are the pack folder's files as relative paths with / separators. */
    static SoundMap resolve(String packName, String[] files, String json) {
        SoundMap m = new SoundMap();
        m.name = packName;
        for (int i = 0; i < m.volume.length; i++) m.volume[i] = 1f;
        HashMap<String, String> lower = new HashMap<>();
        if (files != null) for (String f : files) if (packPath(f)) lower.put(f.toLowerCase(Locale.ROOT), f);

        JSONObject map = null, vol = null, mappings = null;
        Set<String> ignore = new HashSet<>();
        boolean picked = false;
        if (json != null && !json.trim().isEmpty()) {
            try {
                JSONObject o = new JSONObject(json.startsWith("\uFEFF") ? json.substring(1) : json);
                String n = o.optString("name", "");
                if (n != null && !n.trim().isEmpty()) m.name = n.trim();
                m.author = o.optString("author", "").trim();
                m.version = o.optString("version", "").trim();
                m.music = o.optBoolean("music", false);
                picked = o.optBoolean(SmartReview.PICKS, false);
                map = o.optJSONObject("map");
                vol = o.optJSONObject("volume");
                mappings = o.optJSONObject("mappings");
                JSONArray ig = o.optJSONArray("ignore");
                for (int i = 0; ig != null && i < ig.length(); i++) ignore.add(SteamSounds.stem(ig.optString(i, "")));
                m.legacy = (map != null || vol != null) && mappings == null && ig == null && !o.has("manifest_version");
            } catch (Exception badJson) {
                map = null;
                vol = null;
                mappings = null;
            }
        }
        for (int i = 0; i < EVENTS.length; i++) {
            String ev = EVENTS[i];
            List<String> got = new ArrayList<>();
            if (picked) {
                // 2.42: saved by the review screen, so only what was chosen plays
                got = mapped(mappings, ev + ".wav", lower);
            } else {
                // 1. Deck's own names: the old "map", a mapping under the event's name, a file named after the event
                if (map != null) {
                    String want = map.optString(ev, "");
                    if (plainName(want) && lower.get(want.toLowerCase(Locale.ROOT)) != null) got.add(lower.get(want.toLowerCase(Locale.ROOT)));
                }
                if (got.isEmpty()) got = mapped(mappings, ev + ".wav", lower);
                if (got.isEmpty()) got = mapped(mappings, ev, lower);
                if (got.isEmpty() && byStem(lower, ev) != null) got.add(byStem(lower, ev));
                // 2. the Steam Deck names, the AudioLoader way: ignored keeps the default, then a mapping, then the file itself
                for (int k = 0; got.isEmpty() && k < SteamSounds.NAMES[i].length; k++) {
                    String steam = SteamSounds.NAMES[i][k], stem = SteamSounds.stem(steam);
                    if (ignore.contains(stem)) continue;
                    got = mapped(mappings, steam, lower);
                    if (got.isEmpty() && (mappings == null || !mappings.has(steam)) && byStem(lower, stem) != null) got.add(byStem(lower, stem));
                }
            }
            if (!got.isEmpty()) {
                m.files[i] = got.toArray(new String[0]);
                m.file[i] = m.files[i][0];
            }
            if (vol != null && vol.has(ev)) {
                double v = vol.optDouble(ev, 1.0);
                if (Double.isNaN(v)) v = 1.0;
                m.volume[i] = (float) Math.max(0.0, Math.min(1.0, v));
            }
        }
        return m;
    }
}
