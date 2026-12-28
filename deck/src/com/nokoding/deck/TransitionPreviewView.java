package com.nokoding.deck;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.text.TextPaint;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

/**
 * 2.28 Setup, NOTIFICATIONS, PREVIEW TRANSITION. Plays the wake, the sleep and the Back transition of the note scene on
 * a mock scene (a clock and a card), over the plain test background, which stands in for the system. It uses the same
 * drawing code as the real scene (TransitionDraw) and the same style choice (TRANSITION and TRANSITION OUT), so RANDOM
 * picks a new style each time. Reduce effects is ignored here on purpose, so you can see them. Back exits.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class TransitionPreviewView extends TestScreen {
    private static final long REST_MS = 700;

    private final SharedPreferences prefs;
    private final TransitionRun run = new TransitionRun();
    private final TransitionDraw draw = new TransitionDraw();
    private final TransitionDraw.Content mock = this::drawMock;
    private final TextPaint clockP = TestScreen.tp(Ui.HEAD, 300), cardP = TestScreen.tp(Ui.COND, 30), tagP = TestScreen.tp(Ui.MONO, 20);
    private final Paint panelP = Ui.fill(), edgeP = Ui.stroke(3), bgP = Ui.fill();
    private final Path card = new Path();
    private long endedAt;
    /** 2.31: the WAKE + DELAY chip holds the mock scene black until this time, like the real wake waits for the TV panel. */
    private long delayUntil;
    private String playing = "";

    TransitionPreviewView(Context c, Host host, boolean reduce, SharedPreferences prefs) {
        super(c, host, reduce, true);
        this.prefs = prefs;
        setChips(new String[]{"WAKE", "SLEEP", "BACK OUT", "WAKE + DELAY", "EXIT"}, new float[]{140, 140, 190, 250, 120});
        play(TransitionStyle.WAKE);
    }

    private void play(int kind) { play(kind, 0); }

    /** delayMs: the black wait before a wake transition (WAKE PANEL DELAY), 0 for none. */
    private void play(int kind, long delayMs) {
        int choice = TransitionStyle.choiceFor(kind, prefs.getInt(TransitionStyle.PREF_IN, TransitionStyle.FADE), prefs.getInt(TransitionStyle.PREF_OUT, 0));
        int st = TransitionStyle.PICKER.next(choice, false);
        long ms = TransitionStyle.durationMs(st, kind, false);
        long now = SystemClock.uptimeMillis();
        long seed = TransitionStyle.PICKER.seed();
        delayUntil = now + (kind == TransitionStyle.WAKE ? delayMs : 0);
        if (kind == TransitionStyle.WAKE) run.startIn(now, st, ms, seed, TransitionTiming.holdCeilingMs(delayMs)); else run.startOut(now, st, kind, ms, seed);
        endedAt = 0;
        playing = (kind == TransitionStyle.WAKE ? "WAKE" : (kind == TransitionStyle.SLEEP ? "SLEEP" : "BACK OUT")) + "  " + TransitionStyle.NAMES[st]
                + (delayMs > 0 ? "  AFTER " + (delayMs / 1000) + " S BLACK" : "");
        invalidate();
    }

    @Override void rawKey(KeyEvent e) {}

    @Override void bind(InputDevice d) {}

    @Override void padKey(KeyEvent e, int code, boolean down, boolean first) {}

    @Override void otherKey(int code, boolean down, boolean first) {}

    @Override void motion(MotionEvent e) {}

    @Override void chipClicked(int idx) {
        if (idx == 0) play(TransitionStyle.WAKE);
        else if (idx == 1) play(TransitionStyle.SLEEP);
        else if (idx == 2) play(TransitionStyle.LEAVE);
        else if (idx == 3) play(TransitionStyle.WAKE, TransitionTiming.wakeDelayMs(prefs.getInt(TransitionTiming.PREF_WAKE, TransitionTiming.WAKE_DEFAULT), false));
        else exit(null);
    }

    @Override boolean animating(long now) { return run.active(); }

    private void drawMock(Canvas c) {
        Ui.Theme t = Ui.T;
        bgP.setColor(Ui.mix(t.bg1, t.a, 0.10f));
        c.drawRect(0, 0, 1920, 1080, bgP);
        clockP.setColor(Ui.alpha(t.text, 0.92f));
        c.drawText("12", 110, 470, clockP);
        c.drawText("34", 110, 800, clockP);
        Ui.cut(card, 1040, 465, 1840, 615, 22, 8);
        panelP.setColor(Ui.alpha(t.panel, 0.98f));
        c.drawPath(card, panelP);
        edgeP.setColor(Ui.alpha(t.a, 0.85f));
        c.drawPath(card, edgeP);
        cardP.setColor(t.text);
        c.drawText("TEST NOTE", 1080, 530, cardP);
        tagP.setColor(t.dim);
        c.drawText("THIS IS A MOCK SCENE", 1080, 575, tagP);
    }

    @Override
    void content(Canvas c, long now, float dt) {
        Ui.Theme t = Ui.T;
        // what shows through when the scene leaves for the system
        tagP.setColor(Ui.alpha(t.dim, 0.5f));
        tagP.setTextAlign(Paint.Align.CENTER);
        c.drawText("THIS STANDS IN FOR THE SYSTEM", 960, 560, tagP);
        tagP.setTextAlign(Paint.Align.LEFT);
        if (run.active()) {
            float p = run.progress(now, now >= delayUntil);
            draw.draw(c, 1920, 1080, now, run, p, true, mock);
            if (!run.running()) {
                if (endedAt == 0) endedAt = now;
                else if (now - endedAt >= REST_MS) { run.cancel(); endedAt = 0; }
            }
        } else {
            drawMock(c);
        }
        head.setColor(t.text);
        c.drawText("PREVIEW TRANSITION", 96, 112, head);
        small.setColor(t.dim);
        c.drawText("THE TOP BUTTONS PLAY THE WAKE, THE SLEEP AND THE BACK TRANSITION. THE STYLE COMES FROM THE TRANSITION ROWS. BACK EXITS.", 96, 160, small);
        if (!playing.isEmpty()) {
            mono.setColor(t.a);
            c.drawText(playing, 96, 220, mono);
        }
        if (reduce) {
            small.setColor(t.a);
            c.drawText("REDUCE EFFECTS IS ON. THE TV SKIPS THESE AND CUTS AT ONCE.", 96, 256, small);
        }
    }
}
