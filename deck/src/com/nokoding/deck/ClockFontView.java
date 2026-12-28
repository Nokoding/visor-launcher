package com.nokoding.deck;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.util.TimeZone;

/**
 * 2.23.1 Setup, NOTIFICATIONS, NOTE CLOCK FONT. A preview of the filled clock with the chosen font, drawn by the same
 * code as the NOTE SCENE (NoteClock). Left and Right (or L1 and R1) change the font and save it at once. Back exits.
 * The preview is drawn into one small bitmap that is rebuilt only when the font or the minute changes.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class ClockFontView extends TestScreen {
    private static final int PW = 620, PH = 700;   // design px, the same proportions as the scene's left half
    private final android.content.SharedPreferences prefs;
    private final NoteClock clock = new NoteClock();
    private Bitmap bmp;
    private Canvas bc;
    private int bmpKey = -1;
    private int font;

    ClockFontView(Context c, Host host, boolean reduce) {
        super(c, host, reduce, true);
        prefs = c.getSharedPreferences("deck", Context.MODE_PRIVATE);
        font = ClockFont.clamp(prefs.getInt(ClockFont.PREF, ClockFont.DEFAULT));
        setChips(new String[]{"NEXT FONT", "EXIT"}, new float[]{190, 120});
    }

    private void cycle(int step) {
        font = ClockFont.next(font, step);
        prefs.edit().putInt(ClockFont.PREF, font).apply();
        invalidate();
    }

    @Override void rawKey(KeyEvent e) {}

    @Override void bind(InputDevice d) {}

    @Override
    void padKey(KeyEvent e, int code, boolean down, boolean first) {
        if (!first) return;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_BUTTON_L1) cycle(-1);
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT || code == KeyEvent.KEYCODE_BUTTON_R1) cycle(1);
    }

    @Override
    void otherKey(int code, boolean down, boolean first) {
        if (!first) return;
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) cycle(-1);
        else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) cycle(1);
    }

    @Override void motion(MotionEvent e) {}

    @Override void chipClicked(int idx) { if (idx == 0) cycle(1); else exit(null); }

    @Override boolean animating(long now) { return false; }

    @Override
    void content(Canvas c, long now, float dt) {
        Ui.Theme t = Ui.T;
        head.setColor(t.text);
        c.drawText("NOTE CLOCK FONT", 96, 112, head);
        small.setColor(t.dim);
        c.drawText("LEFT AND RIGHT CHANGE THE FONT. IT IS SAVED AT ONCE. BACK EXITS.", 96, 160, small);
        big.setColor(t.a);
        c.drawText(ClockFont.NAMES[font], 96, 300, big);
        mono.setColor(t.text);
        c.drawText((font + 1) + " OF " + ClockFont.NAMES.length, 96, 350, mono);
        clock.load(getContext().getAssets(), font);
        if (!clock.status.equals(ClockFont.NAMES[font])) {
            small.setColor(t.a);
            c.drawText("THE FONT FILE DID NOT LOAD, SO THE SYSTEM FONT SHOWS.", 96, 400, small);
        }
        long wall = System.currentTimeMillis();
        long off = TimeZone.getDefault().getOffset(wall);
        int hour = ClockFmt.hour(wall, off), minute = ClockFmt.minute(wall, off);
        boolean is24 = prefs.getBoolean("clock24", false);
        int key = ((hour * 60 + minute) * 2 + (is24 ? 1 : 0)) * 8 + font;
        try {
            if (bmp == null) { bmp = Bitmap.createBitmap(PW, PH, Bitmap.Config.ARGB_8888); bc = new Canvas(bmp); }
            if (key != bmpKey) {
                bmpKey = key;
                bmp.eraseColor(0);
                clock.render(bc, PW, PH, 1f, hour, minute, is24, t.text, t.a, 10f);
            }
            float x = 1920 - 96 - PW, y = 220;
            fill.setColor(t.bg1);
            c.drawRect(x - 18, y - 18, x + PW + 18, y + PH + 18, fill);
            c.drawBitmap(bmp, x, y, null);
            line.setColor(t.a);
            line.setStrokeWidth(3);
            c.drawRect(x - 18, y - 18, x + PW + 18, y + PH + 18, line);
            line.setStrokeWidth(2);
        } catch (Throwable ignored) { bmp = null; }
        small.setColor(t.dim);
        c.drawText("HOURS OVER MINUTES, STRETCHED TO FILL THE LEFT HALF OF THE NOTE SCENE. THE FONTS ARE OPEN FONT LICENSE, SEE THE README.", 96, 940, small);
    }

    @Override
    protected void onDetachedFromWindow() {
        Bitmap b = bmp;
        bmp = null;
        if (b != null) b.recycle();
        super.onDetachedFromWindow();
    }
}
