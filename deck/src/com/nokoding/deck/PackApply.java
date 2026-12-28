package com.nokoding.deck;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 2.26: what activating a preset changes, pure Java. It writes the same saved choices the Setup rows write (sound pack,
 * icon pack, wallpaper) and returns the theme and the models folder for the Android side to apply. A category a preset
 * lacks is left alone. The choices you had before the first preset are saved when you go from no preset to a preset,
 * and come back when you go to none. Switching between presets keeps that first save.
 */
final class PackApply {
    private PackApply() {}

    /** The saved settings (SharedPreferences on the box, a map in the tests). get returns "" when a key is missing. */
    interface KV {
        String get(String key);
        void put(String key, String value);
    }

    static final String K_ACTIVE = "packActive", K_PREV = "packPrev", K_BUDGET_MB = "packBudgetMb";
    static final String K_SOUND = "soundPack", K_ICON = "iconPack", K_WALL = "wallpaper";
    static final int[] BUDGET_MB = {16, 32, 64, 128, 256};

    static final class Out {
        /** ThemeSpec JSON for the CUSTOM theme, or null when the preset has no usable theme. */
        String themeJson;
        /** Where the gyro test reads models from now. */
        File modelsDir;
        /** What is active after the call ("" for none). */
        String active = "";
    }

    static long budgetBytes(int mb) {
        for (int b : BUDGET_MB) if (b == mb) return b * 1024L * 1024L;
        return PackStore.DEFAULT_BUDGET;
    }

    private static String[] prev(KV kv) {
        String[] f = kv.get(K_PREV).split("\t", -1);
        if (f.length != 3) return new String[]{"", "", ""};
        return f;
    }

    /** id "" (or an id that is not in the store) means no preset. defaultModels is Deck's own models folder. */
    static Out activate(KV kv, PackStore st, String id, File defaultModels) {
        Out out = new Out();
        out.modelsDir = defaultModels;
        PackStore.Preset np = id == null || id.isEmpty() ? null : st.get(id);
        boolean wasActive = !kv.get(K_ACTIVE).isEmpty();
        if (np == null) {
            if (wasActive) {
                String[] b = prev(kv);
                kv.put(K_SOUND, b[0]);
                kv.put(K_ICON, b[1]);
                kv.put(K_WALL, b[2]);
                kv.put(K_PREV, "");
            }
            kv.put(K_ACTIVE, "");
            st.active = "";
            return out;
        }
        String[] base;
        if (wasActive) base = prev(kv);
        else {
            base = new String[]{kv.get(K_SOUND), kv.get(K_ICON), kv.get(K_WALL)};
            kv.put(K_PREV, base[0] + "\t" + base[1] + "\t" + base[2]);
        }
        String folder = PackSlots.folder(np.id);
        kv.put(K_SOUND, np.has(PackSlots.K_SOUND) ? folder : base[0]);
        kv.put(K_ICON, np.has(PackSlots.K_ICON) ? folder : base[1]);
        kv.put(K_WALL, np.has(PackSlots.K_WALL) ? Wallpapers.sel(folder) : base[2]);
        kv.put(K_ACTIVE, np.id);
        st.active = np.id;
        st.touch(np.id);
        File models = st.modelsDir(np.id);
        if (models != null) out.modelsDir = models;
        File tf = st.slotFile(np.id, "theme");
        if (tf != null) {
            ThemeSpec t = ThemeSpec.parse(readText(tf));
            if (t != null) out.themeJson = t.toJson();
        }
        out.active = np.id;
        return out;
    }

    private static String readText(File f) {
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), ThemeSpec.MAX_FILE)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return new String(b, 0, n, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }
}
