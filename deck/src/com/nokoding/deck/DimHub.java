package com.nokoding.deck;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.Calendar;
import java.util.Locale;

/**
 * 2.31 software dim, the part that owns the state. One per process, used on the main thread by the overlay service,
 * Deck's window, the control center, the remap actions and the notification listener.
 *
 * State: the manual level (saved), the idle dim on top of it, the night light, and the method. Every change becomes a
 * target. Two ValueAnimators (one for the level, one for the night light's overlay layer) walk to it with the eased curve
 * of DimFade, and each frame sets one colour on the surface (DimMath.overlayColor), with no allocation. The surface is
 * the overlay service's window, or, when that service is off, a layer inside Deck's own window.
 *
 * 2.59 night light: NightPlan says how warm, NightLadder says which way, NightHost switches the real colour. With COLOR
 * MATRIX or NIGHT DISPLAY the overlay holds no tint.
 *
 * The idle dim lives in DimIdle (pure). This class gives it the clock, the busy rules and a timer that only runs when
 * there is something to watch.
 *
 * Safety: the level is never held under the floor (DimConfig.load applies DimMath.safeStart), the screen waking drops
 * any idle dim at once and puts the layer back to the saved level, and RESET DIM puts everything to normal.
 */
final class DimHub {
    /** Where the colour goes. Implemented by the service window (DimOverlay) and by Deck's own window (DimInDeck). */
    interface Surface extends DimRoute.Sink {
        /** The layer must be the top one again (a menu or card window was added above it). */
        void raise();
        void hud(String label, String value, float frac);
    }

    /** Holds the application context only, so it cannot leak an activity. */
    @android.annotation.SuppressLint("StaticFieldLeak")
    private static DimHub inst;

    static synchronized DimHub get(Context c) {
        if (inst == null) inst = new DimHub(c.getApplicationContext());
        return inst;
    }

    static synchronized DimHub peek() { return inst; }

    final Context app;
    final SharedPreferences prefs;
    private final Handler h = new Handler(Looper.getMainLooper());
    DimConfig cfg = new DimConfig();
    private final DimIdle idle = new DimIdle();
    private final DimStick stick = new DimStick();
    final DimDedupe keyDup = new DimDedupe(), motionDup = new DimDedupe();

    /** Grows with every brightness gesture. Deck's R1 reads it to tell a tap from a hold. */
    volatile long gestureSerial;
    /** A game profile KEEP or REVERT prompt shows. */
    volatile boolean keepUp;
    /** Called after the settings changed, so the service can ask for the stick again. */
    Runnable configListener, deckListener;
    /** 2.59: set by Deck's home while it is in front: offers NIGHT LIGHT TEST the first time night light goes on. */
    Runnable offerListener;

    private final DimRoute<Surface> route = new DimRoute<>();
    private float vis = 100f, visFrom = 100f, visTo = 100f;
    private boolean extraOk, testing, screenOn = true, idleSched, lastBusy, started;
    /** What the last method try said, for the setup rows. */
    String extraStatus = "NOT TRIED";
    // 2.59 night light. The overlay layer as alpha and premultiplied colour: now, where it fades from and to
    private final float[] tint = new float[4], tintFrom = new float[4], tintTo = new float[4];
    private int tintArgb;
    private NightPlan.Target target = new NightPlan.Target();
    private int way = NightLadder.OVERLAY;
    /** The matrix last sent (null: not known), and the Night Display temperature last asked for (0: none). */
    private float[] sent;
    private int sentKelvin;
    private boolean noAdb, matrixRefused, resetRefused, displayRefused, held, dimTestNight;
    private Runnable pendingMatrix, pendingDisplay;
    private int lastExtraWritten = -1;
    /** 2.48: what the last look at another app cost, or why it failed, for DIM STATUS. */
    String lookStatus = "NONE YET";
    private long extraAt;

    private final ValueAnimator visAnim = ValueAnimator.ofFloat(0f, 1f);
    private final ValueAnimator nightAnim = ValueAnimator.ofFloat(0f, 1f);

