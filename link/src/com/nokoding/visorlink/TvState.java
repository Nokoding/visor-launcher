package com.nokoding.visorlink;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** What GET /packs says about the TV set (docs/packs-protocol.md). Pure Java. */
final class TvState {
    static final class Preset {
        String id = "", name = "";
        long bytes, used;
        boolean favorite, active;
        final List<String> slots = new ArrayList<String>();
    }

    /** 1.15: a pack the TV made from a zip (docs/specs/packs-zips.md, Deck 2.66). */
    static final class Zip {
        String id = "", name = "", kind = "", author = "", version = "";
        long bytes;
        boolean active;

        /** "SOUNDS, ON THE TV, IN USE". */
        String line() {
            String k = "sound".equals(kind) ? "SOUNDS" : "icon".equals(kind) ? "ICONS" : "model".equals(kind) ? "3D MODELS"
                    : kind.toUpperCase(java.util.Locale.ROOT);
            return (k.isEmpty() ? "PACK" : k) + ", ON THE TV" + (active ? ", IN USE" : "");
        }
    }

    final List<Zip> zipPacks = new ArrayList<Zip>();

    static boolean zipId(String id) {
        return id != null && id.matches("[siw][0-9a-f]{12}");
    }

    Zip findZip(String id) {
        for (Zip z : zipPacks) if (z.id.equals(id)) return z;
        return null;
    }

    long budget, used, free;
    int maxPresets = 8;
    String active = "";
    /** 1.5: the TV takes pack zips (Deck 2.50 and up). */
    boolean zips;
    final List<Preset> presets = new ArrayList<Preset>();
    long capSound = PackLimits.CAP_SOUND, capCall = PackLimits.CAP_CALL, capIcon = PackLimits.CAP_ICON, capTheme = PackLimits.CAP_THEME,
            capWall = PackLimits.CAP_WALL, capModel = PackLimits.CAP_MODEL;
    int maxIcons = PackLimits.MAX_ICONS;

    Preset find(String id) {
        for (Preset p : presets) if (p.id.equals(id)) return p;
        return null;
    }

    /** The TV's own cap for a slot, falling back to the numbers in PackLimits when the TV did not say. */
    long cap(String slot) {
        switch (PackLimits.kind(slot)) {
            case PackLimits.K_SOUND: return PackLimits.isCall(slot) ? capCall : capSound;
            case PackLimits.K_ICON: return capIcon;
            case PackLimits.K_THEME: return capTheme;
            case PackLimits.K_WALL: return capWall;
            case PackLimits.K_MODEL: return capModel;
            default: return 0;
        }
    }

    /** Null when the text is not a GET /packs answer. */
    static TvState parse(String json) {
        if (json == null) return null;
        try {
            JSONObject o = new JSONObject(json);
            if (!(o.opt("presets") instanceof JSONArray) || !(o.opt("budget") instanceof Number)) return null;
            TvState s = new TvState();
            s.budget = o.optLong("budget");
            s.used = o.optLong("used");
            s.free = o.has("free") ? o.optLong("free") : Math.max(0, s.budget - s.used);
            s.maxPresets = o.optInt("maxPresets", 8);
            s.active = o.optString("active", "");
            s.zips = o.optInt("zip", 0) >= 1;
            JSONObject c = o.optJSONObject("caps");
            if (c != null) {
                s.capSound = c.optLong("sound", s.capSound);
                s.capCall = c.optLong("call", s.capCall);
                s.capIcon = c.optLong("icon", s.capIcon);
                s.capTheme = c.optLong("theme", s.capTheme);
                s.capWall = c.optLong("wallpaper", s.capWall);
                s.capModel = c.optLong("model", s.capModel);
                s.maxIcons = c.optInt("icons", s.maxIcons);
            }
            JSONArray a = o.getJSONArray("presets");
            for (int i = 0; i < a.length(); i++) {
                JSONObject j = a.optJSONObject(i);
                if (j == null || !PackLimits.validId(j.optString("id", ""))) continue;
                Preset p = new Preset();
                p.id = j.optString("id");
                p.name = j.optString("name", "");
                p.bytes = j.optLong("bytes");
                p.used = j.optLong("used");
                p.favorite = j.optBoolean("favorite");
                p.active = j.optBoolean("active");
                JSONArray sl = j.optJSONArray("slots");
                if (sl != null) for (int k = 0; k < sl.length(); k++) p.slots.add(sl.optString(k, ""));
                s.presets.add(p);
            }
            JSONArray z = o.optJSONArray("zips");
            if (z != null) for (int i = 0; i < z.length() && i < 200; i++) {
                JSONObject j = z.optJSONObject(i);
                if (j == null || !zipId(j.optString("id", ""))) continue;
                Zip p = new Zip();
                p.id = j.optString("id");
                p.name = j.optString("name", "");
                p.kind = j.optString("kind", "");
                p.author = j.optString("author", "");
                p.version = j.optString("version", "");
                p.bytes = j.optLong("bytes");
                p.active = j.optBoolean("active");
                s.zipPacks.add(p);
            }
            return s;
        } catch (JSONException e) {
            return null;
        }
    }
}
