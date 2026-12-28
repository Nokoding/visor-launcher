package com.nokoding.deck;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Locale;

/**
 * 2.23.1: NOTE SOUND FILE. The note sound is DEFAULT (the pack's note file, or the built in tone, as before) or one
 * sound file from the sound pack folders, saved as "pack/file". Pure Java (java.io only). The full pack system is part B.
 * Rules are the same as for pack files: plain names, .wav .ogg .mp3, at most 1 MB.
 */
final class NoteSoundFile {
    private NoteSoundFile() {}

    static final String PREF = "noteSoundFile";
    static final int MAX_LIST = 60;
    static final long MAX_BYTES = 1024 * 1024;

    /**
     * 2.26 with 2.23.1: which source plays for a note. The active preset's NOTE slot wins when it has one, else the
     * NOTE SOUND FILE choice, else the default. True means the NOTE SOUND FILE choice may be applied.
     */
    static boolean useFile(boolean presetHasNote) { return !presetHasNote; }

    static boolean audioName(String f) {
        if (!SoundMap.plainName(f) || f.startsWith(".")) return false;
        String l = f.toLowerCase(Locale.ROOT);
        for (String e : SoundMap.EXTS) if (l.endsWith(e)) return true;
        return false;
    }

    /** "pack/file" to {pack, file}, or null when it is not a plain pack and sound file name. */
    static String[] parse(String spec) {
        if (spec == null) return null;
        int s = spec.indexOf('/');
        if (s <= 0 || s != spec.lastIndexOf('/')) return null;
        String pack = spec.substring(0, s), file = spec.substring(s + 1);
        if (!SoundMap.plainName(pack) || pack.startsWith(".") || !audioName(file)) return null;
        return new String[]{pack, file};
    }

    /** The sound files in every pack folder, as "pack/file", sorted, at most MAX_LIST. */
    static String[] scan(File packsDir) {
        ArrayList<String> out = new ArrayList<>();
        File[] packs = packsDir == null ? null : packsDir.listFiles();
        if (packs != null) {
            for (File p : packs) {
                if (!p.isDirectory() || !SoundMap.plainName(p.getName()) || p.getName().startsWith(".")) continue;
                File[] fs = p.listFiles();
                if (fs == null) continue;
                for (File f : fs) if (f.isFile() && audioName(f.getName()) && f.length() <= MAX_BYTES && f.length() > 0) out.add(p.getName() + "/" + f.getName());
            }
        }
        String[] a = out.toArray(new String[0]);
        Arrays.sort(a, String.CASE_INSENSITIVE_ORDER);
        return a.length > MAX_LIST ? Arrays.copyOf(a, MAX_LIST) : a;
    }

    /** The file for a saved choice, or null for DEFAULT, a bad name, a missing file or a file that is too big. */
    static File resolve(File packsDir, String spec) {
        String[] pf = parse(spec);
        if (pf == null || packsDir == null) return null;
        File f = new File(new File(packsDir, pf[0]), pf[1]);
        return f.isFile() && f.length() > 0 && f.length() <= MAX_BYTES ? f : null;
    }

    /** Row values: DEFAULT first, then the files. */
    static String[] choices(String[] files) {
        String[] v = new String[files.length + 1];
        v[0] = "DEFAULT";
        for (int i = 0; i < files.length; i++) v[i + 1] = files[i].toUpperCase(Locale.ROOT);
        return v;
    }

    /** Index into choices() for a saved spec. 0 when it is DEFAULT or no longer there. */
    static int indexOf(String[] files, String spec) {
        if (spec == null) return 0;
        for (int i = 0; i < files.length; i++) if (files[i].equals(spec)) return i + 1;
        return 0;
    }

    /** The spec to save for a row position, "" for DEFAULT. */
    static String specAt(String[] files, int sel) { return sel >= 1 && sel <= files.length ? files[sel - 1] : ""; }
}
