package com.nokoding.deck;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;

/**
 * 2.50: the Android side of PUT /zip. It gives ZipRoute Deck's folders, and when a pack lands it makes it the current one
 * (if the phone asked), has sounds, icons and wallpaper load again the way a preset change does, and shows one toast.
 * Created by name (UploadDoors, kept by proguard-rules.pro). The public build leaves it out. Not run on a TV.
 */
final class ZipServe implements UploadDoor {
    ZipServe() {}

    @Override public boolean takes(String path) { return "/zip".equals(path); }

    @Override public PackRoutes.Reply take(Context c, NoteHttp.Head head, InputStream body) {
        final Context app = c.getApplicationContext();
        File ext = app.getExternalFilesDir(null);
        final File base = ext == null ? app.getFilesDir() : ext;
        return ZipRoute.handle(new ZipRoute.Host() {
            @Override public File base() { return base; }
            @Override public long free() { return new android.os.StatFs(base.getPath()).getAvailableBytes(); }
            @Override public void installed(String kind, String name, boolean use) { landed(app, kind, name, use); }
        }, head, body);
    }

    @Override public PackRoutes.Shelf shelf(Context c, PackApply.KV kv, Runnable changed) {
        File ext = c.getExternalFilesDir(null);
        return new ZipShelf(ext == null ? c.getFilesDir() : ext, kv, changed);
    }

    private static void landed(final Context app, final String kind, final String name, final boolean use) {
        SharedPreferences prefs = app.getSharedPreferences("deck", Context.MODE_PRIVATE);
        boolean sound = ZipKind.SOUND.equals(kind), icon = ZipKind.ICON.equals(kind);
        String key = sound ? "soundPack" : icon ? "iconPack" : "wallpaper";
        String value = sound || icon ? name : Wallpapers.sel(name);
        final boolean current = value.equals(prefs.getString(key, ""));
        if (use && !current) prefs.edit().putString(key, value).apply();
        final String said = (sound ? "Sound pack " : icon ? "Icon pack " : "Wallpaper pack ") + name
                + (use ? " installed and selected" : " installed");
        new Handler(Looper.getMainLooper()).post(() -> {
            if (use || current) {
                NoteHub hub = NoteHub.peek();
                if (sound && hub != null) hub.packChanged();
                PackHost.get(app).notifyChanged();
            }
            HomeActivity front = HomeActivity.front;
            if (front != null) front.linkToast(said);
            else try { Toast.makeText(app, said, Toast.LENGTH_SHORT).show(); } catch (Throwable ignored) {}
        });
    }
}
