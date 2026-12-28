package com.nokoding.deck;

import android.content.Context;
import android.graphics.Canvas;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * 2.23 Setup, NOTIFICATIONS, EXPAND KEY. Press the remote key that should open a collapsed pop up. The key is
 * saved when NoteGate says it may be used (not Back, Home, power, volume or a pad button). The arrow keys and OK
 * steer the buttons at the top of a test screen, so USE PS MENU KEY (the 2.28 default) and USE OK are buttons. Back exits.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class KeyPickView extends TestScreen {
    interface Save { void saved(int code); }

    private final Save save;
    private String note = "";
    private int current;
    /** 2.38: the same screen picks REPLY KEY. 0 is the default (mic or search). */
    private final boolean reply;

    KeyPickView(Context c, Host host, boolean reduce, int current, Save save) { this(c, host, reduce, current, false, save); }

    KeyPickView(Context c, Host host, boolean reduce, int current, boolean reply, Save save) {
        super(c, host, reduce, true);
        this.reply = reply;
        this.save = save;
        this.current = current;
        if (reply) setChips(new String[]{"USE HOLD OK", "EXIT"}, new float[]{340, 120});
        else setChips(new String[]{"USE PS MENU KEY", "USE OK", "EXIT"}, new float[]{300, 150, 120});
    }

    @Override boolean wantsAllKeys() { return true; }

    @Override void rawKey(KeyEvent e) {
        if (e.getAction() != KeyEvent.ACTION_DOWN || e.getRepeatCount() != 0) return;
        if (nav.active()) return;
        int code = e.getKeyCode();
        if (RemapKey.clsOfCode(code) == RemapKey.NAV) return;   // these steer the top buttons here
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) return;
        if (reply ? VoiceReply.validReplyKey(code) : NoteGate.validExpandKey(code)) {
            current = code;
            note = "SAVED";
            save.saved(code);
        } else {
            note = "THAT KEY CANNOT BE USED";
        }
        invalidate();
    }

    @Override void bind(InputDevice d) {}

    @Override void padKey(KeyEvent e, int code, boolean down, boolean first) {}

    @Override void otherKey(int code, boolean down, boolean first) {}

    @Override void motion(MotionEvent e) {}

    @Override void chipClicked(int idx) {
        if (reply) {
            if (idx == 0) {
                current = 0;
                note = "SAVED: HOLD OK";
                save.saved(0);
                invalidate();
            } else exit(null);
        } else if (idx == 0) {
            current = ExpandKey.PS_MENU;
            note = "SAVED: THE KEY THAT OPENS THE CONTROL CENTER";
            save.saved(current);
            invalidate();
        } else if (idx == 1) {
            current = NoteGate.DEFAULT_EXPAND_KEY;
            note = "SAVED: OK";
            save.saved(current);
            invalidate();
        } else exit(null);
    }

    @Override boolean animating(long now) { return false; }

    @Override
    void content(Canvas c, long now, float dt) {
        Ui.Theme t = Ui.T;
        head.setColor(t.text);
        if (reply) {
            c.drawText("REPLY KEY", 96, 112, head);
            small.setColor(t.dim);
            c.drawText("PRESS THE KEY YOU WANT TO HOLD WHILE YOU SPEAK. IF NOTHING SHOWS, ANDROID KEEPS THAT KEY. BACK EXITS.", 96, 160, small);
            c.drawText("NOW", 96, 330, small);
            big.setColor(t.a);
            c.drawText(current > 0 ? ExpandKey.keyName(current) : "HOLD OK", 96, 400, big);
            if (!note.isEmpty()) {
                mono.setColor(t.text);
                c.drawText(note, 96, 480, mono);
            }
            return;
        }
        c.drawText("EXPAND KEY", 96, 112, head);
        small.setColor(t.dim);
        c.drawText("PRESS A REMOTE KEY TO USE IT, OR PICK PS MENU KEY OR OK WITH THE TOP BUTTONS. BACK EXITS.", 96, 160, small);
        small.setColor(t.dim);
        c.drawText("NOW", 96, 330, small);
        big.setColor(t.a);
        c.drawText(ExpandKey.prefText(current), 96, 400, big);
        if (!note.isEmpty()) {
            mono.setColor(t.text);
            c.drawText(note, 96, 480, mono);
        }
        small.setColor(t.dim);
        c.drawText("A PAD BUTTON, BACK, HOME, POWER AND VOLUME CANNOT BE USED. THE ARROW KEYS STEER THE BUTTONS ON THIS SCREEN.", 96, 900, small);
        c.drawText("PS MENU KEY IS THE DEFAULT: THE KEY THAT OPENS THE CONTROL CENTER. ON A GAMEPAD IT IS ALWAYS THE PS BUTTON.", 96, 940, small);
    }
}
