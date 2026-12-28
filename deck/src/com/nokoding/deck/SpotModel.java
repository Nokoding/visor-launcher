package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 2.55 SPOTIFY: what Spotify's player answers say, read as untrusted text with a cap on everything. Pure Java.
 */
final class SpotModel {
    private SpotModel() {}

    static final int TEXT_MAX = 200, ID_MAX = 128, DEVICES_MAX = 20, ARTISTS_MAX = 6;
    /** The cover is drawn at about 220 design pixels, so the smallest picture from this width up is taken. */
    static final int COVER_WANT = 250;

    static final int TRACK = 0, EPISODE = 1, AD = 2, OTHER = 3;

    static final class Now {
        int kind = TRACK;
        String title = "", artist = "", cover = "", device = "", deviceId = "";
        /** 2.56: which song this is, to tell an old answer from a new one. */
        String id = "";
        long durMs, posMs;
        boolean playing, local;
        /** 2.56: the device's volume, 0 to 100, or -1 when Spotify does not say. */
        int volume = -1;
        boolean hasDevice, restricted, volumeFixed, noNext, noPrev, noPause, noResume;

        Now copy() {
            Now n = new Now();
            n.kind = kind; n.title = title; n.artist = artist; n.cover = cover; n.device = device; n.deviceId = deviceId;
            n.durMs = durMs; n.posMs = posMs; n.playing = playing; n.local = local; n.id = id;
            n.volume = volume; n.hasDevice = hasDevice; n.restricted = restricted; n.volumeFixed = volumeFixed;
            n.noNext = noNext; n.noPrev = noPrev; n.noPause = noPause; n.noResume = noResume;
            return n;
        }
    }

    static final class Device {
        final String id, name, type;
        final boolean active, restricted;

        Device(String id, String name, String type, boolean active, boolean restricted) {
            this.id = id; this.name = name; this.type = type; this.active = active; this.restricted = restricted;
        }
    }

