package com.nokoding.deck;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * 2.54: the Android side of phone music (PhoneMusicCore has the routes and the rules). Created by name (MusicDoors,
 * kept by proguard-rules.pro). The public build leaves it out. Not run on a TV.
 */
final class PhoneMusicServe implements MusicDoor, MusicHub.PhoneKeys, PhoneMusicCore.Host {
    static final String P_ON = "phoneMusic";

    private final PhoneMusicCore core = new PhoneMusicCore(this);
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile Context app;

    PhoneMusicServe() {}

    @Override public boolean takes(String path) { return PhoneMusicCore.takes(path); }

    @Override public PackRoutes.Reply take(Context c, NoteHttp.Head head, InputStream body, Socket socket, OutputStream out,
                                           String deviceId, String deviceName) {
        app = c.getApplicationContext();
        main.post(() -> MusicHub.get(app).phoneKeys(this));
        return core.take(head, body, socket, out, deviceId, deviceName);
    }

    @Override public void stop() {
        core.clear();
        final Context c = app;
        if (c != null) main.post(() -> MusicHub.get(c).phoneOff());
    }

    @Override public void changed(Context c) {
        app = c.getApplicationContext();
        if (!off()) return;
        core.clear();
        main.post(() -> MusicHub.get(app).phoneOff());
    }

    @Override public boolean press(int act) { return core.press(act); }

    // ------------------------------------------------------------------ what the core asks

    @Override public long now() { return SystemClock.uptimeMillis(); }

    @Override public boolean off() {
        SharedPreferences p = app.getSharedPreferences("deck", Context.MODE_PRIVATE);
        return !p.getBoolean(P_ON, true) || !p.getBoolean(MusicGate.P_ON, true);
    }

    @Override public boolean idle() {
        PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        return pm != null && !pm.isInteractive();
    }

    /** Reads only the size of the picture. */
    @Override public boolean fits(byte[] b) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(b, 0, b.length, o);
        return o.outWidth >= 1 && o.outHeight >= 1 && o.outWidth <= PhoneMusicWire.COVER_EDGE && o.outHeight <= PhoneMusicWire.COVER_EDGE;
    }

    @Override public boolean paired(String deviceId) {
        NoteHub hub = NoteHub.peek();
        if (hub == null) return true;
        for (PairBook.Device d : hub.devices()) if (d.id.equals(deviceId)) return true;
        return false;
    }

    @Override public void show(PhoneMusicBook.Phone p, byte[] art, int stamp) {
        final Context c = app;
        // no phone left to show: switched off there, or long gone. It leaves at once, not after five minutes
        if (p == null) {
            main.post(() -> MusicHub.get(c).phoneOff());
            return;
        }
        final MusicHub.Now n = new MusicHub.Now();
        n.id = "phone:" + p.id;
        n.phone = true;
        n.app = p.name.isEmpty() ? "Phone" : p.name;
        n.title = p.title.isEmpty() ? "Playing" : p.title;
        n.artist = p.artist;
        n.album = p.album;
        n.durMs = p.durMs;
        n.posMs = p.posMs;
        n.posAt = p.at;
        n.speed = p.speed;
        n.playing = p.playing;
        main.post(() -> MusicHub.get(c).phone(n, art, stamp));
    }
}
