package com.nokoding.deck;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;

/**
 * 2.66: the packs that came from a zip (sent by the phone, or dropped into a folder) for GET /packs and its zip routes.
 * They are the pack folders Deck Setup lists, not presets. A phone only ever names one by id: the id is looked up among
 * the folders that are there, so nothing the phone sends is used as a path. Built in choices have no folder and no id.
 * Pure Java. Part of the receiver: the public build leaves every Zip*.java out. docs/specs/packs-zips.md.
 */
final class ZipShelf implements PackRoutes.Shelf {
    private final File base;
    private final PackApply.KV kv;
    private final Runnable changed;

    /** base is Deck's files folder, kv its saved choices, changed reloads what Deck shows and plays. */
    ZipShelf(File base, PackApply.KV kv, Runnable changed) {
        this.base = base;
        this.kv = kv;
        this.changed = changed;
    }

    private static final String[] KINDS = {ZipKind.SOUND, ZipKind.ICON, ZipKind.WALLPAPER};

    static String id(String kind, String name) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest((kind + "/" + name).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder().append(kind.charAt(0));
            for (int i = 0; i < 6; i++) b.append(String.format(java.util.Locale.ROOT, "%02x", d[i] & 255));
            return b.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String key(String kind) {
        return ZipKind.SOUND.equals(kind) ? PackApply.K_SOUND : ZipKind.ICON.equals(kind) ? PackApply.K_ICON : PackApply.K_WALL;
    }

    private static String value(String kind, String name) { return ZipKind.WALLPAPER.equals(kind) ? Wallpapers.sel(name) : name; }

    /** What Deck uses when no pack of a kind is chosen. */
    private static String builtIn(String kind) { return ZipKind.WALLPAPER.equals(kind) ? Wallpapers.SKYLINE : ""; }

    private boolean active(String kind, String name) { return value(kind, name).equals(kv.get(key(kind))); }

    /** The pack folders of one kind, by the same rule Deck Setup lists them. Preset folders are left out. */
    private String[] names(String kind) {
        File dir = new File(base, ZipRoute.folder(kind));
        String[] all = ZipKind.WALLPAPER.equals(kind) ? Wallpapers.list(dir) : IconPacks.list(dir);
        return Arrays.stream(all).filter(n -> !PackSlots.isPresetFolder(n)).toArray(String[]::new);
    }

    private static long size(File f, int depth) {
        if (f.isFile()) return f.getName().startsWith(".") ? 0 : f.length();
        File[] k = depth > 3 ? null : f.listFiles();
        long n = 0;
        if (k != null) for (File c : k) n += size(c, depth + 1);
        return n;
    }

    private static String small(File f, long max) {
        if (!f.isFile() || f.length() > max) return null;
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0, k;
            while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
            return new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    /** author or version out of the pack's own JSON file, "" when it has none. */
    private static String said(JSONObject o, String key) {
        String s = o == null ? "" : o.optString(key, "").trim();
        return s.length() > 60 ? s.substring(0, 60) : s;
    }

    private static JSONObject meta(File pack, String kind) {
        String json = ZipKind.ICON.equals(kind) ? null
                : small(new File(pack, ZipKind.SOUND.equals(kind) ? "pack.json" : "wallpaper.json"), PackZip.MAX_JSON);
        try {
            return json == null ? null : new JSONObject(json.startsWith("\uFEFF") ? json.substring(1) : json);
        } catch (org.json.JSONException bad) {
            return null;
        }
    }

    /** The name of the zip the folder was made from, without ".zip", or "" for a folder copied in by hand. */
    private static String from(File pack) {
        String m = small(new File(pack, PackZip.MARKER), 1024);
        return m == null || m.indexOf('\n') < 0 ? "" : PackZip.baseName(m.substring(0, m.indexOf('\n')));
    }

    @Override public JSONArray list() throws org.json.JSONException {
        JSONArray out = new JSONArray();
        for (String kind : KINDS) {
            for (String n : names(kind)) {
                File pack = new File(new File(base, ZipRoute.folder(kind)), n);
                JSONObject m = meta(pack, kind);
                out.put(new JSONObject().put("id", id(kind, n)).put("name", n).put("kind", kind).put("bytes", size(pack, 0))
                        .put("active", active(kind, n)).put("author", said(m, "author")).put("version", said(m, "version"))
                        .put("from", from(pack)));
            }
        }
        return out;
    }

    /** {kind, folder name} of an id that is there now, or null. */
    private String[] find(String id) {
        for (String kind : KINDS) for (String n : names(kind)) if (id(kind, n).equals(id)) return new String[]{kind, n};
        return null;
    }

    @Override public boolean use(String id) {
        String[] p = find(id);
        if (p == null) return false;
        kv.put(key(p[0]), value(p[0], p[1]));
        changed.run();
        return true;
    }

    /** Back to the built in choice, only when this pack is the one in use. */
    @Override public boolean stop(String id) {
        String[] p = find(id);
        if (p == null) return false;
        if (active(p[0], p[1])) {
            kv.put(key(p[0]), builtIn(p[0]));
            changed.run();
        }
        return true;
    }

    /** NOT_FOUND, GONE or STAYED (the folder could not be deleted). */
    @Override public int delete(String id) {
        String[] p = find(id);
        if (p == null) return NOT_FOUND;
        File dir = new File(base, ZipRoute.folder(p[0])), pack = new File(dir, p[1]);
        // a zip dropped into the folder by hand would bring the pack back at the next look
        for (File z : PackZip.zips(dir)) if (p[1].equals(PackZip.installedAs(z, dir))) PackZip.deleteTree(z, dir);
        boolean was = active(p[0], p[1]);
        if (was) kv.put(key(p[0]), builtIn(p[0]));
        PackZip.deleteTree(pack, dir);
        changed.run();
        return pack.exists() ? STAYED : GONE;
    }
}
