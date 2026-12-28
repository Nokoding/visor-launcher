package com.nokoding.deck;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.HashSet;
import java.util.List;

/**
 * 2.64 IPHONE AND IPAD ALERTS: keeps the Bluetooth LE link to the one paired iPhone or iPad while Deck's process lives,
 * and hands each new alert to NoteHub like any other note. The protocol is AncsLink, the decisions are AncsPlan. LinkKeep
 * calls sync, so it comes back after a boot and after an update. Main thread only. What an alert says is never written
 * down here. Private build only, Android 12 and newer. Not run on a TV.
 */
@SuppressLint({"MissingPermission", "NewApi"})   // every way in looks at the permission and the Android version first
@SuppressWarnings("deprecation")   // Android 12 has only the older call for a broadcast's device
public final class AncsKeep implements IosDoor, AncsLink.Host {
    private static final long SETTLE_MS = 2_000;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final HashSet<String> calls = new HashSet<>();
    private Context app;
    private AncsLink link;
    private boolean listening, connected;
    private int held, round;

    public AncsKeep() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("deck", Context.MODE_PRIVATE); }

    // ---- the pairing screen and the test own Bluetooth while they are open

    /** The screen calls this with true before it starts its own link, and with false when that is closed. */
    static void hold(Context c, boolean on) {
        IosDoor door = IosDoors.get();
        if (!(door instanceof AncsKeep)) return;
        AncsKeep k = (AncsKeep) door;
        k.app = c.getApplicationContext();
        k.held = Math.max(0, k.held + (on ? 1 : -1));
        if (on) k.stop();
        else k.h.postDelayed(k.again, SETTLE_MS);   // the screen's link gets a moment to let go
    }

    private final Runnable again = () -> { if (app != null) LinkKeep.get(app).request("iphone alerts"); };

    // ---- what is in the way

    private static boolean granted(Context c) {
        return c.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED;
    }

    private int blocker(Context c) {
        if (Build.VERSION.SDK_INT < 31) return AncsPlan.NEEDS_ANDROID;
        try {
            BluetoothManager m = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter a = m == null ? null : m.getAdapter();
            if (a == null) return AncsPlan.NO_LE;
            boolean perm = granted(c), on = a.isEnabled();
            List<String> saved = AncsPlan.parse(prefs(c).getString(PREF_DEVICE, ""));
            boolean paired = !saved.isEmpty();
            if (perm && on) {
                paired = false;
                for (BluetoothDevice d : a.getBondedDevices()) if (AncsPlan.mayConnect(saved, d.getAddress(), true)) paired = true;
            }
            return AncsPlan.blocker(perm, on, !on || a.getBluetoothLeAdvertiser() != null, paired);
        } catch (RuntimeException e) {
            return AncsPlan.NO_PERMISSION;
        }
    }

    @Override
    public void sync(Context c) {
        app = c.getApplicationContext();
        boolean on = prefs(app).getBoolean(PREF_ON, false);
        listen(on && Build.VERSION.SDK_INT >= 31);
        int plan = AncsPlan.plan(on, Build.VERSION.SDK_INT, held > 0, true, true, true, true);
        if (plan == AncsPlan.RUN) plan = blocker(app);
        if (plan != AncsPlan.RUN) { stop(); return; }
        if (link != null) return;
        try {
            link = new AncsLink(app, this, true);
            link.keep(AncsPlan.parse(prefs(app).getString(PREF_DEVICE, "")));
            log("WAITING FOR THE IPHONE OR IPAD");
        } catch (RuntimeException e) {
            stop();
            log("COULD NOT START, " + e.getClass().getSimpleName());
        }
    }

    private void stop() {
        AncsLink l = link;
        link = null;
        if (l == null) return;
        l.close();
        lost();
        log("LINK CLOSED");
    }

    @Override
    public boolean wanted(Context c) { return Build.VERSION.SDK_INT >= 31 && prefs(c).getBoolean(PREF_ON, false); }

    @Override
    public String status(Context c) { return AncsPlan.status(prefs(c).getBoolean(PREF_ON, false), blocker(c), connected); }

    @Override
    public boolean ready(Context c) { return blocker(c) == AncsPlan.RUN; }

    private void log(String s) {
        try { LinkLog.get(app).add(LinkLogFmt.K_NOTE, "IPHONE ALERTS: " + s); } catch (RuntimeException ignored) {}
    }

    // ---- Bluetooth off and on, and a pairing that comes or goes

    private void listen(boolean on) {
        if (on == listening) return;
        try {
            if (on) {
                IntentFilter f = new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
                f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
                // the Bluetooth app sends these, so the receiver is exported; only Android may send them
                if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(events, f, Context.RECEIVER_EXPORTED);
                else app.registerReceiver(events, f);
            } else {
                app.unregisterReceiver(events);
            }
            listening = on;
        } catch (RuntimeException ignored) {}
    }

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i == null ? null : i.getAction();
            h.removeCallbacks(again);
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(a)) {
                int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR);
                if (s == BluetoothAdapter.STATE_TURNING_OFF || s == BluetoothAdapter.STATE_OFF) stop();
                else if (s == BluetoothAdapter.STATE_ON) h.postDelayed(again, SETTLE_MS);
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(a)) {
                BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (d == null || !AncsPlan.mayConnect(AncsPlan.parse(prefs(app).getString(PREF_DEVICE, "")), d.getAddress(), true)) return;
                if (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0) == BluetoothDevice.BOND_NONE) stop();
                h.postDelayed(again, SETTLE_MS);
            }
        }
    };

    // ---- from the link

    @Override
    public void changed() {
        boolean now = link != null && link.reading();
        if (now == connected) return;
        connected = now;
        log(now ? "CONNECTED" : "NOT CONNECTED");
    }

    @Override
    public void alert(AncsLink.Alert a) {
        if (app == null || !prefs(app).getBoolean(PREF_ON, false)) return;
        // 2.67: a changed alert counts only from Visor Link, whose test alert keeps one name. Others would pop twice
        if (a.update && !AncsPlan.ownApp(a.appId)) return;
        // no words here either: this line says whether a test alert reached the TV at all
        if (AncsPlan.ownApp(a.appId)) log("AN ALERT FROM VISOR LINK ARRIVED" + (a.update ? ", AS A CHANGE" : ""));
        NoteModel.Note n = AncsPlan.note(round + ":" + a.uid, a.appId, a.app, a.title, a.text, a.category, a.flags, System.currentTimeMillis());
        if (n.call) calls.add(n.id);
        // no words from the alert in here: the lab shows where it came from and how it was marked
        NoteHub.get(app).submit(n, "SOURCE  IPHONE\nPACKAGE  " + n.pkg + "\nCATEGORY  " + a.category + "\nFLAGS  silent=" + n.silent + " call=" + n.call);
    }

    @Override
    public void gone(int uid) {
        if (app == null) return;
        String id = "ios:" + round + ":" + uid;
        calls.remove(id);
        NoteHub.get(app).withdraw(id);
    }

    /** The numbers of alerts are good for one connection. A call card must not stay up for good once the link is gone. */
    @Override
    public void lost() {
        if (app != null) for (String id : calls) NoteHub.get(app).withdraw(id);
        calls.clear();
        round++;
        changed();
    }
}
