package com.nokoding.deck;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * 2.26: the presets Deck holds for Visor Link, on disk, with a size budget. Pure Java (java.io and org.json), so
 * the JVM tests run it on a temporary folder. docs/packs-protocol.md is the contract.
 *
 * Layout. root/ID/preset.json is the record (name, favorite, times, slots). The files of sounds, icons and a wallpaper
 * go into the folders the old loaders already read (soundpacks, icons, wallpapers) under the name vl-ID, so no loader
 * changed. A theme and the 3D models stay under root/ID. Every path is built here from a checked id, a slot from the
 * fixed list and an extension from the slot's list. Nothing from the network is ever a path.
 *
 * Writes stream to a hidden part file and are renamed into place at the end, so a cut connection leaves nothing
 * half done. The budget is checked before the first byte is read, with a reservation so two uploads at once cannot
 * go past it together. All metadata changes are under one lock. File copying is not.
 */
final class PackStore {
    static final long DEFAULT_BUDGET = 64L * 1024 * 1024;
    static final int MAX_PRESETS = 8;
    static final int MAX_JSON = 64 * 1024;

    static final class Slot {
        final String ext;
        final long bytes;
        Slot(String ext, long bytes) { this.ext = ext; this.bytes = bytes; }
    }

    static final class Preset {
        String id = "", name = "";
        boolean favorite;
        long created, used;
        final LinkedHashMap<String, Slot> slots = new LinkedHashMap<>();

        long bytes() { long t = 0; for (Slot s : slots.values()) t += s.bytes; return t; }

        boolean has(int kind) {
            for (String k : slots.keySet()) if (PackSlots.kind(k) == kind) return true;
            return false;
        }

        int icons() { int n = 0; for (String k : slots.keySet()) if (PackSlots.kind(k) == PackSlots.K_ICON) n++; return n; }
    }

    /** What an operation answers. status is the HTTP status, code is for programs. */
    static final class Res {
        int status = 200;
        String code = "", msg = "";
        long need, free, max, bytes;
        boolean created;
        final ArrayList<String> evict = new ArrayList<>(), swap = new ArrayList<>();
        boolean ok() { return status == 200; }
        Res fail(int status, String code, String msg) { this.status = status; this.code = code; this.msg = msg; return this; }
    }

    final File root, soundDir, iconDir, wallDir;
    volatile long budget = DEFAULT_BUDGET;
    /** The active preset id, set by the host (Deck's receiver). Only used to order eviction suggestions. */
    volatile String active = "";
    LongSupplier clock = System::currentTimeMillis;

    private final LinkedHashMap<String, Preset> presets = new LinkedHashMap<>();
    private long pending;
    private int seq;

    PackStore(File root, File soundDir, File iconDir, File wallDir) {
        this.root = root;
        this.soundDir = soundDir;
        this.iconDir = iconDir;
        this.wallDir = wallDir;
        load();
    }

    // ------------------------------------------------------------------ reading

    synchronized List<Preset> list() {
        ArrayList<Preset> out = new ArrayList<>(presets.values());
        Collections.sort(out, (a, b) -> {
            if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
            return a.name.compareToIgnoreCase(b.name);
        });
        return out;
    }

    synchronized Preset get(String id) { return presets.get(id); }

    synchronized long used() {
        long t = 0;
        for (Preset p : presets.values()) t += p.bytes();
        return t;
    }

    synchronized long free() { return Math.max(0, budget - used() - pending); }

    synchronized int count() { return presets.size(); }

    // ------------------------------------------------------------------ paths (all built from checked parts)

    private File presetDir(String id) { return new File(root, id); }

    private File dirFor(String id, int kind) {
        switch (kind) {
            case PackSlots.K_SOUND: return new File(soundDir, PackSlots.folder(id));
            case PackSlots.K_ICON: return new File(iconDir, PackSlots.folder(id));
            case PackSlots.K_WALL: return new File(wallDir, PackSlots.folder(id));
            case PackSlots.K_MODEL: return new File(presetDir(id), "models");
            default: return presetDir(id);
        }
    }

