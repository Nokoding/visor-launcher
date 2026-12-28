package com.nokoding.deck;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

/**
 * 2.46: the main process's side of the AirPlay code. The receiver (in ":cast") says what the code is through
 * CastBridge; this decides where it shows: the full screen on Deck's home when that is in front, else the card
 * over the app when the PS menu service is on, else nowhere until Deck comes to the front. It tells the receiver
 * what happened so the AirPlay log can say so. The digits are never logged, kept in the notification list,
 * or sent anywhere. All on the main thread.
 */
final class CodeBoard {
    /** A place that can show the code: Deck's home, or the overlay window of the PS menu service. */
    interface Spot {
        /** @return false when it could not be put up */
        boolean show(String digits, String who);

        void hide();

        void armed(boolean on);

        void finishAnimation();
    }

    static final String SHOWN_HOME = "home", SHOWN_CARD = "card", NO_SERVICE = "off", NO_WINDOW = "window", DISMISSED = "dismissed";

    private static final AirCode code = new AirCode();
    private static final CodeKeys keys = new CodeKeys();
    private static final Handler h = new Handler(Looper.getMainLooper());
    private static Spot home, card, up;
    /** The application context only, so nothing is held that could leak. */
    @android.annotation.SuppressLint("StaticFieldLeak")
    private static Context app;
    private static String said = "";

    private static final Runnable expire = () -> {
        if (code.expire(SystemClock.uptimeMillis())) update();
        else if (code.pending(SystemClock.uptimeMillis())) schedule();
    };
    private static final Runnable disarm = () -> {
        if (up != null) up.armed(false);
        stick(false);
    };

    private CodeBoard() {
    }

    /** True while the code is on the screen, in either look. */
    static boolean showing() {
        return up != null;
    }

    /** The room notification toasts must leave in the card's corner, in design units. */
    static float cardRoom() {
        return up != null && up == card ? CodeView.CARD_H + CodeView.ARROW_ROOM + NoteScene.CARD_GAP : 0;
    }

    static void received(Context c, String digits, String who, int serial, long leftMs) {
        app = c.getApplicationContext();
        boolean fresh = serial != code.serial() || !code.pending(SystemClock.uptimeMillis());
        if (!code.copy(digits, who, serial, leftMs, SystemClock.uptimeMillis())) return;
        if (fresh) {
            said = "";
            keys.reset();
            NoteHub nh = NoteHub.get(app);
            nh.collapse();
            nh.wakeForCode(leftMs);
        }
        schedule();
        update();
    }

    /** The receiver says the code is over: accepted, timed out or withdrawn. */
    static void ended(int serial) {
        if (code.end(serial)) update();
    }

    static void home(Context c, Spot spot) {
        app = c.getApplicationContext();
        home = spot;
        update();
    }

    static void homeGone(Spot spot) {
        if (home != spot) return;
        home = null;
        if (up == spot) {
            quiet();
            up = null;
            spot.hide();
        }
        update();
    }

    static void overlay(Context c, Spot spot) {
        app = c.getApplicationContext();
        card = spot;
        update();
    }

    static void overlayGone(Spot spot) {
        if (card != spot) return;
        card = null;
        if (up == spot) {
            quiet();
            up = null;
            spot.hide();
        }
        update();
    }

    private static void schedule() {
        h.removeCallbacks(expire);
        long left = code.leftMs(SystemClock.uptimeMillis());
        if (left > 0) h.postDelayed(expire, left + 20);
    }

    /** Puts away the preview and the gamepad listening. */
    private static void quiet() {
        h.removeCallbacks(disarm);
        stick(false);
        keys.reset();
    }

    private static void update() {
        boolean pending = code.pending(SystemClock.uptimeMillis());
        Spot want = !pending ? null : (home != null ? home : card);
        boolean changed = want != up;
        if (changed && up != null) {
            quiet();
            Spot old = up;
            up = null;
            old.hide();
        }
        if (want != null) {
            if (want.show(code.digits(), code.who())) {
                up = want;
                say(want == home ? SHOWN_HOME : SHOWN_CARD);
            } else {
                up = null;
                say(NO_WINDOW);
            }
        } else if (pending) {
            say(NO_SERVICE);
        }
        if (changed && app != null) {
            NoteHub nh = NoteHub.peek();
            if (nh != null) nh.changed();   // toasts move out of the card's way, or back
            if (!pending && nh != null) nh.releaseForCode();
        }
    }

    /** Each thing is said once for one code. */
    private static void say(String what) {
        if (app == null || said.contains("|" + what)) return;
        said += "|" + what;
        tell(app, what, code.serial());
    }

    private static void tell(Context c, String what, int serial) {
        try {
            c.startService(new Intent().setClassName(c, AirControl.SERVICE)
                    .putExtra(AirControl.X_EVENT, what).putExtra(AirControl.X_SERIAL, serial));
        } catch (Throwable t) {
            android.util.Log.w("DeckCast", "could not tell the receiver: " + t.getClass().getSimpleName());
        }
    }

    private static void dismiss() {
        int serial = code.serial();
        if (!code.end()) return;
        if (app != null) tell(app, DISMISSED, serial);
        update();
    }

    private static int kind(int key, boolean pad) {
        switch (key) {
            case KeyEvent.KEYCODE_DPAD_DOWN: return CodeKeys.DOWN;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_BUTTON_B:
            case KeyEvent.KEYCODE_ESCAPE: return CodeKeys.BACK;
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_BUTTON_A: return CodeKeys.OK;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT: return CodeKeys.ARROW;
            case KeyEvent.KEYCODE_BUTTON_MODE: return pad ? CodeKeys.PS : CodeKeys.OTHER;
            default: return CodeKeys.OTHER;
        }
    }

    /**
     * @param atHome true when Deck's home asks, false for the service's key filter
     * @return true when the code took the key
     */
    static boolean key(KeyEvent e, boolean atHome) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN, first = e.getRepeatCount() == 0;
        boolean mine = up != null && up == (atHome ? home : card);
        // the release of a press that dismissed the code is still taken
        if (!mine && !(up == null && keys.holds(e.getKeyCode()))) return false;
        if (down && first && mine) up.finishAnimation();
        boolean pad = InputWatch.padKey(e);
        int out = keys.on(e.getKeyCode(), kind(e.getKeyCode(), pad), down, first, up != null && up == home, SystemClock.uptimeMillis());
        act(out, pad);
        return out != CodeKeys.PASS;
    }

    /** A gamepad's hat or left stick pushed down. */
    static void stickDown() {
        if (up != null) act(up == home ? CodeKeys.DISMISS : keys.press(SystemClock.uptimeMillis()), true);
    }

    private static void act(int out, boolean pad) {
        if (out == CodeKeys.ARM) {
            if (up != null) up.armed(true);
            h.removeCallbacks(disarm);
            h.postDelayed(disarm, CodeKeys.ARM_MS);
            if (pad) stick(true);
        } else if (out == CodeKeys.DISMISS) {
            h.removeCallbacks(disarm);
            stick(false);
            dismiss();
        } else if (up != null && up == card && !keys.armed(SystemClock.uptimeMillis())) {
            h.removeCallbacks(disarm);
            disarm.run();
        }
    }

    /** A DualSense D-pad is an axis, so while DISMISS is previewed the service listens to the pad. */
    private static void stick(boolean on) {
        PsService ps = PsService.live;
        if (ps != null) ps.noteCodeStick(on);
    }
}