    private DimHub(Context c) {
        app = c;
        prefs = c.getSharedPreferences("deck", Context.MODE_PRIVATE);
        visAnim.setInterpolator(t -> DimFade.ease(t));
        nightAnim.setInterpolator(t -> DimFade.ease(t));
        visAnim.addUpdateListener(a -> {
            float f = a.getAnimatedFraction();
            vis = visFrom + (visTo - visFrom) * f;
            frame(f >= 1f);
        });
        nightAnim.addUpdateListener(a -> {
            float f = a.getAnimatedFraction();
            for (int i = 0; i < 4; i++) tint[i] = tintFrom[i] + (tintTo[i] - tintFrom[i]) * f;
            tintArgb = NightColor.argb(tint);
            frame(false);
        });
        try {
            PowerManager pm = (PowerManager) c.getSystemService(Context.POWER_SERVICE);
            screenOn = pm == null || pm.isInteractive();
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ settings

    private DimConfig read() {
        return DimConfig.load(new DimConfig.Src() {
            @Override public int getInt(String k, int d) { try { return prefs.getInt(k, d); } catch (Throwable t) { return d; } }
            @Override public boolean getBoolean(String k, boolean d) { try { return prefs.getBoolean(k, d); } catch (Throwable t) { return d; } }
        });
    }

    private boolean reduce() { try { return prefs.getBoolean("reduce", false); } catch (Throwable t) { return false; } }

    /** Loads the settings at the start of the process or the service. Applies the safety rule and snaps to the saved state. */
    void start() {
        try {
            cfg = read();
            started = true;
            idle.config(cfg.idleTime, SystemClock.uptimeMillis());
            stick.config(cfg.stickMode, cfg.invert);
            applyMethods();
            cancelAnims();
            vis = visTo = DimMath.effective(cfg.level, cfg.floor, idle.dimmed(), cfg.idleLevel);   // 2.47: a service that rebinds keeps an idle dim
            sent = null;
            sentKelvin = 0;
            noAdb = false;
            evalSchedule();
            applyNight(false, true);
            pushAll();
            scheduleIdle(SystemClock.uptimeMillis());
        } catch (Throwable ignored) {}
    }

    /** The settings changed in Setup. Reads them again and walks to the new target. */
    void reload() {
        try {
            DimConfig old = cfg;
            cfg = read();
            started = true;
            idle.config(cfg.idleTime, SystemClock.uptimeMillis());
            if (idle.dimmed() && !idle.enabled()) { /* the tick brings it back */ }
            stick.config(cfg.stickMode, cfg.invert);
            if (old.method != cfg.method) applyMethods();
            if (old.nightWay != cfg.nightWay || old.nightTested != cfg.nightTested) forgetFailures();
            goVis(DimMath.effective(cfg.level, cfg.floor, idle.dimmed(), cfg.idleLevel), DimFade.MANUAL);
            evalSchedule();
            applyNight(true, false);
            scheduleIdle(SystemClock.uptimeMillis());
            Runnable l = configListener, d = deckListener;
            if (l != null) l.run();
            if (d != null) d.run();
        } catch (Throwable ignored) {}
    }

    /** Tries the optional methods the settings ask for, or lets them go. */
    private void applyMethods() {
        boolean ownedExtra = prefs.getBoolean(DimConfig.K_EXTRA_OWNED, false);
        if (cfg.method == DimConfig.METHOD_EXTRA) {
            extraOk = DimExtra.probeExtra(app);
            extraStatus = extraOk ? "WRITABLE AND READ BACK (UNVERIFIED ON SCREEN)" : "FAILED, USING THE OVERLAY";
        } else {
            extraOk = false;
            extraStatus = "NOT USED";
            if (ownedExtra) { DimExtra.setExtra(app, 0); prefs.edit().putBoolean(DimConfig.K_EXTRA_OWNED, false).apply(); lastExtraWritten = -1; }
        }
    }

    // ------------------------------------------------------------------ surfaces

    void attachService(Surface s) { route.attachService(s, currentColor()); }

    void detachService(Surface s) { route.detachService(s, currentColor()); }

    void attachDeck(Surface s) { route.attachDeck(s, currentColor()); }

    void detachDeck(Surface s) { route.detachDeck(s); }

    void forgetDeck(Surface s) { route.forgetDeck(s); }

    /** True when the layer can be drawn: the overlay service is on, or Deck's own window is in front. */
    boolean started() { return started; }

    boolean canDraw() { return surface() != null; }

    boolean overlayService() { return route.service() != null; }

    private Surface surface() { return route.surface(); }

    void raise() { Surface s = route.service(); if (s != null) { try { s.raise(); } catch (Throwable ignored) {} } }

    private void pushAll() {
        try { route.show(currentColor()); } catch (Throwable ignored) {}
    }

    private int currentColor() {
        float v = cfg.method == DimConfig.METHOD_EXTRA && extraOk ? 100f : vis;
        return DimMath.overlayColor(v, tintArgb);
    }

    private void frame(boolean last) {
        try { route.color(currentColor()); } catch (Throwable ignored) {}
        if (cfg.method == DimConfig.METHOD_EXTRA && extraOk) extraWrite(last);
    }

    /** Extra Dim goes through a settings write, so it is throttled to about 15 a second and always writes the last value. */
    private void extraWrite(boolean force) {
        long now = SystemClock.uptimeMillis();
        int st = DimMath.extraStrength(vis);
        if (st == lastExtraWritten) return;
        if (!force && now - extraAt < 66) return;
        extraAt = now;
        boolean ok = DimExtra.setExtra(app, st);
        lastExtraWritten = st;
        // Android's colour service writes its own matrix after this, over the night light's: put it back
        if (force && way == NightLadder.MATRIX && target.level > 0f) { h.removeCallbacks(again); h.postDelayed(again, 700); }
        if (st > 0) prefs.edit().putBoolean(DimConfig.K_EXTRA_OWNED, true).apply();
        if (!ok) {
            extraOk = false;
            extraStatus = "A WRITE FAILED, USING THE OVERLAY";
            lastExtraWritten = -1;
            pushAll();
        }
    }

    // ------------------------------------------------------------------ night light (2.59)

    private final Runnable again = () -> { try { applyNight(false, true); } catch (Throwable ignored) {} };
    /** Looks for ADB first and changes the screen only when it is back, so the overlay does not blink at every try. */
    private final Runnable adbRetry = new Runnable() {
        @Override public void run() {
            NightHost.post(() -> {
                final boolean up = AdbAutoConnect.ensure(app);
                h.post(() -> {
                    try {
                        if (!noAdb) return;
                        if (up) { noAdb = false; applyNight(false, true); }
                        else { h.removeCallbacks(adbRetry); h.postDelayed(adbRetry, AdbReconnect.COOLDOWN_MS + 1000); }
                    } catch (Throwable ignored) {}
                });
            });
        }
    };

    private void forgetFailures() {
        noAdb = matrixRefused = resetRefused = displayRefused = false;
        h.removeCallbacks(adbRetry);
    }

    private static double minuteNow(Calendar c) {
        return DimSchedule.minuteOfDay(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)) + c.get(Calendar.SECOND) / 60.0;
    }

    private int rampMin() { return reduce() ? 0 : NightPlan.RAMP_MIN; }

    private NightPlan.Target targetNow() {
        return NightPlan.target(cfg.night || dimTestNight, cfg.byHand || dimTestNight, cfg.schedule, minuteNow(Calendar.getInstance()),
                cfg.startMin, cfg.endMin, rampMin(), cfg.warmK, cfg.bed, cfg.bedK);
    }

    /**
     * Brings the screen to what the night light should be now.
     * @param fade  a change by hand: 2 seconds (never with Reduce effects)
     * @param force send again even when nothing changed (start, wake)
     */
    private void applyNight(boolean fade, boolean force) {
        if (held) return;
        fade = fade && !reduce();
        target = targetNow();
        boolean on = target.level > 0f;
        boolean matrixOk = !matrixRefused && !noAdb && NightHost.adb(app);
        way = NightLadder.pick(cfg.nightWay, cfg.nightTested, matrixOk, displayOk(), NightHost.boxOwn(app));
        final int fix = on && way != NightLadder.OVERLAY ? NightLadder.fix(cfg.nightTested) : NightLadder.FIX_NONE;
        boolean owned = NightHost.matrixOwned(app);
        float[] layer = new float[4];
        // a matrix that cannot be reached is still on the screen: no overlay on top of it
        if (on && way == NightLadder.OVERLAY && !(owned && noAdb)) NightColor.tint(target.mult, layer);
        goTint(layer, fade);
        if (way == NightLadder.MATRIX && on) sendMatrix(target.mult.clone(), fix, fade, force);
        else if ((owned || (sent != null && !NightColor.none(sent))) && !noAdb && !resetRefused) sendMatrix(new float[]{1f, 1f, 1f}, fix, fade, force);
        if (way == NightLadder.DISPLAY && on) sendDisplay(true, NightLadder.displayKelvin(target.kelvin, target.level), fix, fade, force);
        else if (sentKelvin > 0 || NightHost.displayOwned(app)) sendDisplay(false, 0, fix, false, force);
        // after the colours are back, in the worker's order
        if (fix == NightLadder.FIX_NONE && !noAdb) NightHost.post(() -> NightHost.gpu(app, NightLadder.FIX_NONE));
    }

    /** NIGHT DISPLAY with a GPU switch needs adb too. */
    private boolean displayOk() {
        return !displayRefused && NightHost.secure(app) && (NightLadder.fix(cfg.nightTested) == NightLadder.FIX_NONE || (!noAdb && NightHost.adb(app)));
    }

    private void sendMatrix(final float[] to, final int fix, boolean fade, boolean force) {
        if (!force && sent != null && Math.abs(sent[1] - to[1]) < 0.0001f && Math.abs(sent[2] - to[2]) < 0.0001f) return;
        final boolean reset = NightColor.none(to);
        if (sent == null && reset) fade = false;   // what is on the screen is not known: no fade, so no flash
        final float[] from = sent != null ? sent : new float[]{1f, 1f, 1f};
        sent = to;
        final int calls = fade ? NightColor.MAX_STEPS - 4 : 1;
        final float boost = NightColor.BOOSTS[cfg.nightBoost];
        final String cmd = fade ? NightColor.fade(from, to, calls, boost) : (reset ? NightColor.RESET : NightColor.matrix(to[0], to[1], to[2], boost));
        NightHost.drop(pendingMatrix);   // only the newest matters
        pendingMatrix = () -> {
            // without its GPU switch the picture would be the dark one, so then no colour is sent
            final int gpu = reset ? NightHost.OK : NightHost.gpu(app, fix);
            final int res = gpu != NightHost.OK ? gpu : NightHost.matrix(app, cmd, calls, reset);
            NightHost.answer(r -> matrixAnswer(r, reset), res);
        };
        NightHost.post(pendingMatrix);
    }

    private void matrixAnswer(int res, boolean reset) {
        if (res == NightHost.OK) { noAdb = false; return; }
        sent = null;
        if (res == NightHost.NO_ADB) {
            waitForAdb();
        } else if (reset) {
            resetRefused = true;
        } else {
            matrixRefused = true;
        }
        applyNight(true, false);
        tellOwner();
    }

    private void waitForAdb() {
        noAdb = true;
        h.removeCallbacks(adbRetry);
        h.postDelayed(adbRetry, AdbReconnect.COOLDOWN_MS + 1000);
    }

    private void sendDisplay(final boolean on, final int kelvin, final int fix, final boolean fade, boolean force) {
        final int key = on ? kelvin : -1;
        if (!force && sentKelvin == key) return;
        final int from = !fade || !on ? 0 : (sentKelvin > 0 ? sentKelvin : NightLadder.DISPLAY_MAX_K);
        sentKelvin = key;
        NightHost.drop(pendingDisplay);
        pendingDisplay = () -> {
            final int gpu = !on ? NightHost.OK : NightHost.gpu(app, fix);
            final int res = gpu != NightHost.OK ? gpu : NightHost.display(app, on, kelvin, from);
            NightHost.answer(r -> {
                if (r == NightHost.OK || !on) return;
                if (r == NightHost.NO_ADB) waitForAdb(); else displayRefused = true;
                sentKelvin = 0;
                applyNight(true, false);
                tellOwner();
            }, res);
        };
        NightHost.post(pendingDisplay);
    }

    private void tellOwner() {
        Runnable l = configListener, d = deckListener;
        if (l != null) l.run();
        if (d != null) d.run();
    }

    /** WARMTH, BEDTIME or their value changed: shows it while the slider turns. */
    void warmthChanged() {
        cfg = read();
        evalSchedule();
        applyNight(false, false);
    }

    /** NIGHT LIGHT TEST holds the screen: the night light lets go of it until testEnd. */
    void testBegin() {
        held = true;
        h.removeCallbacks(again);
        h.removeCallbacks(adbRetry);
        goTint(new float[4], false);
        testOff();
    }

    /** Switches one method on at the chosen warmth for the test picture. */
    void testApply(final int method, int boost, final NightHost.Done done) {
        final int base = NightLadder.base(method), fix = NightLadder.fix(method);
        final float more = NightColor.BOOSTS[NightColor.boostIndex(boost)];
        final float[] m = NightColor.mult(cfg.warmK);
        final int k = NightLadder.displayKelvin(cfg.warmK, 1f);
        NightHost.post(() -> {
            if (base == NightLadder.MATRIX || fix != NightLadder.FIX_NONE) AdbAutoConnect.retry(app);   // the user is asking now, so no wait after a failed try
            int gpu = NightHost.gpu(app, fix);
            NightHost.answer(done, gpu != NightHost.OK ? gpu : base == NightLadder.MATRIX
                    ? NightHost.matrix(app, NightColor.matrix(m[0], m[1], m[2], more), 1, false)
                    : NightHost.display(app, true, k, 0));
        });
    }

    /** Takes back whatever the test or the night light set. */
    void testOff() {
        sent = null;
        sentKelvin = 0;
        NightHost.drop(pendingMatrix);
        NightHost.drop(pendingDisplay);
        NightHost.post(() -> {
            if (NightHost.matrixOwned(app)) NightHost.matrix(app, NightColor.RESET, 1, true);
            if (NightHost.displayOwned(app)) NightHost.display(app, false, 0, 0);
            NightHost.gpu(app, NightLadder.FIX_NONE);
        });
    }

    /** @param result the method with the yes, 0 when nothing worked, -1 when the test was stopped (the old result stays). */
    void testEnd(int result) { testEnd(result, 0); }

    void testEnd(int result, int boost) {
        if (!held) return;
        testOff();
        held = false;
        if (result >= 0) prefs.edit().putInt(DimConfig.K_TESTED, NightLadder.tested(result)).putInt(DimConfig.K_BOOST, NightColor.boostIndex(boost)).putInt(DimConfig.K_WAY, NightLadder.AUTO).apply();
        cfg = read();
        forgetFailures();
        applyNight(true, false);
        scheduleIdle(SystemClock.uptimeMillis());
    }

    /** The night light in words, for DIM STATUS and under the NIGHT LIGHT rows. */
    String nightStatus() {
        if (held) return "TEST RUNNING";
        NightPlan.Target t = targetNow();
        StringBuilder b = new StringBuilder(t.level > 0f ? (way == NightLadder.OVERLAY ? NightLadder.NAMES[way] : NightLadder.label(cfg.nightTested)) + ", " + t.kelvin + "K" : "OFF");
        if (t.level > 0f && t.level < 1f) b.append(", ").append(Math.round(t.level * 100)).append(" PERCENT THERE");
        if (cfg.nightWay == NightLadder.AUTO && cfg.nightTested == 0) b.append(", RUN NIGHT LIGHT TEST FOR REAL COLOR");
        if (NightLadder.needsTest(cfg.nightWay, cfg.nightTested)) b.append(", ").append(NightLadder.NAMES[cfg.nightWay]).append(" NEEDS A YES IN NIGHT LIGHT TEST FIRST");
        if (matrixRefused) b.append(", THIS TV REFUSED COLOR MATRIX");
        if (displayRefused) b.append(", NIGHT DISPLAY WOULD NOT SAVE");
        if (noAdb) b.append(", NO ADB, TRYING AGAIN");
        if (NightHost.matrixOwned(app) && (noAdb || resetRefused)) b.append(", RESTART THE TV BOX IF THE COLORS STAY WARM");
        if (NightHost.boxOwn(app)) b.append(", THE TV'S OWN NIGHT LIGHT IS ON AND VISOR LEAVES IT");
        if (way == NightLadder.DISPLAY && NightLadder.stops(t.kelvin)) b.append(", THIS TV STOPS AT 2600K");
        return b.toString();
    }

    /** True when NIGHT DISPLAY draws it and the warmth asked for is below what Android takes. */
    boolean clamped(int kelvin) {
        return NightLadder.pick(cfg.nightWay, cfg.nightTested, NightHost.adb(app) && !matrixRefused, displayOk(), NightHost.boxOwn(app)) == NightLadder.DISPLAY
                && NightLadder.stops(kelvin);
    }

    // ------------------------------------------------------------------ animation

    private void cancelAnims() { visAnim.cancel(); nightAnim.cancel(); }

    private void goVis(float to, int kind) {
        visTo = to;
        visAnim.cancel();
        int ms = DimFade.duration(kind, reduce());
        if (ms == 0 || Math.abs(to - vis) < 0.5f) { vis = to; frame(true); return; }
        visFrom = vis;
        visAnim.setDuration(ms);
        visAnim.start();
    }

    /** Walks the overlay's night layer to another one. */
    private void goTint(float[] to, boolean fade) {
        boolean same = true;
        for (int i = 0; i < 4; i++) same &= Math.abs(to[i] - tintTo[i]) < 0.0005f;
        if (same && (nightAnim.isRunning() || NightColor.argb(to) == tintArgb)) return;
        nightAnim.cancel();
        System.arraycopy(to, 0, tintTo, 0, 4);
        int ms = fade ? DimFade.duration(DimFade.NIGHT_ON, false) : 0;
        if (ms == 0) {
            System.arraycopy(to, 0, tint, 0, 4);
            tintArgb = NightColor.argb(tint);
            frame(false);
            return;
        }
        System.arraycopy(tint, 0, tintFrom, 0, 4);
        nightAnim.setDuration(ms);
        nightAnim.start();
    }

    private void retarget(int kind) {
        goVis(DimMath.effective(cfg.level, cfg.floor, idle.dimmed(), cfg.idleLevel), kind);
    }

    // ------------------------------------------------------------------ controls

    int level() { return cfg.level; }

    int floor() { return cfg.floor; }

    boolean nightOn() { return cfg.night; }

    /** One or more steps from the stick, the remote or a remap. Shows the bar. */
    void step(int steps) {
        if (steps == 0) return;
        gestureSerial++;
        idle.input(SystemClock.uptimeMillis());
        int n = DimSteps.move(cfg.level, steps, cfg.floor);
        cfg.level = n;
        saveSoon();
        retarget(DimFade.STEP);
        hudLevel();
        scheduleIdle(SystemClock.uptimeMillis());
    }

    /** The slider in Setup and the control center: a plain 5 percent step. Returns the new level. */
    int slide(int dir) {
        gestureSerial++;
        idle.input(SystemClock.uptimeMillis());
        cfg.level = DimSteps.slider(cfg.level, dir, cfg.floor);
        saveSoon();
        retarget(DimFade.STEP);
        scheduleIdle(SystemClock.uptimeMillis());
        return cfg.level;
    }

    /** Sets a level directly (clamped to the floor). */
    void setLevel(int pct, int kind) {
        idle.input(SystemClock.uptimeMillis());
        cfg.level = DimMath.clampLevel(pct, cfg.floor);
        saveSoon();
        retarget(kind);
        scheduleIdle(SystemClock.uptimeMillis());
    }

    void toggleNight(boolean showHud) {
        gestureSerial++;
        setNight(!cfg.night, showHud);
    }

    /** By hand: it stays until the next start or end of the schedule. */
    void setNight(boolean on, boolean showHud) {
        cfg.night = on;
        cfg.byHand = true;
        prefs.edit().putBoolean(DimConfig.K_NIGHT, on).putBoolean(DimConfig.K_BY_HAND, true).apply();
        forgetFailures();
        applyNight(true, false);
        evalSchedule();
        if (showHud) hud("NIGHT LIGHT", on ? "ON" : "OFF", on ? (NightColor.stepOfKelvin(cfg.warmK) + 1f) / (NightColor.WARM_STEPS + 1) : 0f);
        Runnable offer = offerListener;
        if (on && offer != null && !held && !cfg.offered && cfg.nightTested == 0 && (NightHost.adb(app) || NightHost.secure(app))) {
            cfg.offered = true;
            prefs.edit().putBoolean(DimConfig.K_OFFERED, true).apply();
            h.post(offer);
        }
    }

    private void hudLevel() {
        String v = cfg.level + " PERCENT" + (cfg.level <= cfg.floor ? "  MIN" : "");
        hud("BRIGHTNESS", v, cfg.level / 100f);
    }

    void hud(String label, String value, float frac) {
        Surface s = surface();
        if (s == null || testing && !"DIM TEST".equals(label)) return;
        try { s.hud(label, value, frac); } catch (Throwable ignored) {}
    }

    private void saveSoon() {
        h.removeCallbacks(saver);
        h.postDelayed(saver, 400);
    }

    private final Runnable saver = new Runnable() { @Override public void run() { prefs.edit().putInt(DimConfig.K_LEVEL, cfg.level).apply(); } };

    // ------------------------------------------------------------------ stick (shared, so a doubled event counts once)

    /** The right stick while the hold key is down. @return true when it counted (the caller then keeps it from the app). */
    boolean stickEvent(float x, float y, long eventTime) {
        if (!motionDup.first(eventTime)) return true;
        int st = stick.feed(x, y, eventTime);
        if (st != 0) step(st);
        else activity();
        if (stick.repeating()) { h.removeCallbacks(stickRepeat); h.postDelayed(stickRepeat, 50); }
        return true;
    }

    void stickRelease() {
        stick.reset();
        h.removeCallbacks(stickRepeat);
    }

    private final Runnable stickRepeat = new Runnable() {
        @Override public void run() {
            try {
                int st = stick.poll(SystemClock.uptimeMillis());
                if (st != 0) step(st);
                if (stick.repeating()) h.postDelayed(this, 50);
            } catch (Throwable ignored) {}
        }
    };

    // ------------------------------------------------------------------ idle dim

    /** Any key, stick, touch or notification. */
    void activity() {
        long now = SystemClock.uptimeMillis();
        if (idle.input(now) == DimIdle.RESTORE) retarget(DimFade.IDLE_UP);
        scheduleIdle(now);
    }

    /** 2.48: something on the screen moved. Counts like a key, but only with UNDIM ON MOVEMENT and the idle dim on. */
    void motion() {
        if (!started || !screenOn || cfg.undim == LookPlan.OFF || !idle.enabled()) return;
        activity();
    }

    private boolean busyNow(long now) {
        boolean media = DimMedia.playing(app, now);
        boolean scene = false, game = false, prompt = false;
        try { NoteHub nh = NoteHub.peek(); scene = nh != null && (nh.sceneUp || nh.dreamUp); } catch (Throwable ignored) {}
        PsService s = PsService.live;
        if (s != null) { game = s.gameInFront() && !CastState.NOW.castScreen(); prompt = s.menuView() != null; }
        return DimBusy.busy(media, scene || MusicHub.screenUp, keepUp, game, prompt || testing || held);
    }

    private void scheduleIdle(long now) {
        if (idleSched || !screenOn || !started) return;
        long w = idle.waitMs(now, lastBusy);
        if (w < 0) return;
        idleSched = true;
        h.postDelayed(idleTick, w);
    }

    private final Runnable idleTick = new Runnable() {
        @Override public void run() {
            idleSched = false;
            try {
                long now = SystemClock.uptimeMillis();
                boolean busy = busyNow(now);
                lastBusy = busy;
                int r = idle.tick(now, busy, screenOn);
                if (r == DimIdle.DIM) retarget(DimFade.IDLE_DOWN);
                else if (r == DimIdle.RESTORE) retarget(DimFade.IDLE_UP);
                scheduleIdle(now);
            } catch (Throwable ignored) {}
        }
    };

    boolean idleDimmed() { return idle.dimmed(); }

    // 2.48: what AppLook asks
    int undim() { return cfg.undim; }

    boolean idleOn() { return started && idle.enabled(); }

    boolean awake() { return screenOn; }

    long idleLeft(long now) { return idle.left(now); }

    boolean lookBusy(long now) { return busyNow(now); }

    /** How much of the picture the dim layer lets through now, 0 to 1. */
    float visible() { return 1f - (currentColor() >>> 24) / 255f; }

    /** The screen went off or came on. A wake drops any idle dim at once and puts the layer back to the saved level. */
    void onScreen(boolean on) {
        try {
            screenOn = on;
            long now = SystemClock.uptimeMillis();
            DimMedia.forget();
            idle.reset(now);
            h.removeCallbacks(idleTick);
            idleSched = false;
            if (!on) return;
            cfg.level = DimMath.safeStart(cfg.level, cfg.floor);   // the safety rule
            cancelAnims();
            vis = visTo = DimMath.effective(cfg.level, cfg.floor, false, cfg.idleLevel);
            frame(true);
            if (noAdb) { h.removeCallbacks(adbRetry); h.post(adbRetry); }
            evalSchedule();
            applyNight(false, true);
            scheduleIdle(now);
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ night schedule

    /** Turns night light on and off by the clock, and comes back for the next step of a ramp or of BEDTIME. */
    private void evalSchedule() {
        h.removeCallbacks(schedTick);
        if (!cfg.schedule && !(cfg.night && cfg.bed >= 0)) return;
        Calendar c = Calendar.getInstance();
        int min = DimSchedule.minuteOfDay(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE)), ramp = rampMin();
        if (cfg.schedule) {
            boolean now = NightPlan.inWindow(min, cfg.startMin, cfg.endMin, ramp);
            int ch = DimSchedule.change(cfg.schedLast, now);
            if (ch != 0) {
                cfg.schedLast = now;
                SharedPreferences.Editor e = prefs.edit().putBoolean(DimConfig.K_SCHED_LAST, now);
                if (ch > 0 != cfg.night) {
                    cfg.night = ch > 0;
                    cfg.byHand = false;
                    e.putBoolean(DimConfig.K_NIGHT, cfg.night).putBoolean(DimConfig.K_BY_HAND, false);
                }
                e.apply();
            } else if (!now && cfg.night && !cfg.byHand) {
                cfg.night = false;   // the window moved away from a night the schedule had started
                prefs.edit().putBoolean(DimConfig.K_NIGHT, false).apply();
            }
        }
        boolean moving = targetNow().moving;
        h.postDelayed(schedTick, NightPlan.nextMs(moving, min, c.get(Calendar.SECOND), cfg.schedule, cfg.startMin, cfg.endMin, ramp, cfg.bed));
    }

    private final Runnable schedTick = () -> { try { evalSchedule(); applyNight(false, false); tellOwner(); } catch (Throwable ignored) {} };

    // ------------------------------------------------------------------ reset and test

    /** RESET DIM: the screen back to normal, night light off, the methods let go. Settings keep their choices. */
    void resetAll() {
        try {
            cfg.level = DimMath.LEVEL_MAX;
            cfg.night = false;
            cfg.byHand = true;
            dimTestNight = false;
            prefs.edit().putInt(DimConfig.K_LEVEL, DimMath.LEVEL_MAX).putBoolean(DimConfig.K_NIGHT, false).putBoolean(DimConfig.K_BY_HAND, true).apply();
            idle.reset(SystemClock.uptimeMillis());
            testing = false;
            h.removeCallbacks(testEnd);
            goVis(100f, DimFade.RESET);
            forgetFailures();
            applyNight(true, false);
            if (prefs.getBoolean(DimConfig.K_EXTRA_OWNED, false)) { DimExtra.setExtra(app, 0); prefs.edit().putBoolean(DimConfig.K_EXTRA_OWNED, false).apply(); lastExtraWritten = -1; }
            Runnable l = configListener, d = deckListener;
            if (l != null) l.run();
            if (d != null) d.run();
        } catch (Throwable ignored) {}
    }

    /** DIM TEST: down to the floor, a warm tint, then back. @return a line for the row, or why it cannot run. */
    String test() {
        if (!canDraw()) return "NO LAYER: TURN ON THE PS OVERLAY SERVICE, OR STAY IN VISOR";
        if (testing) return "TEST IS RUNNING";
        testing = true;
        final float v0 = DimMath.effective(cfg.level, cfg.floor, false, cfg.idleLevel);
        hud("DIM TEST", "FLOOR " + cfg.floor + " PERCENT", cfg.floor / 100f);
        goVis(cfg.floor, DimFade.TEST);
        h.postDelayed(() -> { if (testing) { hud("DIM TEST", "NIGHT LIGHT", 0.66f); dimTestNight = true; applyNight(true, false); } }, 1500);
        h.postDelayed(() -> { if (testing) { goVis(v0, DimFade.TEST); dimTestNight = false; applyNight(true, false); } }, 3800);
        h.postDelayed(testEnd, 5200);
        return "RUNNING: FLOOR, NIGHT LIGHT, BACK";
    }

    private final Runnable testEnd = () -> { testing = false; if (dimTestNight) { dimTestNight = false; applyNight(true, false); } scheduleIdle(SystemClock.uptimeMillis()); };

    /** Short text for the Setup rows: what the layer is doing. */
    String status() {
        if (!canDraw()) return "NO LAYER (PS OVERLAY IS OFF)";
        String m = cfg.method == DimConfig.METHOD_EXTRA ? (extraOk ? "EXTRA DIM" : "OVERLAY (EXTRA DIM FAILED)") : "OVERLAY";
        return m + (overlayService() ? "" : ", INSIDE VISOR ONLY") + (idle.dimmed() ? ", IDLE DIM" : "") + ", MEDIA " + DimMedia.source
                + (cfg.undim == LookPlan.ALL ? ", LOOK " + lookStatus : "");
    }

    static String clockNow() {
        Calendar c = Calendar.getInstance();
        return String.format(Locale.ROOT, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
    }
}
