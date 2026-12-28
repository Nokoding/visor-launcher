package com.nokoding.visorlink;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Packs: the phone's library of presets, in the app's private folder (root/ID/preset.json plus one prepared file per
 * slot). The library keeps every preset ever made. The TV only holds some of them. Files are stored after preparation
 * (re-encoded audio, scaled images), so the size shown here is the size that goes over the wire. Pure Java (java.io and
 * org.json), tested on a temporary folder.
 */
final class PackLibrary {
    static final class Entry {
        String ext = "", label = "";
        long bytes;
    }

    static final class Preset {
        String id = "", name = "";
        boolean favorite;
        long created;
        final LinkedHashMap<String, Entry> slots = new LinkedHashMap<String, Entry>();

        long bytes() { long t = 0; for (Entry e : slots.values()) t += e.bytes; return t; }
        List<String> slotNames() { return new ArrayList<String>(slots.keySet()); }
        int icons() { int n = 0; for (String k : slots.keySet()) if (PackLimits.kind(k) == PackLimits.K_ICON) n++; return n; }
    }

    private final File root;
    private final SecureRandom rnd = new SecureRandom();

    PackLibrary(File root) { this.root = root; }

    /** Every preset, favorites first, then by name. A folder with a bad record is skipped. */
    synchronized List<Preset> list() {
        List<Preset> out = new ArrayList<Preset>();
        File[] subs = root.listFiles();
        if (subs != null) for (File d : subs) {
            if (!d.isDirectory() || !PackLimits.validId(d.getName())) continue;
            Preset p = read(d.getName());
            if (p != null) out.add(p);
        }
        Collections.sort(out, new Comparator<Preset>() {
            @Override public int compare(Preset a, Preset b) {
                if (a.favorite != b.favorite) return a.favorite ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return out;
    }

    synchronized Preset get(String id) { return PackLimits.validId(id) ? read(id) : null; }

    /** A new empty preset. Returns null for a bad name. */
    synchronized Preset create(String name) {
        if (!PackLimits.validName(name)) return null;
        byte[] b = new byte[6];
        rnd.nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(Character.forDigit((x >> 4) & 15, 16)).append(Character.forDigit(x & 15, 16));
        Preset p = new Preset();
        p.id = sb.toString();
        p.name = name;
        p.created = System.currentTimeMillis();
        return write(p) ? p : null;
    }

    synchronized boolean rename(String id, String name) {
        Preset p = get(id);
        if (p == null || !PackLimits.validName(name)) return false;
        p.name = name;
        return write(p);
    }

    synchronized boolean setFavorite(String id, boolean fav) {
        Preset p = get(id);
        if (p == null) return false;
        p.favorite = fav;
        return write(p);
    }

    /** The prepared file of a slot, or null. */
    synchronized File file(String id, String slot) {
        Preset p = get(id);
        Entry e = p == null ? null : p.slots.get(slot);
        if (e == null) return null;
        File f = new File(new File(root, id), fileName(slot, e.ext));
        return f.isFile() ? f : null;
    }

    static String fileName(String slot, String ext) { return slot + "." + ext; }

    /** Copies a prepared file into the slot. Returns null when fine, else the reason. The cap check is on the prepared size. */
    synchronized String putSlot(String id, String slot, File prepared, String rawExt, String label) {
        Preset p = get(id);
        if (p == null) return "NO SUCH PRESET";
        if (PackLimits.kind(slot) == PackLimits.K_NONE) return "UNKNOWN SLOT";
        String ext = PackLimits.ext(slot, rawExt);
        if (ext == null) return "THIS SLOT DOES NOT TAKE ." + (rawExt == null ? "" : rawExt.toUpperCase(java.util.Locale.ROOT));
        long len = prepared.length();
        if (len <= 0) return "THE FILE IS EMPTY";
        if (len > PackLimits.cap(slot)) return "THE FILE IS OVER " + PackLimits.size(PackLimits.cap(slot)) + " FOR THIS SLOT";
        if (!p.slots.containsKey(slot) && PackLimits.kind(slot) == PackLimits.K_ICON && p.icons() >= PackLimits.MAX_ICONS) return "A PRESET TAKES AT MOST " + PackLimits.MAX_ICONS + " ICONS";
        File dir = new File(root, id);
        File tmp = new File(dir, ".copy.tmp");
        try {
            copy(prepared, tmp);
            Entry old = p.slots.get(slot);
            if (old != null) new File(dir, fileName(slot, old.ext)).delete();
            File dst = new File(dir, fileName(slot, ext));
            dst.delete();
            if (!tmp.renameTo(dst)) return "COULD NOT SAVE THE FILE";
        } catch (IOException e) {
            tmp.delete();
            return "COULD NOT SAVE THE FILE";
        }
        Entry e = new Entry();
        e.ext = ext;
        e.bytes = len;
        e.label = label == null ? "" : label.length() > 60 ? label.substring(0, 60) : label;
        p.slots.put(slot, e);
        return write(p) ? null : "COULD NOT SAVE THE PRESET";
    }

    synchronized boolean clearSlot(String id, String slot) {
        Preset p = get(id);
        Entry e = p == null ? null : p.slots.get(slot);
        if (e == null) return false;
        new File(new File(root, id), fileName(slot, e.ext)).delete();
        p.slots.remove(slot);
        return write(p);
    }

    synchronized boolean delete(String id) {
        if (!PackLimits.validId(id)) return false;
        File d = new File(root, id);
        File[] fs = d.listFiles();
        if (fs != null) for (File f : fs) if (f.isFile()) f.delete();
        return d.delete();
    }

    // ------------------------------------------------------------------ disk

    private Preset read(String id) {
        File jf = new File(new File(root, id), "preset.json");
        if (!jf.isFile() || jf.length() > 256 * 1024) return null;
        try {
            byte[] b = new byte[(int) jf.length()];
            try (InputStream in = new FileInputStream(jf)) {
                int n = 0, k;
                while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
            }
            JSONObject o = new JSONObject(new String(b, StandardCharsets.UTF_8));
            Preset p = new Preset();
            p.id = id;
            p.name = o.optString("name", "");
            if (!PackLimits.validName(p.name)) p.name = "Preset";
            p.favorite = o.optBoolean("favorite");
            p.created = o.optLong("created");
            JSONObject sl = o.optJSONObject("slots");
            if (sl != null) {
                Iterator<String> it = sl.keys();
                while (it.hasNext()) {
                    String slot = it.next();
                    JSONObject j = sl.optJSONObject(slot);
                    if (j == null || PackLimits.kind(slot) == PackLimits.K_NONE) continue;
                    String ext = PackLimits.ext(slot, j.optString("ext", ""));
                    if (ext == null) continue;
                    File f = new File(new File(root, id), fileName(slot, ext));
                    if (!f.isFile()) continue;
                    Entry e = new Entry();
                    e.ext = ext;
                    e.bytes = f.length();
                    e.label = j.optString("label", "");
                    p.slots.put(slot, e);
                }
            }
            return p;
        } catch (IOException e) {
            return null;
        } catch (JSONException e) {
            return null;
        }
    }

    private boolean write(Preset p) {
        try {
            JSONObject o = new JSONObject();
            o.put("name", p.name);
            o.put("favorite", p.favorite);
            o.put("created", p.created);
            JSONObject sl = new JSONObject();
            for (Map.Entry<String, Entry> e : p.slots.entrySet()) {
                JSONObject j = new JSONObject();
                j.put("ext", e.getValue().ext);
                j.put("bytes", e.getValue().bytes);
                j.put("label", e.getValue().label);
                sl.put(e.getKey(), j);
            }
            o.put("slots", sl);
            File dir = new File(root, p.id);
            if (!dir.isDirectory() && !dir.mkdirs()) return false;
            File tmp = new File(dir, ".preset.tmp"), dst = new File(dir, "preset.json");
            try (OutputStream out = new FileOutputStream(tmp)) { out.write(o.toString().getBytes(StandardCharsets.UTF_8)); }
            dst.delete();
            return tmp.renameTo(dst);
        } catch (IOException e) {
            return false;
        } catch (JSONException e) {
            return false;
        }
    }

    static void copy(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buf = new byte[16 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }
}
