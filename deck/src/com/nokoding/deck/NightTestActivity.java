package com.nokoding.deck;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * 2.59 NIGHT LIGHT TEST. Deck cannot see what the TV shows (a screenshot does not hold the colour transform), so it
 * switches each method on over a test picture and asks. Leaving the screen for any reason switches it off again. The
 * steps are in NightTest. Plain framework drawing. Not run on a TV.
 */
public final class NightTestActivity extends Activity {
    static final String EXTRA_OFFER = "offer";
    private static final long INTRO_MS = 30_000, RESULT_MS = 15_000, REST_MS = 2_500;

    private final Handler h = new Handler(Looper.getMainLooper());
    private DimHub hub;
    private NightTest test;
    private Picture picture;
    private boolean intro, offered, running, noAdb;
    private int applying = -1, downKey;
    private long pageUntil;
    private String result = "";

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hub = DimHub.get(this);
        if (!hub.started()) hub.start();
        picture = new Picture(this);
        setContentView(picture);
        if (!hub.prefs.getBoolean("reduce", false)) {
            picture.setAlpha(0f);
            picture.animate().alpha(1f).setDuration(250).start();
        }
        offered = getIntent() != null && getIntent().getBooleanExtra(EXTRA_OFFER, false);
        intro = true;   // 2.60: also from Setup, because what to do in the dark has to be read before it is dark
        pageUntil = SystemClock.uptimeMillis() + INTRO_MS;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!intro && !running && result.isEmpty()) begin();
        h.removeCallbacks(tick);
        h.post(tick);
    }

    /** Whatever takes the screen away also takes the colour back. */
    @Override
    protected void onPause() {
        h.removeCallbacks(tick);
        if (running) {
            running = false;
            test.stop();
            hub.testEnd(-1);
        }
        finish();
        super.onPause();
    }

    private void begin() {
        intro = false;
        boolean own = NightHost.boxOwn(this);
        int[] m = own ? new int[0] : NightLadder.candidates(NightHost.adb(this), NightHost.secure(this));
        if (m.length == 0) {
            show(own ? "THE TV'S OWN NIGHT LIGHT IS ON. SWITCH IT OFF IN THE TV SETTINGS, THEN RUN THE TEST."
                    : "NOTHING TO TEST. REAL COLOR NEEDS ADB SETUP OR THE SECURE SETTINGS GRANT. THE OVERLAY STAYS.");
            return;
        }
        running = true;
        noAdb = false;
        hub.testBegin();
        test = new NightTest(m, SystemClock.uptimeMillis());
        applying = -1;
        step();
    }

    /** Follows the test's state: switches the next method on, or ends. */
    private void step() {
        if (!running) return;
        if (test.state() == NightTest.DONE) {
            running = false;
            if (test.stopped) { hub.testEnd(-1); finish(); return; }
            if (test.chosen == 0 && noAdb) {   // not the box's answer, so an earlier result stays
                hub.testEnd(-1);
                show("VISOR COULD NOT REACH ADB. SWITCH WIRELESS DEBUGGING ON AND RUN THE TEST AGAIN.");
                return;
            }
            hub.testEnd(test.chosen, test.boost);
            AdbLabRunner.note("NIGHT LIGHT TEST: " + (test.chosen == 0 ? "NO YES, " + test.shown + " SHOWN" : NightLadder.label(test.chosen) + ", BOOST " + NightColor.BOOSTS[test.boost]));
            show(test.chosen != 0 ? "SAVED: " + NightLadder.label(test.chosen) + (NightLadder.fix(test.chosen) != 0 ? ". IF VIDEOS GO BLACK OR GAMES GET SLOW, SET NIGHT LIGHT METHOD TO OVERLAY."
                            : NightLadder.base(test.chosen) == NightLadder.DISPLAY ? ". THIS TV STOPS AT 2600K." : ".")
                    : (test.shown == 0 ? "THIS TV TOOK NO REAL COLOR METHOD." : "NO REAL COLOR METHOD GOT A YES.")
                    + " THE OVERLAY STAYS. IT IS A TINT OVER THE PICTURE, NOT A TRUE NIGHT SHIFT.");
            return;
        }
        if (test.state() == NightTest.APPLY && applying != test.step()) {
            final int s = test.step();
            if (applying >= 0) hub.testOff();
            applying = s;
            // the normal picture for a moment, so the next line can be read
            h.postDelayed(() -> {
                if (!running || test.state() != NightTest.APPLY || test.step() != s) return;
                hub.testApply(test.method(), 0, res -> {
                    if (!running) return;
                    noAdb |= res == NightHost.NO_ADB;
                    test.applied(s, res == NightHost.OK, SystemClock.uptimeMillis());
                    step();
                });
            }, REST_MS);
        }
        picture.invalidate();
    }

    private void show(String words) {
        result = words;
        pageUntil = SystemClock.uptimeMillis() + RESULT_MS;
        picture.invalidate();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = SystemClock.uptimeMillis();
            if (running) {
                test.tick(now);
                step();
            } else if (now >= pageUntil) {
                finish();
                return;
            }
            picture.invalidate();
            h.postDelayed(this, 250);
        }
    };

    private static boolean ok(int k) { return k == KeyEvent.KEYCODE_DPAD_CENTER || k == KeyEvent.KEYCODE_ENTER || k == KeyEvent.KEYCODE_BUTTON_A; }

    private static boolean upDown(int k) { return k == KeyEvent.KEYCODE_DPAD_UP || k == KeyEvent.KEYCODE_DPAD_DOWN; }

    private static boolean back(int k) { return k == KeyEvent.KEYCODE_BACK || k == KeyEvent.KEYCODE_BUTTON_B; }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (!ok(k) && !back(k) && !upDown(k) && k != KeyEvent.KEYCODE_DPAD_RIGHT) return super.dispatchKeyEvent(e);
        if (e.getAction() == KeyEvent.ACTION_DOWN) {
            if (e.getRepeatCount() == 0) downKey = k;
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_UP || k != downKey) return true;   // the press that opened the screen does not count
        downKey = 0;
        if (running) {
            if (back(k)) test.stop();
            else if (ok(k)) test.yes();
            else if (upDown(k)) {
                if (test.brighter(k == KeyEvent.KEYCODE_DPAD_UP ? 1 : -1, SystemClock.uptimeMillis())) hub.testApply(test.method(), test.boost, res -> { });
            }
            else test.skip(SystemClock.uptimeMillis());
            step();
        } else if (intro && ok(k)) {
            begin();
        } else if (back(k) || ok(k)) {
            finish();
        }
        return true;
    }

    /** Black, greys, white, skin tones and colour bars, with the question under them. */
    private final class Picture extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] skin = {0xFFF1C7A8, 0xFFDEAA85, 0xFFB57A57, 0xFF7F4F34, 0xFF4C2E1F};
        private final int[] bars = {0xFFFFFFFF, 0xFFFFFF00, 0xFF00FFFF, 0xFF00FF00, 0xFFFF00FF, 0xFFFF0000, 0xFF0000FF};

        Picture(Context c) { super(c); }

        private void box(Canvas c, float l, float t, float r, float b, int color) {
            p.setColor(color);
            c.drawRect(l, t, r, b, p);
        }

        private void row(Canvas c, int[] colors, float t, float b) {
            float w = getWidth() * 0.8f / colors.length, x = getWidth() * 0.1f;
            for (int i = 0; i < colors.length; i++) box(c, x + i * w, t, x + (i + 1) * w, b, colors[i]);
        }

        private void line(Canvas c, String s, float y, float size, int color) {
            p.setColor(color);
            p.setTextSize(size);
            float max = getWidth() * 0.9f, w = p.measureText(s);
            if (w > max) p.setTextSize(size * max / w);
            p.setTextAlign(Paint.Align.CENTER);
            c.drawText(s, getWidth() / 2f, y, p);
        }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), ht = getHeight(), big = ht * 0.045f;
            c.drawColor(0xFF000000);
            if (running) {
                box(c, w * 0.55f, ht * 0.08f, w * 0.9f, ht * 0.3f, 0xFFFFFFFF);
                for (int i = 0; i < 11; i++) {
                    int v = i * 255 / 10;
                    box(c, w * (0.1f + 0.8f * i / 11), ht * 0.34f, w * (0.1f + 0.8f * (i + 1) / 11), ht * 0.45f, 0xFF000000 | v * 0x010101);
                }
                row(c, skin, ht * 0.48f, ht * 0.6f);
                row(c, bars, ht * 0.62f, ht * 0.72f);
                boolean matrix = NightLadder.base(test.method()) == NightLadder.MATRIX;
                boolean ask = test.state() == NightTest.ASK;
                line(c, ask ? "IS WHITE WARM AND BLACK STILL BLACK?" : "NEXT ONE COMING. IF IT IS DARK, PRESS UP OR WAIT", ht * 0.81f, big, 0xFFFFFFFF);
                line(c, "OK YES.  RIGHT NEXT.  BACK STOPS" + (matrix ? ".  UP BRIGHTER.  DOWN DARKER" : ""), ht * 0.88f, big, 0xFFFFFFFF);
                line(c, NightLadder.label(test.method()) + (ask ? "  " + test.secondsLeft(SystemClock.uptimeMillis()) : ""), ht * 0.95f, big * 0.7f, 0xFFB0B0B0);
            } else if (intro) {
                line(c, offered ? "NIGHT LIGHT IS ON" : "NIGHT LIGHT TEST", ht * 0.36f, big * 1.3f, 0xFFFFFFFF);
                line(c, "A SHORT TEST CAN FIND TRUE WARM COLORS FOR THIS TV.", ht * 0.47f, big, 0xFFD0D0D0);
                line(c, "THE PICTURE MAY GO VERY DARK. PRESS UP TO BRIGHTEN IT, OR WAIT 15 SECONDS AND IT COMES BACK.", ht * 0.56f, big, 0xFFD0D0D0);
                line(c, offered ? "OK STARTS IT.  BACK LATER, IN SETUP" : "OK STARTS IT.  BACK CLOSES", ht * 0.67f, big, 0xFFFFFFFF);
            } else {
                int cut = result.indexOf(". ");
                line(c, cut < 0 ? result : result.substring(0, cut + 1), ht * 0.45f, big, 0xFFFFFFFF);
                if (cut >= 0) line(c, result.substring(cut + 2), ht * 0.54f, big, 0xFFD0D0D0);
                line(c, "OK OR BACK CLOSES", ht * 0.68f, big * 0.8f, 0xFFB0B0B0);
            }
        }
    }
}
