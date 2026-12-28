package com.nokoding.deck;

import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/** 2.23: the Android side of InputTrack. Reads a key or motion event and records which device it came from. */
final class InputWatch {
    private InputWatch() {}

    static final String P_OVERRIDES = "inputOverrides";
    private static boolean loaded;

    /** Loads the saved THIS DEVICE IS overrides once per process. Call from every entry point that has prefs. */
    static synchronized void init(android.content.SharedPreferences prefs) {
        if (loaded || prefs == null) return;
        loaded = true;
        try { InputTrack.loadOverrides(prefs.getString(P_OVERRIDES, "")); } catch (Throwable ignored) { }
    }

    /** Sets THIS DEVICE IS for a device and saves it. */
    static void setOverride(android.content.SharedPreferences prefs, String key, int ov) {
        String saved = InputTrack.setOverride(key, ov);
        try { if (prefs != null) prefs.edit().putString(P_OVERRIDES, saved).apply(); } catch (Throwable ignored) { }
    }

    /** 2.28: the key of an event as a REMAP style key id: the key code, or the scan code with the device ids when there is no code. */
    static long keyId(KeyEvent e) {
        int code = e.getKeyCode();
        if (code != 0) return RemapKey.pack(code, 0, 0, 0);
        InputDevice d = e.getDevice();
        return RemapKey.pack(0, e.getScanCode(), d == null ? 0 : d.getVendorId(), d == null ? 0 : d.getProductId());
    }

    /** 2.28: one line in the KEY TRACE of INPUT LAB, LOG. First presses and releases only. Never throws. */
    /** 2.47: true while a password is being typed, so no key is kept anywhere. */
    static volatile boolean secret;

    static void trace(KeyEvent e, String where, String what) {
        try {
            if (e == null || e.getRepeatCount() != 0 || secret) return;
            InputDevice d = e.getDevice();
            KeyTrace.note(e.getEventTime(), e.getKeyCode(), e.getScanCode(), d == null ? "" : d.getName(), e.getDeviceId(), e.getAction() == KeyEvent.ACTION_DOWN, where, what);
        } catch (Throwable ignored) { }
    }

    private static final int[] PAD_PROBE = {96, 97, 99, 100, 102, 103, 104, 105, 106, 107, 108, 109};
    private static final int[] REMOTE_PROBE = {3, 82, 165, 166, 167, 170, 172, 176, 178, 183, 184, 185, 186, 85, 89, 90, 219, 231};

    /** The evidence record for a device, built from what Android says about it the first time it is seen. Never null. */
    static InputEvidence.Device profile(InputDevice d, int fallbackId) {
        String key = "id:" + fallbackId;
        try {
            if (d != null) {
                String ds = d.getDescriptor();
                key = ds == null || ds.isEmpty() ? "id:" + d.getId() : ds;
            }
        } catch (Throwable ignored) { }
        InputEvidence.Device have = InputTrack.device(key);
        if (have != null) return have;
        int axes = 0, kb = 0, padCaps = 0, remoteCaps = 0, vendor = 0, product = 0, sources = 0;
        boolean virt = d == null;
        String name = "";
        try {
            if (d != null) {
                name = d.getName();
                vendor = d.getVendorId();
                product = d.getProductId();
                sources = d.getSources();
                virt = d.isVirtual();
                kb = d.getKeyboardType();
                for (InputDevice.MotionRange mr : d.getMotionRanges()) {
                    if (InputMode.has(mr.getSource(), InputMode.SRC_JOYSTICK)) axes |= InputEvidence.axisBit(mr.getAxis());
                }
                padCaps = count(d.hasKeys(PAD_PROBE));
                remoteCaps = count(d.hasKeys(REMOTE_PROBE));
            }
        } catch (Throwable ignored) { }
        return InputTrack.register(new InputEvidence.Device(key, name, vendor, product, sources, axes, kb, padCaps, remoteCaps, virt));
    }

    private static int count(boolean[] b) {
        int n = 0;
        if (b != null) for (boolean x : b) if (x) n++;
        return n;
    }

    /**
     * A key event (the first press of a key only). Never throws.
     * @return true when the mode changed
     */
    static boolean key(KeyEvent e, long nowMs) { return key(e, nowMs, false); }

    /** @param service true from the overlay service's key filter, false from a window (Deck, the screensaver) */
    static boolean key(KeyEvent e, long nowMs, boolean service) {
        try {
            if (e == null || e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0) return false;
            InputTrack.witness(service);
            InputDevice d = e.getDevice();
            int code = e.getKeyCode();
            InputEvidence.Device dv = profile(d, e.getDeviceId());
            InputEvidence.Result r = InputEvidence.onKey(dv, code);
            return InputTrack.noteEvidence(dv, r, d == null ? e.getDeviceId() : d.getId(), e.getSource(), code, false, nowMs);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean pushed(MotionEvent e, int... axes) {
        for (int a : axes) {
            float v = e.getAxisValue(a);
            if (!Float.isNaN(v) && Math.abs(v) > StickDial.DEAD_IN) return true;
        }
        return false;
    }

    /**
     * A stick, hat or trigger movement. The verdict comes from what moved, not from the caller: a stick or a
     * trigger is a gamepad, a hat is shared with remotes (see InputEvidence). The caller has checked the dead zone.
     */
    static boolean motion(MotionEvent e, int mode, long nowMs) {
        try {
            if (e == null) return false;
            InputDevice d = e.getDevice();
            InputEvidence.Device dv = profile(d, e.getDeviceId());
            boolean stick = pushed(e, MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ, MotionEvent.AXIS_RX, MotionEvent.AXIS_RY);
            boolean trig = pushed(e, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER, MotionEvent.AXIS_GAS, MotionEvent.AXIS_BRAKE);
            boolean hat = Math.abs(e.getAxisValue(MotionEvent.AXIS_HAT_X)) > 0.5f || Math.abs(e.getAxisValue(MotionEvent.AXIS_HAT_Y)) > 0.5f;
            InputEvidence.Result r = InputEvidence.onMotion(dv, stick, trig, hat);
            return InputTrack.noteEvidence(dv, r, d == null ? e.getDeviceId() : d.getId(), e.getSource(), 0, true, nowMs);
        } catch (Throwable t) {
            return false;
        }
    }

    /** A pointer (mouse, touchpad) came into use. */
    static boolean pointer(InputDevice d, long nowMs) {
        try {
            int ds = d == null ? 0 : d.getSources();
            return InputTrack.note(InputMode.POINTER, d == null ? -1 : d.getId(), d == null ? "" : d.getName(), InputDevice.SOURCE_MOUSE, ds,
                    d == null || d.isVirtual(), d == null ? 0 : d.getVendorId(), 0, true, nowMs);
        } catch (Throwable t) {
            return false;
        }
    }

    /** The same verdict for one key event without recording it (the repeats and the up of a press). */
    static boolean padKey(KeyEvent e) {
        try {
            InputDevice d = e.getDevice();
            InputEvidence.Device dv = profile(d, e.getDeviceId());
            return InputEvidence.peekKey(dv, e.getKeyCode()).verdict == InputEvidence.GAMEPAD;
        } catch (Throwable t) {
            return false;
        }
    }
}