    /** The file of a filled slot, or null. */
    synchronized File slotFile(String id, String slot) {
        Preset p = presets.get(id);
        Slot s = p == null ? null : p.slots.get(slot);
        if (s == null) return null;
        String n = PackSlots.fileName(slot, s.ext);
        if (n == null) return null;
        File f = new File(dirFor(id, PackSlots.kind(slot)), n);
        return f.isFile() ? f : null;
    }

    /** The models folder of a preset that holds at least one model, else null. */
    synchronized File modelsDir(String id) {
        Preset p = presets.get(id);
        return p != null && p.has(PackSlots.K_MODEL) ? dirFor(id, PackSlots.K_MODEL) : null;
    }

    File soundPackDir(String id) { return dirFor(id, PackSlots.K_SOUND); }

    // ------------------------------------------------------------------ eviction

    /**
     * The order the TV would give presets up: not favorite and not active, least recently used first, then the
     * active one if it is not a favorite, then favorites the same way with the active favorite last.
     */
    static List<Preset> evictionOrder(List<Preset> all, String active) {
        ArrayList<Preset> a = new ArrayList<>(), b = new ArrayList<>(), c = new ArrayList<>(), d = new ArrayList<>();
        for (Preset p : all) {
            boolean act = p.id.equals(active);
            if (!p.favorite && !act) a.add(p);
            else if (!p.favorite) b.add(p);
            else if (!act) c.add(p);
            else d.add(p);
        }
        java.util.Comparator<Preset> byUse = (x, y) -> x.used != y.used ? Long.compare(x.used, y.used) : x.id.compareTo(y.id);
        Collections.sort(a, byUse);
        Collections.sort(c, byUse);
        ArrayList<Preset> out = new ArrayList<>(a);
        out.addAll(b);
        out.addAll(c);
        out.addAll(d);
        return out;
    }

    /**
     * Fills r.evict with the non favorite presets that would make room for shortfall more bytes (and one more place when
     * needSlot), and r.swap with every favorite in giving up order. evict stays empty when the non favorites are not enough.
     * Presets in skip (the one being sent to) are never suggested.
     */
    static void suggest(List<Preset> all, String active, long shortfall, boolean needSlot, String skip, Res r) {
        ArrayList<Preset> order = new ArrayList<>(evictionOrder(all, active));
        long freed = 0;
        int n = 0;
        ArrayList<String> picks = new ArrayList<>();
        boolean enough = shortfall <= 0 && !needSlot;
        for (Preset p : order) {
            if (p.favorite || p.id.equals(skip)) continue;
            if (enough) break;
            picks.add(p.id);
            freed += p.bytes();
            n++;
            enough = freed >= shortfall && (!needSlot || n >= 1);
        }
        r.evict.clear();
        if (enough) r.evict.addAll(picks);
        r.swap.clear();
        for (Preset p : order) if (p.favorite && !p.id.equals(skip)) r.swap.add(p.id);
    }

    private Res full(Res r, String code, String msg, long need, String skip, boolean needSlot) {
        r.fail(507, code, msg);
        r.need = need;
        r.free = free();
        r.max = budget;
        suggest(new ArrayList<>(presets.values()), active, need - r.free, needSlot, skip, r);
        return r;
    }

    // ------------------------------------------------------------------ presets

    /** Makes a preset or renames one. */
    Res putPreset(String id, String name) {
        Res r = new Res();
        if (!PackSlots.validId(id)) return r.fail(400, "bad_id", "bad preset id");
        if (!PackSlots.validName(name)) return r.fail(400, "bad_name", "bad preset name");
        synchronized (this) {
            Preset p = presets.get(id);
            if (p == null) {
                if (presets.size() >= MAX_PRESETS) return full(r, "count", "the TV already holds " + MAX_PRESETS + " presets", 0, id, true);
                p = new Preset();
                p.id = id;
                p.created = clock.getAsLong();
                p.used = p.created;
                r.created = true;
                presets.put(id, p);
            }
            p.name = name;
            if (!savePreset(p)) {
                if (r.created) presets.remove(id);
                return r.fail(500, "disk", "the TV could not save the preset");
            }
            if (p.has(PackSlots.K_SOUND)) writeSoundJson(p);
            return r;
        }
    }

