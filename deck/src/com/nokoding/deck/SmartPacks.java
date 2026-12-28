package com.nokoding.deck;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;

/** 2.42 smart import on disk: which pack folders need the review, and saving the pack.json. Pure Java (java.io). */
final class SmartPacks {
    private SmartPacks() {}

    /** Written when the review opens, so Deck opens it by itself only once per install. */
    static final String OFFERED = ".deck-reviewed";
    /** A pack.json that Deck could not use is kept under this name when the review saves its own. */
    static final String ORIGINAL = "pack.json.orig";

    /** The files the sound loader would take: not over the size limit, at most 256, two folders deep. */
    static String[] files(File dir) {
        ArrayList<String> out = new ArrayList<>();
        walk(dir, "", 0, out);
        return out.toArray(new String[0]);
    }

    private static void walk(File dir, String prefix, int depth, ArrayList<String> out) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        Arrays.sort(fs);
        for (File f : fs) {
            if (out.size() >= 256 || f.getName().startsWith(".")) continue;
            if (f.isFile()) { if (f.length() <= PackZip.MAX_FILE) out.add(prefix + f.getName()); }
            else if (depth < 2) walk(f, prefix + f.getName() + "/", depth + 1, out);
        }
    }

    /** The pack.json of a pack folder, or null when there is none (or it is too big to be one). */
    static String json(File dir) {
        File f = new File(dir, "pack.json");
        if (!f.isFile() || f.length() > PackZip.MAX_JSON) return null;
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0, k;
            while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
            return new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    static boolean needs(File dir) {
        // vl- folders are Visor Link presets, which Deck writes itself
        return dir != null && dir.isDirectory() && !dir.getName().startsWith("vl-") && SmartReview.needed(dir.getName(), files(dir), json(dir));
    }

    static SmartReview review(File dir) { return SmartReview.of(dir.getName(), files(dir), json(dir)); }

    /** The packs that need the review and were never offered it, in name order. */
    static ArrayList<String> waiting(File packsDir) {
        ArrayList<String> out = new ArrayList<>();
        File[] subs = packsDir == null ? null : packsDir.listFiles();
        if (subs == null) return out;
        for (File d : subs) {
            if (d.isDirectory() && !d.getName().startsWith(".") && SoundMap.plainName(d.getName())
                    && !new File(d, OFFERED).exists() && needs(d)) out.add(d.getName());
        }
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    static void offered(File dir) {
        try { new File(dir, OFFERED).createNewFile(); } catch (IOException ignored) {}
    }

    private static boolean write(File f, String text) {
        File tmp = new File(f.getParentFile(), ".deck-write");
        try (OutputStream o = new FileOutputStream(tmp)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            tmp.delete();
            return false;
        }
        if (tmp.renameTo(f)) return true;
        tmp.delete();
        return false;
    }

    /** Writes the review's pack.json into the pack folder. */
    static boolean save(File dir, SmartReview r) {
        String text = r.json();
        if (dir == null || !dir.isDirectory() || text == null || text.length() > PackZip.MAX_JSON) return false;
        File f = new File(dir, "pack.json"), keep = new File(dir, ORIGINAL);
        if (f.isFile() && !keep.exists() && !SmartReview.saved(json(dir)) && !f.renameTo(keep)) return false;
        return write(f, text);
    }

    /** Unpacking the same zip again keeps what the person chose: copies the saved pack.json into the fresh folder. */
    static void keepSaved(File old, File fresh, String marker) {
        File m = new File(old, PackZip.MARKER);
        String saved = json(old);
        if (saved == null || !SmartReview.saved(saved) || !m.isFile() || m.length() >= 1024) return;
        try (InputStream in = new FileInputStream(m)) {
            byte[] b = new byte[(int) m.length()];
            int n = 0, k;
            while (n < b.length && (k = in.read(b, n, b.length - n)) > 0) n += k;
            if (marker.equals(new String(b, 0, n, StandardCharsets.UTF_8))) write(new File(fresh, "pack.json"), saved);
        } catch (IOException ignored) {
            // the person matches the sounds again
        }
    }
}
