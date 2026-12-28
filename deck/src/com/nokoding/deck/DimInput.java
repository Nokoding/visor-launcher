package com.nokoding.deck;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * 2.31 brightness controls, the Android side of the gesture: hold R1 and spin the right thumbstick (or push it up and
 * down, see BRIGHTNESS STICK), and press R3 for night light. One of these lives in the overlay service and one in
 * Deck's window, so the gesture works over other apps and inside Deck. The rules are DimHoldGate and DimStick (pure,
 * tested). The hold key is never taken, like stick volume. R3 is taken only while the hold key is down.
 *
 * Both copies may see the same event, so the toggle and the stick go through the hub's DimDedupe by event time.
 * If STICK VOLUME uses the same key, the stick belongs to the volume and only night light stays on this key.
 */
final class DimInput {
    private final DimHoldGate gate = new DimHoldGate();
    /** Set by onKey: the hold key came up with no brightness gesture, so Deck may now do its shoulder switch. */
    boolean tap;
    private int volKey;

    /** Reads the hold key from the hub's settings. volumeKey is STICK VOLUME's key (0 when off). */
    void load(DimHub hub, int volumeKey) {
        volKey = volumeKey;
        gate.config(hub.cfg.holdKey);
    }

    boolean enabled() { return gate.enabled(); }

    int holdKey() { return gate.holdKey(); }

    boolean held() { return gate.held(SystemClock.uptimeMillis()); }

    /** True when the stick belongs to brightness (the same key is not also stick volume). */
    boolean stickOwned() { return gate.enabled() && volKey != gate.holdKey(); }

    void release(DimHub hub) {
        boolean was = gate.held(SystemClock.uptimeMillis());
        gate.reset();
        if (was) hub.stickRelease();
    }

    /** @return true when the key must be taken (R3 while the hold key is down). */
    boolean onKey(DimHub hub, KeyEvent e) {
        tap = false;
        if (e == null || !gate.enabled()) return false;
        boolean wasHeld = gate.held(SystemClock.uptimeMillis());
        gate.onKey(e.getKeyCode(), e.getAction() == KeyEvent.ACTION_DOWN, e.getRepeatCount(), SystemClock.uptimeMillis(), hub.gestureSerial);
        if (gate.act == DimHoldGate.TOGGLE_NIGHT && hub.keyDup.first(e.getEventTime())) hub.toggleNight(true);
        tap = gate.act == DimHoldGate.TAP;
        if (wasHeld && !gate.held(SystemClock.uptimeMillis())) hub.stickRelease();
        return gate.taken;
    }

    private static float axis(MotionEvent e, InputDevice d, int a) {
        if (d != null && d.getMotionRange(a, e.getSource()) == null) return 0f;
        float v = e.getAxisValue(a);
        return Float.isNaN(v) ? 0f : v;
    }

    /** A joystick event while the hold key is down. @return true when it counted. */
    boolean onMotion(DimHub hub, MotionEvent e) {
        if (e == null || !stickOwned() || !held()) return false;
        if ((e.getSource() & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return false;
        if (e.getActionMasked() != MotionEvent.ACTION_MOVE) return false;
        InputDevice d = e.getDevice();
        boolean zr = d == null || d.getMotionRange(MotionEvent.AXIS_Z, e.getSource()) != null;
        float x = axis(e, d, zr ? MotionEvent.AXIS_Z : MotionEvent.AXIS_RX);
        float y = axis(e, d, zr ? MotionEvent.AXIS_RZ : MotionEvent.AXIS_RY);
        gate.touch(SystemClock.uptimeMillis());
        return hub.stickEvent(x, y, e.getEventTime());
    }

    /** A stick or pad moved far enough to count as someone being there (drift does not). */
    static boolean significant(MotionEvent e) {
        if (e == null) return false;
        int src = e.getSource();
        if ((src & InputDevice.SOURCE_JOYSTICK) != InputDevice.SOURCE_JOYSTICK) return true;   // pointer, touchpad, mouse
        float m = 0f;
        int[] ax = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y};
        for (int a : ax) m = Math.max(m, Math.abs(e.getAxisValue(a)));
        return m > 0.3f;
    }
}