    synchronized Res setFavorite(String id, boolean fav) {
        Res r = new Res();
        Preset p = presets.get(id);
        if (p == null) return r.fail(404, "not_found", "no such preset");
        p.favorite = fav;
        savePreset(p);
        return r;
    }

    /** Marks a preset as used now (it becomes the last to be given up). */
    synchronized void touch(String id) {
        Preset p = presets.get(id);
        if (p != null) { p.used = clock.getAsLong(); savePreset(p); }
    }

    /** Removes a preset and its files. A favorite needs force. */
    Res deletePreset(String id, boolean force) {
        Res r = new Res();
        synchronized (this) {
            Preset p = presets.get(id);
            if (p == null) return r.fail(404, "not_found", "no such preset");
            if (p.favorite && !force) return r.fail(409, "favorite", "this preset is a favorite");
            presets.remove(id);
        }
        wipe(id);
        return r;
    }

    Res deleteSlot(String id, String slot) {
        Res r = new Res();
        synchronized (this) {
            Preset p = presets.get(id);
            Slot s = p == null ? null : p.slots.get(slot);
            if (s == null) return r.fail(404, "not_found", "no such slot");
            File f = new File(dirFor(id, PackSlots.kind(slot)), PackSlots.fileName(slot, s.ext));
            //noinspection ResultOfMethodCallIgnored
            f.delete();
            p.slots.remove(slot);
            savePreset(p);
            if (PackSlots.kind(slot) == PackSlots.K_SOUND) writeSoundJson(p);
        }
        return r;
    }

    // ------------------------------------------------------------------ one file