    /** One line of text: no control characters, no direction marks, 200 characters at most. */
    static String clean(String s, int max) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(Math.min(s.length(), max));
        for (int i = 0; i < s.length() && b.length() < max; i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\t') c = ' ';
            if (c < 32 || (c >= 0x7f && c < 0xa0) || (c >= 0x202a && c <= 0x202e) || (c >= 0x2066 && c <= 0x2069)) continue;
            b.append(c);
        }
        if (b.length() > 0 && Character.isHighSurrogate(b.charAt(b.length() - 1))) b.setLength(b.length() - 1);
        return b.toString().trim();
    }

    private static String text(JSONObject o, String key, int max) {
        Object v = o == null ? null : o.opt(key);
        return v instanceof String ? clean((String) v, max) : "";
    }

    private static long millis(JSONObject o, String key) {
        if (o == null) return 0;
        long v = o.optLong(key, 0);
        return v < 0 ? 0 : Math.min(v, 24L * 3600_000);
    }

    /**
     * GET /me/player. Null when the answer is not the JSON it should be. A Now is returned even with no item (an advert, a
     * private session), so the device stays known.
     */
    static Now parsePlayer(String json) {
        try {
            JSONObject o = new JSONObject(json);
            if (!o.has("is_playing") && !o.has("device") && !o.has("item")) return null;
            Now n = new Now();
            n.playing = o.optBoolean("is_playing", false);
            n.posMs = millis(o, "progress_ms");
            JSONObject d = o.optJSONObject("device");
            n.device = text(d, "name", TEXT_MAX);
            n.deviceId = text(d, "id", ID_MAX);
            n.hasDevice = d != null;
            if (d != null) {
                n.restricted = d.optBoolean("is_restricted", false);
                n.volumeFixed = !d.optBoolean("supports_volume", true);
                Object v = d.opt("volume_percent");
                if (v instanceof Number) {
                    long x = ((Number) v).longValue();
                    if (x >= 0 && x <= 100) n.volume = (int) x;
                }
            }
            JSONObject act = o.optJSONObject("actions");
            JSONObject no = act == null ? null : act.optJSONObject("disallows");
            if (no != null) {
                n.noNext = no.optBoolean("skipping_next", false);
                n.noPrev = no.optBoolean("skipping_prev", false);
                n.noPause = no.optBoolean("pausing", false);
                n.noResume = no.optBoolean("resuming", false);
            }
            String type = text(o, "currently_playing_type", 20);
            JSONObject item = o.optJSONObject("item");
            if ("ad".equals(type)) {
                n.kind = AD;
                return n;
            }
            if (item == null) {
                n.kind = OTHER;
                return n;
            }
            n.title = text(item, "name", TEXT_MAX);
            n.id = text(item, "uri", ID_MAX);
            if (n.id.isEmpty()) n.id = text(item, "id", ID_MAX);
            n.durMs = millis(item, "duration_ms");
            n.local = item.optBoolean("is_local", false);
            JSONObject show = item.optJSONObject("show");
            JSONArray images;
            if ("episode".equals(type) || "episode".equals(text(item, "type", 20))) {
                n.kind = EPISODE;
                n.artist = text(show, "name", TEXT_MAX);
                images = item.optJSONArray("images");
                if (images == null || images.length() == 0) images = show == null ? null : show.optJSONArray("images");
            } else {
                JSONArray a = item.optJSONArray("artists");
                StringBuilder s = new StringBuilder();
                for (int i = 0; a != null && i < a.length() && i < ARTISTS_MAX; i++) {
                    String name = text(a.optJSONObject(i), "name", TEXT_MAX);
                    if (name.isEmpty()) continue;
                    if (s.length() > 0) s.append(", ");
                    s.append(name);
                }
                n.artist = clean(s.toString(), TEXT_MAX);
                JSONObject album = item.optJSONObject("album");
                images = album == null ? null : album.optJSONArray("images");
            }
            n.cover = n.local ? "" : cover(images);
            if (n.durMs > 0 && n.posMs > n.durMs) n.posMs = n.durMs;
            return n;
        } catch (JSONException e) {
            return null;
        }
    }

    /** The smallest picture at least COVER_WANT wide, else the widest one. */
    static String cover(JSONArray images) {
        String best = "";
        int bestW = 0;
        for (int i = 0; images != null && i < images.length() && i < 8; i++) {
            JSONObject o = images.optJSONObject(i);
            if (o == null) continue;
            Object u = o.opt("url");
            if (!(u instanceof String) || !SpotWire.coverUrl((String) u)) continue;
            int w = o.optInt("width", 0);
            boolean better = best.isEmpty() || (bestW < COVER_WANT ? w > bestW : (w >= COVER_WANT && w < bestW));
            if (better) { best = (String) u; bestW = w; }
        }
        return best;
    }

    /** GET /me/player/devices. Null when the answer is not the JSON it should be. */
    static List<Device> parseDevices(String json) {
        try {
            JSONArray a = new JSONObject(json).getJSONArray("devices");
            ArrayList<Device> out = new ArrayList<>();
            for (int i = 0; i < a.length() && out.size() < DEVICES_MAX; i++) {
                JSONObject d = a.optJSONObject(i);
                if (d == null) continue;
                String id = text(d, "id", ID_MAX), name = text(d, "name", TEXT_MAX);
                if (name.isEmpty()) name = "DEVICE";
                // without an id there is nothing to send playback to
                out.add(new Device(id, name, text(d, "type", 30), d.optBoolean("is_active", false), id.isEmpty() || d.optBoolean("is_restricted", false)));
            }
            return Collections.unmodifiableList(out);
        } catch (JSONException e) {
            return null;
        }
    }

    /** The reason word of an error answer ("NO_ACTIVE_DEVICE", "PREMIUM_REQUIRED"), or "". */
    static String reason(String json) {
        try {
            JSONObject e = new JSONObject(json).optJSONObject("error");
            return e == null ? "" : text(e, "reason", 60) + " " + text(e, "message", 100);
        } catch (JSONException e) {
            return "";
        }
    }
}
