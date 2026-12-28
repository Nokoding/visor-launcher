package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.Locale;

/**
 * 2.23 Setup, SYSTEM, INPUT LAB. Press a remote key, then a pad button, and read the verdict. It shows what
 * the last input event said about itself: the device name, the source number in hex, whether Android calls the
 * device virtual, the vendor id, the key code and the verdict InputMode gave it, and how many keys were seen by
 * Deck's window and by the overlay service. The onn remote may report itself in an odd way and nothing could be
 * tried without the box, so this screen is how the real answer gets read off it. Back exits, as in every test
 * screen. It redraws when an event comes, no animation.
 *
 * 2.23.1: it also shows the evidence (axes, keyboard type, the last 12 key codes, the remote and pad scores and one
 * line on why the verdict is what it is, see InputEvidence). THIS DEVICE IS saves a manual REMOTE or GAMEPAD choice
 * for one device descriptor. LOG writes the whole report into NOTIFICATION LAB so it can be photographed.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class InputLabView extends TestScreen {

    private final android.content.SharedPreferences prefs;
    private String note = "";
    private long noteUntil;

    InputLabView(Context c, Host host, boolean reduce) {
        super(c, host, reduce, true);
        prefs = c.getSharedPreferences("deck", Context.MODE_PRIVATE);
        setChips(new String[]{"EXIT", "THIS DEVICE IS AUTO", "LOG"}, new float[]{120, 440, 110});
        refreshChip();
    }

    private void refreshChip() {
        InputEvidence.Device d = InputTrack.lastDevice();
        chipLabel[1] = "THIS DEVICE IS " + InputEvidence.OV_NAMES[d == null ? InputEvidence.OV_AUTO : d.override];
    }

    private void say(String t) { note = t; noteUntil = SystemClock.uptimeMillis() + 3500; postInvalidateDelayed(3600); }

    @Override boolean wantsAllKeys() { return true; }

    @Override void rawKey(KeyEvent e) { invalidate(); }

    @Override void bind(InputDevice d) {}

    @Override void padKey(KeyEvent e, int code, boolean down, boolean first) {}

    @Override void otherKey(int code, boolean down, boolean first) {}

    @Override
    void motion(MotionEvent e) {
        try {
            if (!InputMode.has(e.getSource(), InputMode.SRC_JOYSTICK)) return;
            float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
            float x = e.getAxisValue(MotionEvent.AXIS_X), y = e.getAxisValue(MotionEvent.AXIS_Y);
            float rx = e.getAxisValue(MotionEvent.AXIS_Z), ry = e.getAxisValue(MotionEvent.AXIS_RZ);
            float lt = e.getAxisValue(MotionEvent.AXIS_LTRIGGER), rt = e.getAxisValue(MotionEvent.AXIS_RTRIGGER);
            if (Math.max(Math.max(Math.abs(x), Math.abs(y)), Math.max(Math.abs(rx), Math.abs(ry))) > 0.5f || Math.abs(hx) > 0.5f || Math.abs(hy) > 0.5f
                    || lt > 0.5f || rt > 0.5f) {
                InputWatch.motion(e, InputMode.GAMEPAD, SystemClock.uptimeMillis());
                invalidate();
            }
        } catch (Throwable ignored) {}
    }

    @Override
    void chipClicked(int idx) {
        if (idx == 0) { exit(null); return; }
        InputEvidence.Device d = InputTrack.lastDevice();
        if (idx == 2 && d == null) {
            NoteHub.get(getContext()).addLab(keyLines());
            say("KEY TRACE ADDED TO SETUP → SYSTEM → TESTS → NOTIFICATION LAB");
            return;
        }
        if (d == null) { say("PRESS A KEY FIRST SO THE LAB KNOWS WHICH DEVICE TO CHANGE"); return; }
        if (idx == 1) {
            if (!InputEvidence.stableKey(d.key)) { say("THIS DEVICE HAS NO STABLE ID, SO THE CHOICE CANNOT BE SAVED"); return; }
            InputWatch.setOverride(prefs, d.key, InputEvidence.nextOverride(d.override));
            refreshChip();
            say("SAVED FOR THIS DEVICE: " + InputEvidence.OV_NAMES[d.override]);
        } else {
            NoteHub.get(getContext()).addLab(InputEvidence.report(d, InputTrack.lastResult(), sourceText(d.sources)) + "\n\n" + keyLines());
            say("REPORT ADDED TO SETUP → SYSTEM → TESTS → NOTIFICATION LAB");
        }
    }

    /** 2.28: the REMOTE MENU KEY check and the key trace (key code, scan code, device and which Deck handler took each key). */
    private static String keyLines() {
        PsService svc = PsService.live;
        return "REMOTE MENU KEY  " + RemoteCcKey.check(RemoteUi.menuKey, RemoteUi.learned, svc == null ? RemapTable.EMPTY : svc.remapTable())
                + "\n" + KeyTrace.report(25);
    }

    /** 2.36: the check that was Setup's REMOTE KEY CHECK row. It uses the saved rules, so it works with the service off too. */
    private String menuKeyText() {
        return RemoteCcKey.check(RemoteUi.menuKey, RemoteUi.learned, RemapPrefs.table(prefs));
    }

    /** 2.36: the check that was Setup's HOME KEY CHECK row: has the overlay service ever seen the Home button. */
    private String homeKeyText() {
        int n = prefs.getInt(PsService.PREF_HOME_N, 0);
        if (n <= 0) return "NOT SEEN YET. TURN ON THE OVERLAY SERVICE, PRESS HOME, THEN OPEN THIS AGAIN. IF IT STAYS EMPTY HOME CANNOT BE REMAPPED.";
        long ago = Math.max(0, (System.currentTimeMillis() - prefs.getLong(PsService.PREF_HOME_AT, 0)) / 1000);
        return "SEEN " + n + " TIMES, LAST " + (ago < 120 ? ago + " SECONDS" : (ago / 60) + " MINUTES") + " AGO. REMAPPING IT CAN WORK.";
    }

    @Override boolean animating(long now) { return false; }

    @Override
    void content(Canvas c, long now, float dt) {
        Ui.Theme t = Ui.T;
        refreshChip();
        head.setColor(t.text);
        c.drawText("INPUT LAB", 96, 112, head);
        small.setColor(t.dim);
        c.drawText("PRESS A KEY ON THE REMOTE, THEN A BUTTON ON THE PAD. THE VERDICT FOLLOWS THE KEYS THE DEVICE REALLY SENDS. BACK EXITS.", 96, 160, small);
        InputEvidence.Device d = InputTrack.lastDevice();
        InputEvidence.Result r = InputTrack.lastResult();
        if (!InputTrack.seen() || d == null || r == null) {
            big.setColor(t.a);
            big.setTextAlign(Paint.Align.CENTER);
            c.drawText("PRESS A KEY", 960, 420, big);
            big.setTextAlign(Paint.Align.LEFT);
        } else {
            big.setColor(t.a);
            c.drawText("VERDICT  " + InputMode.name(InputTrack.mode()), 96, 270, big);
            small.setColor(t.dim);
            c.drawText(InputEvidence.kind(d, r), 96, 306, small);
            float y = 350;
            row(c, t, y, "DEVICE", (d.name.isEmpty() ? "UNKNOWN" : d.name.toUpperCase(Locale.ROOT)) + "  (ID " + InputTrack.deviceId() + ")"); y += 40;
            row(c, t, y, "VENDOR  PRODUCT", InputEvidence.hex(d.vendor) + "  " + InputEvidence.hex(d.product)); y += 40;
            row(c, t, y, "EVENT SOURCE", InputTrack.hex(InputTrack.eventSource()) + "  " + sourceText(InputTrack.eventSource())); y += 40;
            row(c, t, y, "DEVICE SOURCES", InputTrack.hex(d.sources) + "  " + sourceText(d.sources)); y += 40;
            row(c, t, y, "AXES", InputEvidence.axesText(d.axes)); y += 40;
            row(c, t, y, "KEYBOARD", InputEvidence.kbTypeText(d.kbType) + "   VIRTUAL " + (d.virtual ? "YES" : "NO")
                    + "   LAYOUT KEYS PAD " + d.padCaps + " REMOTE " + d.remoteCaps
                    + "   GLYPHS " + (InputTrack.padStyle() == InputMode.STYLE_SONY ? "PLAYSTATION" : (InputTrack.padStyle() == InputMode.STYLE_XBOX ? "XBOX" : "GENERIC"))); y += 40;
            int kc = InputTrack.keyCode();
            row(c, t, y, InputTrack.wasMotion() ? "EVENT" : "KEY CODE", InputTrack.wasMotion() ? "STICK, TRIGGER, HAT OR POINTER MOTION"
                    : kc + "  " + KeyEvent.keyCodeToString(kc).replace("KEYCODE_", "") + (InputMode.isGamepadButton(kc) ? "  (GAMEPAD BUTTON)" : "")); y += 40;
            y = lines(c, t, y, "LAST 12 KEYS", InputEvidence.keysText(d), 104);
            row(c, t, y, "SCORE", "REMOTE " + d.remoteScore() + "   PAD " + d.padScore() + "   (FROM FACTS ALONE: REMOTE " + d.staticRemote() + "  PAD " + d.staticPad() + ")"); y += 40;
            row(c, t, y, "SEEN BY", "VISOR WINDOW " + InputTrack.windowKeys() + " KEYS     OVERLAY SERVICE " + (PsService.live == null ? "OFF" : InputTrack.serviceKeys() + " KEYS")); y += 40;
            lines(c, t, y, "WHY", r.why, 104);
        }
        row(c, t, 866, "REMOTE MENU KEY", menuKeyText());
        row(c, t, 898, "HOME KEY", homeKeyText());
        small.setColor(t.dim);
        c.drawText("THE DECLARED SOURCE NUMBERS ARE ONLY A HINT. A PAD ONLY BUTTON (A, B, L1, THUMB, MODE) OR A STICK MAKES A GAMEPAD.", 96, 930, small);
        c.drawText("A TV KEY (INPUT, CHANNEL, COLOUR, MEDIA, VOICE) OR A KEYBOARD KEY MAKES A REMOTE. THIS DEVICE IS SAVES A MANUAL CHOICE FOR ONE DEVICE.", 96, 962, small);
        if (note.length() > 0 && SystemClock.uptimeMillis() < noteUntil) {
            small.setColor(t.a);
            c.drawText(note, 96, 996, small);
        }
    }

    private float lines(Canvas c, Ui.Theme t, float y, String k, String v, int width) {
        small.setColor(t.dim);
        c.drawText(k, 96, y, small);
        mono.setColor(t.text);
        for (String line : wrap(v, width)) { c.drawText(line, 420, y, mono); y += 36; }
        return y + 4;
    }

    private void row(Canvas c, Ui.Theme t, float y, String k, String v) {
        small.setColor(t.dim);
        c.drawText(k, 96, y, small);
        mono.setColor(t.text);
        c.drawText(v, 420, y, mono);
    }

    /** Splits text at spaces into lines of at most width characters (at least one line). */
    static java.util.ArrayList<String> wrap(String s, int width) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String w : s.split(" ")) {
            if (cur.length() > 0 && cur.length() + 1 + w.length() > width) { out.add(cur.toString()); cur.setLength(0); }
            if (cur.length() > 0) cur.append(' ');
            cur.append(w);
        }
        out.add(cur.toString());
        return out;
    }

    /** The parts of a source number, in words. */
    static String sourceText(int s) {
        if (s == 0) return "NONE";
        StringBuilder b = new StringBuilder();
        if (InputMode.has(s, InputMode.SRC_GAMEPAD)) b.append("GAMEPAD ");
        if (InputMode.has(s, InputMode.SRC_JOYSTICK)) b.append("JOYSTICK ");
        if (InputMode.has(s, InputDevice.SOURCE_DPAD)) b.append("DPAD ");
        if (InputMode.has(s, InputDevice.SOURCE_KEYBOARD)) b.append("KEYBOARD ");
        if (InputMode.has(s, InputDevice.SOURCE_MOUSE)) b.append("MOUSE ");
        if (InputMode.has(s, InputDevice.SOURCE_TOUCHPAD)) b.append("TOUCHPAD ");
        if (InputMode.has(s, InputDevice.SOURCE_TOUCHSCREEN)) b.append("TOUCHSCREEN ");
        if (InputMode.has(s, InputDevice.SOURCE_TRACKBALL)) b.append("TRACKBALL ");
        return b.toString().trim();
    }
}