    /**
     * Streams len bytes from in into a slot. The checks that need no bytes come first (id, slot, extension, length, cap,
     * budget), so a refused file costs nothing. in is never read past len bytes.
     */
    Res putFile(String id, String slot, String extHeader, InputStream in, long len) {
        Res r = new Res();
        if (!PackSlots.validId(id)) return r.fail(400, "bad_id", "bad preset id");
        int kind = PackSlots.kind(slot);
        if (kind == PackSlots.K_NONE) return r.fail(400, "bad_slot", "unknown slot");
        String ext = PackSlots.ext(slot, extHeader);
        if (ext == null) return r.fail(400, "bad_ext", "this slot does not take that file type");
        if (len <= 0) return r.fail(411, "no_length", "send the file size in Content-Length");
        long cap = PackSlots.cap(slot);
        if (len > cap) { r.max = cap; return r.fail(413, "too_big", "the file is over " + (cap >> 10) + " KB for this slot"); }
        File part;
        long oldBytes;
        synchronized (this) {
            Preset p = presets.get(id);
            if (p == null) return r.fail(404, "not_found", "make the preset first");
            Slot old = p.slots.get(slot);
            if (old == null && kind == PackSlots.K_ICON && p.icons() >= PackSlots.MAX_ICONS) return r.fail(400, "too_many", "a preset takes at most " + PackSlots.MAX_ICONS + " icons");
            oldBytes = old == null ? 0 : old.bytes;
            long room = budget - used() - pending + oldBytes;
            if (len > room) return full(r, "budget", "the TV is full", len - oldBytes, id, false);
            pending += len;
            File dir = dirFor(id, kind);
            if (!dir.isDirectory() && !dir.mkdirs()) { pending -= len; return r.fail(500, "disk", "the TV could not make the folder"); }
            part = new File(dir, ".up" + (seq++) + ".part");
        }
        String bad = null;
        int failStatus = 400;
        String failCode = "bad_body";
        byte[] head = new byte[PackSniff.HEAD];
        int headN = 0;
        try (OutputStream out = new FileOutputStream(part)) {
            byte[] buf = new byte[16 * 1024];
            long left = len;
            while (left > 0) {
                int n;
                try {
                    n = in.read(buf, 0, (int) Math.min(buf.length, left));
                } catch (IOException e) {
                    n = -1;   // a stalled or dropped connection
                }
                if (n < 0) { bad = "the file was cut short"; break; }
                if (headN < head.length) {
                    int k = Math.min(head.length - headN, n);
                    System.arraycopy(buf, 0, head, headN, k);
                    headN += k;
                    if (headN >= head.length || left - n == 0) {
                        if (!PackSniff.head(ext, head, headN)) { bad = "the file does not look like ." + ext; failStatus = 415; failCode = "bad_type"; break; }
                    }
                }
                out.write(buf, 0, n);
                left -= n;
            }
        } catch (IOException e) {
            bad = "the TV could not write the file";
            failStatus = 500;
            failCode = "disk";
        }
        if (bad == null && PackSniff.isText(ext)) {
            byte[] all = readAll(part, (int) len);
            if (all == null || !PackSniff.text(ext, all, all.length)) { bad = "the TV cannot read this " + (ext.equals("json") ? "theme" : "model"); failStatus = 415; failCode = "bad_type"; }
        }
        synchronized (this) {
            pending -= len;
            Preset p = presets.get(id);
            if (bad == null && p == null) { bad = "the preset was removed"; failStatus = 404; failCode = "not_found"; }
            if (bad != null) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return r.fail(failStatus, failCode, bad);
            }
            File dir = part.getParentFile();
            // one file per slot: remove the same slot with another extension, and the old file of this one
            for (String e : PackSlots.exts(slot)) {
                String n = PackSlots.fileName(slot, e);
                if (n != null) new File(dir, n).delete();
            }
            File dst = new File(dir, PackSlots.fileName(slot, ext));
            if (!part.renameTo(dst)) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                return r.fail(500, "disk", "the TV could not finish the file");
            }
            p.slots.put(slot, new Slot(ext, len));
            savePreset(p);
            if (kind == PackSlots.K_SOUND) writeSoundJson(p);
            r.bytes = len;
        }
        return r;
    }

    private static byte[] readAll(File f, int len) {
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[len];
            int n = 0, k;
            while (n < len && (k = in.read(b, n, len - n)) > 0) n += k;
            return n == len ? b : null;
        } catch (IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ records on disk

    private boolean savePreset(Preset p) {
        try {
            JSONObject o = new JSONObject();
            o.put("v", 1);
            o.put("name", p.name);
            o.put("favorite", p.favorite);
            o.put("created", p.created);
            o.put("used", p.used);
            JSONObject sl = new JSONObject();
            for (Map.Entry<String, Slot> e : p.slots.entrySet()) {
                JSONObject s = new JSONObject();
                s.put("ext", e.getValue().ext);
                s.put("bytes", e.getValue().bytes);
                sl.put(e.getKey(), s);
            }
            o.put("slots", sl);
            File dir = presetDir(p.id);
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            File tmp = new File(dir, ".preset.tmp"), dst = new File(dir, "preset.json");
            try (OutputStream out = new FileOutputStream(tmp)) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
            if (dst.exists() && !dst.delete()) return false;
            return tmp.renameTo(dst);
        } catch (Exception e) {
            return false;
        }
    }

    /** soundpacks/vl-ID/pack.json: the name and a map from event to file, so .m4a files load too. */
    private void writeSoundJson(Preset p) {
        try {
            File dir = dirFor(p.id, PackSlots.K_SOUND);
            if (!dir.isDirectory() && !dir.mkdirs()) return;
            JSONObject map = new JSONObject();
            for (Map.Entry<String, Slot> e : p.slots.entrySet()) {
                if (PackSlots.kind(e.getKey()) != PackSlots.K_SOUND) continue;
                String ev = e.getKey().substring(6);
                if (SoundMap.index(ev) >= 0) map.put(ev, PackSlots.fileName(e.getKey(), e.getValue().ext));
            }
            JSONObject o = new JSONObject();
            o.put("name", p.name);
            o.put("map", map);
            try (OutputStream out = new FileOutputStream(new File(dir, "pack.json"))) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
        } catch (Exception ignored) {
            // the sounds still load by file name
        }
    }

    private void load() {
        File[] subs = root == null ? null : root.listFiles();
        if (subs != null) for (File d : subs) {
            if (!d.isDirectory() || !PackSlots.validId(d.getName())) continue;
            File jf = new File(d, "preset.json");
            if (!jf.isFile() || jf.length() > MAX_JSON || presets.size() >= MAX_PRESETS) continue;
            try {
                byte[] b = readAll(jf, (int) jf.length());
                if (b == null) continue;
                JSONObject o = new JSONObject(new String(b, StandardCharsets.UTF_8));
                Preset p = new Preset();
                p.id = d.getName();
                p.name = o.optString("name", "");
                if (!PackSlots.validName(p.name)) p.name = "Preset";
                p.favorite = o.optBoolean("favorite", false);
                p.created = o.optLong("created", 0);
                p.used = o.optLong("used", p.created);
                JSONObject sl = o.optJSONObject("slots");
                if (sl != null) {
                    Iterator<String> it = sl.keys();
                    while (it.hasNext()) {
                        String k = it.next();
                        JSONObject s = sl.optJSONObject(k);
                        if (s == null || !PackSlots.validSlot(k)) continue;
                        String ext = PackSlots.ext(k, s.optString("ext", ""));
                        String fn = ext == null ? null : PackSlots.fileName(k, ext);
                        if (fn == null) continue;
                        File f = new File(dirFor(p.id, PackSlots.kind(k)), fn);
                        long bytes = s.optLong("bytes", -1);
                        if (f.isFile() && f.length() == bytes) p.slots.put(k, new Slot(ext, bytes));   // a missing or changed file drops its slot
                    }
                }
                presets.put(p.id, p);
            } catch (Exception ignored) {
                // a bad record is skipped, the sweep below removes its folder
            }
        }
        sweep();
    }

    /** Removes part files and folders that belong to no preset (a crash, or a delete that did not finish). Only names this class makes. */
    synchronized void sweep() {
        File[] all = {root, soundDir, iconDir, wallDir};
        for (File base : all) {
            File[] subs = base == null ? null : base.listFiles();
            if (subs == null) continue;
            for (File d : subs) {
                String n = d.getName();
                boolean preset = base == root ? PackSlots.validId(n) : PackSlots.isPresetFolder(n);
                if (!d.isDirectory() || !preset) continue;
                String id = base == root ? n : n.substring(PackSlots.PREFIX.length());
                if (!presets.containsKey(id)) { deleteTree(d); continue; }
                deleteParts(d);
            }
        }
        for (Preset p : presets.values()) {
            File m = dirFor(p.id, PackSlots.K_MODEL);
            if (m.isDirectory()) deleteParts(m);
        }
    }

    private static void deleteParts(File d) {
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) if (f.isFile() && f.getName().endsWith(".part")) f.delete();
    }

    private void wipe(String id) {
        deleteTree(presetDir(id));
        deleteTree(dirFor(id, PackSlots.K_SOUND));
        deleteTree(dirFor(id, PackSlots.K_ICON));
        deleteTree(dirFor(id, PackSlots.K_WALL));
    }

    /** Deletes a folder made by this class. The name is checked first so a wrong call cannot climb out. */
    private static void deleteTree(File d) {
        String n = d.getName();
        if (!(PackSlots.validId(n) || PackSlots.isPresetFolder(n) || n.equals("models"))) return;
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) {
            if (java.nio.file.Files.isSymbolicLink(f.toPath())) { f.delete(); continue; }
            if (f.isDirectory()) deleteTree(f); else f.delete();
        }
        d.delete();
    }

    /** "12.4 MB" style size for Setup. */
    static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
    }
}
