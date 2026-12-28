package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * 2.28 Setup, REMOTE MENU KEY, PRESS A KEY. Press the remote key that should open Setup when it is pressed and the control
 * center when it is held. The key is saved as a REMAP style key id (the key code, or the scan code with the device ids when the
 * key has no code), so a key that Android reports as UNKNOWN works too. The arrow keys and OK steer the buttons at the top,
 * Back exits. A pad button, Home, power and volume cannot be used.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class MenuKeyLearnView extends TestScreen {
    interface Save { void saved(long key, String device); }

    private final Save save;
    private long current;
    private String note = "", seen = "";

    MenuKeyLearnView(Context c, Host host, boolean reduce, long current, Save save) {
        super(c, host, reduce, true);
        this.save = save;
        this.current = current;
        setChips(new String[]{"CLEAR", "EXIT"}, new float[]{170, 120});
    }

    @Override boolean wantsAllKeys() { return true; }

    @Override void rawKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0) return;
        if (nav.active()) return;
        int code = e.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return;
        long key = InputWatch.keyId(e);
        InputDevice d = e.getDevice();
        String dev = d == null ? "" : d.getName();
        seen = RemapKey.name(key) + "  //  SCAN " + e.getScanCode() + (dev.isEmpty() ? "" : "  //  " + dev.toUpperCase(java.util.Locale.ROOT));
        String why = RemoteMenuFlow.learnVerdict(key);
        if (why.isEmpty()) {
            current = key;
            note = "SAVED. SHORT PRESS OPENS SETUP, HOLD OPENS THE CONTROL CENTER";
            save.saved(key, dev);
        } else {
            note = why;
        }
        invalidate();
    }

    @Override void bind(InputDevice d) {}

    @Override void padKey(KeyEvent e, int code, boolean down, boolean first) {}

    @Override void otherKey(int code, boolean down, boolean first) {}

    @Override void motion(MotionEvent e) {}

    @Override void chipClicked(int idx) {
        if (idx == 0) {
            current = 0L;
            note = "CLEARED";
            save.saved(0L, "");
            invalidate();
        } else exit(null);
    }

    @Override boolean animating(long now) { return false; }

    @Override
    void content(Canvas c, long now, float dt) {
        Ui.Theme t = Ui.T;
        head.setColor(t.text);
        c.drawText("REMOTE MENU KEY: PRESS A KEY", 96, 112, head);
        small.setColor(t.dim);
        c.drawText("PRESS THE KEY THAT SHOULD OPEN SETUP WHEN PRESSED AND THE CONTROL CENTER WHEN HELD. BACK EXITS.", 96, 160, small);
        c.drawText("NOW", 96, 330, small);
        big.setColor(t.a);
        c.drawText(RemapKey.valid(current) ? RemapKey.name(current) : "NO KEY", 96, 400, big);
        if (!seen.isEmpty()) {
            mono.setColor(t.dim);
            c.drawText("LAST KEY: " + seen, 96, 470, mono);
        }
        if (!note.isEmpty()) {
            mono.setColor(t.text);
            c.drawText(note, 96, 520, mono);
        }
        small.setColor(t.dim);
        c.drawText("THE ARROW KEYS AND OK STEER THE BUTTONS ON THIS SCREEN. A PAD BUTTON, HOME, POWER AND VOLUME CANNOT BE USED.", 96, 900, small);
        c.drawText("IF A REMAP RULE TAKES THE SAME KEY, SETUP → CONTROLS → INPUT LAB SAYS SO.", 96, 940, small);
    }
}
