package com.nokoding.deck;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import java.io.File;

/**
 * 2.26: the Android side of the packs routes. It owns the one PackStore, reads the budget from Setup, and applies an
 * activation to the saved settings (PackApply), the CUSTOM theme and the models folder. HomeActivity registers a
 * listener so it can reload sounds, icons, the wallpaper and the theme when a phone switches the preset. When Deck's
 * home is not running, the saved settings are already right and are read at the next start.
 * Untested on a device. The decisions are in PackApply and PackStore, which have JVM tests.
 */
final class PackHost implements PackRoutes.Host {
    interface Listener { void packsChanged(); }

    /** Set by HomeActivity while it lives. */
    static volatile Listener listener;

    @android.annotation.SuppressLint("StaticFieldLeak")
    private static PackHost inst;

    static synchronized PackHost get(Context c) {
        if (inst == null) inst = new PackHost(c.getApplicationContext());
        return inst;
    }

    final PackStore store;
    private final SharedPreferences prefs;
    private final File defaultModels;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PackApply.KV kv;

    private final Context ctx;

    private PackHost(Context c) {
        ctx = c;
        prefs = c.getSharedPreferences("deck", Context.MODE_PRIVATE);
        File ext = c.getExternalFilesDir(null);
        File base = ext == null ? c.getFilesDir() : ext;
        defaultModels = new File(base, "models");
        store = new PackStore(new File(base, "packs"), new File(base, "soundpacks"), new File(base, "icons"), new File(base, "wallpapers"));
        kv = new PackApply.KV() {
            @Override public String get(String k) { String v = prefs.getString(k, ""); return v == null ? "" : v; }
            @Override public void put(String k, String v) { prefs.edit().putString(k, v).apply(); }
        };
        refresh();
    }

    /** Reads the budget row and the active preset. Cheap, called before every request and by Setup. */
    PackStore refresh() {
        store.budget = PackApply.budgetBytes(prefs.getInt(PackApply.K_BUDGET_MB, 64));
        store.active = active();
        return store;
    }

    int budgetMb() {
        int mb = prefs.getInt(PackApply.K_BUDGET_MB, 64);
        for (int b : PackApply.BUDGET_MB) if (b == mb) return mb;
        return 64;
    }

    void setBudgetMb(int mb) { prefs.edit().putInt(PackApply.K_BUDGET_MB, mb).apply(); refresh(); }

    @Override public boolean zips() { return UploadDoors.get() != null; }

    @Override public PackRoutes.Shelf shelf() {
        UploadDoor door = UploadDoors.get();
        if (door == null) return null;
        return door.shelf(ctx, kv, () -> {
            NoteHub hub = NoteHub.peek();
            if (hub != null) hub.packChanged();
            notifyChanged();
        });
    }

    @Override public String active() {
        String a = kv.get(PackApply.K_ACTIVE);
        return store.get(a) == null ? "" : a;
    }

    @Override public void activate(String id) {
        PackApply.Out o = PackApply.activate(kv, store, id, defaultModels);
        if (o.themeJson != null) prefs.edit().putString(HomeActivity.PREF_CTHM, o.themeJson).putInt("theme", Ui.CUSTOM).apply();
        ControllerDraw.modelsDir = o.modelsDir;
        NoteHub hub = NoteHub.peek();
        if (hub != null) hub.packChanged();
        notifyChanged();
    }

    /** The active preset's CALL sound file, or null. */
    File callFile() {
        String a = active();
        return a.isEmpty() ? null : store.slotFile(a, "sound." + PackSlots.CALL);
    }

    /** The active preset's NOTE sound file, or null. When there is one it wins over NOTE SOUND FILE. */
    File noteFile() {
        String a = active();
        return a.isEmpty() ? null : store.slotFile(a, "sound." + PackSlots.NOTE);
    }

    /** Delete from Setup. A favorite goes too (Setup asks first). The active preset is deactivated. */
    PackStore.Res deletePreset(String id) {
        boolean was = id.equals(active());
        PackStore.Res r = store.deletePreset(id, true);
        if (r.ok() && was) activate("");
        return r;
    }

    /** Points the gyro test at the active preset's models. Call once at start, after Deck sets its own folder. */
    void fixModels() {
        String a = active();
        File m = a.isEmpty() ? null : store.modelsDir(a);
        ControllerDraw.modelsDir = m != null ? m : defaultModels;
    }

    /** Presets removed or changed from Setup: re-apply if needed. */
    void notifyChanged() {
        final Listener l = listener;
        if (l != null) main.post(l::packsChanged);
    }
}
