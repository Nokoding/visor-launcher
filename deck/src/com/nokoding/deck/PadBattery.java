package com.nokoding.deck;

import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.input.InputManager;
import android.os.Build;
import android.os.Handler;
import android.view.InputDevice;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.35: reads the battery of the connected controllers (Android 12 and newer) for the control center readout and the
 * LOW BATTERY NOTE. NoteHub starts the watch once per process. A pad whose level Android cannot report is left out.
 * The note goes through NoteHub.submit like Deck's other notes, so do not disturb and notifications off apply.
 */
final class PadBattery {
    private PadBattery() {}

    static final String PREF_ON = "padBatteryNote", PREF_SAID = "padBatterySaid";
    private static final long CHECK_MS = 60000, FIRST_MS = 8000;

    static final class Reading {
        final String pad;
        final int percent;
        final boolean charging;
        Reading(String pad, int percent, boolean charging) { this.pad = pad; this.percent = percent; this.charging = charging; }
    }

    static List<Reading> read(Context c) {
        ArrayList<Reading> out = new ArrayList<>();
        try {
            InputManager im = (InputManager) c.getSystemService(Context.INPUT_SERVICE);
            if (im == null || Build.VERSION.SDK_INT < 31) return out;
            for (int id : im.getInputDeviceIds()) {
                InputDevice d = im.getInputDevice(id);
                if (d == null || !InputMode.has(d.getSources(), InputDevice.SOURCE_GAMEPAD)) continue;
                android.hardware.BatteryState b = d.getBatteryState();
                if (b == null || !b.isPresent()) continue;
                int pct = BatteryAlert.percent(b.getCapacity());
                if (pct >= 0) out.add(new Reading(d.getDescriptor(), pct, b.getStatus() == android.hardware.BatteryState.STATUS_CHARGING));
            }
        } catch (Throwable ignored) {
            // no reading is the same as no controller
        }
        return out;
    }

    static void watch(final Context app, final Handler h) {
        h.postDelayed(new Runnable() {
            @Override public void run() {
                try { check(app); } catch (Throwable ignored) {}
                h.postDelayed(this, CHECK_MS);
            }
        }, FIRST_MS);
    }

    private static void check(Context app) {
        SharedPreferences p = app.getSharedPreferences("deck", Context.MODE_PRIVATE);
        NoteHub hub = NoteHub.get(app);
        // with the row or notifications off nothing is marked as said, so turning them on still warns
        if (!p.getBoolean(PREF_ON, true) || !hub.enabled()) return;
        String old = p.getString(PREF_SAID, "");
        BatteryAlert alert = BatteryAlert.load(old);
        for (Reading r : read(app)) {
            int pct = alert.update(r.pad, r.percent, r.charging);
            if (pct < 0) continue;
            NoteModel.Note n = new NoteModel.Note(NoteModel.SRC_TV, "deck-battery:" + r.pad);
            n.pkg = app.getPackageName();
            n.app = "VISOR";
            n.sender = "LOW BATTERY";
            n.conv = "BATTERY";
            n.text = BatteryAlert.text(pct);
            n.whenMs = System.currentTimeMillis();
            hub.submit(n, "SOURCE  VISOR BATTERY\nTEXT  " + n.text);
        }
        String now = alert.save();
        if (!now.equals(old)) p.edit().putString(PREF_SAID, now).apply();
    }
}
