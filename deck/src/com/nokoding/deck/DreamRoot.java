package com.nokoding.deck;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.graphics.Canvas;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 2.7: Deck's screensaver screen. DeckDream (the system screensaver) and the preview inside Deck
 * (Setup, LOOK, SCREENSAVER, PREVIEW SCREENSAVER) both show this. It builds its views and decodes the
 * wallpaper in start() and drops all of it in stop(): the skyline bitmaps, the decoded wallpaper and its
 * worker thread. One decoded wallpaper at a time: Deck's own is released before this one is loaded.
 *
 * The frame work is a Handler at about 15 frames a second, and only while something moves (the slow pan
 * of the background, or the clock block gliding to its next place). The clock ticks on the second (or
 * the minute). A stats line, if on, refreshes every 5 seconds.
 */
@SuppressLint("ViewConstructor")
final class DreamRoot extends FrameLayout {
    interface Host {
        /** The user did something that wakes the screensaver. */
        void wake();
    }

    static final long FRAME_MS = 66;
    static final double PAN_PX_PER_S = 14.0;

    private final SharedPreferences prefs;
    private final Host host;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final DreamRules.Pointer pointer = new DreamRules.Pointer();
    private Panorama pano;
    private WallpaperView wall;
    private DreamHud hud;
    /** 2.23: set before start(). 2.32: the preview inside Deck shows notes too, so the handoff to the note scene can be tried. */
    boolean withNotes;
    /** 2.32: the preview inside Deck. It does not leave a DreamHandoff mark (Deck fades itself in after the preview). */
    boolean preview;
    /** 2.32: what the exit of the screensaver is doing (the fade out of the dream's own content before wakeUp). */
    private final DreamExitRun exit = new DreamExitRun();
    /** 2.33: the cross fade path took its picture and called wake(): the dream takes no new work until it is gone (or the guard frees it). */
    private boolean waking;
    /** 2.32: the NOTE SCENE is shown inside the screensaver (or is leaving it), and the screensaver's own clock block fades with it. */
    private boolean sceneOn, sceneLeaving, clockFading, clockToScene;
    private long clockFadeStart, clockFadeMs;
    private float clockFrom = 1f;
    private TransitionDraw xdraw;
    private final TransitionDraw.Content xContent = c -> super.dispatchDraw(c);
    private NoteView notes;
    private NoteHub noteHub;
    private ExecutorService work;
    private boolean started, motion, reduce, statsOn;
    /** 2.49: PREVIEW MUSIC SCREEN shows a made up song when nothing plays. Set before start(). */
    boolean musicDemo;
    /** 2.49: the music screen over the clock, while music plays or was paused in the last 5 minutes. */
    private MusicView music;
    private MusicHub musicHub;
    private MusicHub.Now demoSong;
    private int hatHeld;
    private int gen;
    private long startUptime, lastFrame;
    private double panX, panY;
    private int panPct = 100;
    private SimpleDateFormat fmtDate;
    private ActivityManager am;

    DreamRoot(Context c, SharedPreferences prefs, Host host) {
        super(c);
        this.prefs = prefs;
        this.host = host;
        setBackgroundColor(0xFF000000);
    }

    @Override public boolean hasOverlappingRendering() { return false; }

    boolean running() { return started; }

    // ------------------------------------------------------------------ start and stop

    void start() {
        if (started) return;
        started = true;
        gen++;
        exit.reset();
        waking = false;
        sceneOn = false;
        sceneLeaving = false;
        clockFading = false;
        startUptime = SystemClock.uptimeMillis();
        pointer.reset();
        reduce = prefs.getBoolean("reduce", false);
        int style = DreamRules.clampStyle(prefs.getInt("saverStyle", DreamRules.CLOCK_AND_WALLPAPER));
        int dim = DreamRules.clampDim(prefs.getInt("saverDim", DreamRules.DIM_DEFAULT));
        motion = prefs.getBoolean("saverMotion", true) && !reduce;
        statsOn = prefs.getBoolean("saverStats", false) && DreamRules.hasClock(style);
        am = (ActivityManager) getContext().getSystemService(Context.ACTIVITY_SERVICE);
        fmtDate = new SimpleDateFormat("EEE dd MMM", Locale.getDefault());
        fmtDate.setTimeZone(TimeZone.getDefault());

        removeAllViews();
        String sel = Wallpapers.normalize(prefs.getString("wallpaper", Wallpapers.SKYLINE));
        boolean bg = DreamRules.hasWallpaper(style) && !sel.equals(Wallpapers.OFF);
        if (bg) {
            pano = new Panorama(getContext());
            pano.scanlines = false;
            addView(pano, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
            if (Wallpapers.isPack(sel)) {
                pano.setPlain(true);
                wall = new WallpaperView(getContext());
                wall.setReduce(reduce);
                addView(wall, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                loadPack(Wallpapers.packName(sel), dim);
            }
        }
        hud = new DreamHud(getContext());
        hud.showClock = DreamRules.hasClock(style);
        hud.solidBackground = !bg;
        hud.dimPct = bg ? dim : 0;
        hud.glide = motion;
        hud.is24 = prefs.getBoolean("clock24", false);
        hud.seconds = prefs.getBoolean("clockSec", false);
        hud.zoneId = prefs.getString("clock2", "");
        hud.begin(startUptime, System.currentTimeMillis());
        addView(hud, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        if (withNotes) {
            try {
                noteHub = NoteHub.get(getContext());
                notes = new NoteView(getContext(), noteHub);
                notes.setVisibility(GONE);
                addView(notes, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                noteHub.dream = noteSurface;
                noteHub.dreamKind = preview ? NoteDecision.DREAM_PREVIEW : NoteDecision.DREAM_REAL;
                noteHub.dreamUp = true;
                updateNotes();
                logSaver("STARTED, CARDS ON");
            } catch (Throwable t) {
                notes = null;
                noteHub = null;
                // 2.32: before this the failure was silent and the screensaver showed no cards, with nothing to say why
                logSaver("STARTED, CARDS FAILED " + LinkLogFmt.safePath(t.getClass().getSimpleName()));
            }
        } else {
            logSaver("STARTED, CARDS OFF (NOT ASKED FOR)");
        }
        // 2.32: the screensaver fades in from black (it used to cut in over the app). Reduce effects shows it at once.
        long inMs = DreamExitPlan.saverInMs(reduce);
        animate().cancel();
        if (inMs > 0) { setAlpha(0f); animate().alpha(1f).setDuration(inMs).start(); } else setAlpha(1f);
        tickClock();
        h.postDelayed(slotTick, BurnIn.PERIOD_MS + 20);
        if (statsOn) tickStats();
        lastFrame = SystemClock.uptimeMillis();
        if (motion && bg) h.postDelayed(frame, FRAME_MS);
        startMusic();
    }

    // ------------------------------------------------------------------ 2.49 the music screen

    private final Runnable musicChanged = new Runnable() { @Override public void run() { updateMusic(); } };

    /** Once a second while music can show: a code card or a cast picture that came up takes the screen back. */
    private final Runnable musicCheck = new Runnable() {
        @Override public void run() {
            if (!started) return;
            updateMusic();
            h.postDelayed(this, 1000);
        }
    };

    private void startMusic() {
        try {
            Context c = getContext();
            if (!MusicHub.available(c) || !prefs.getBoolean(MusicGate.P_ON, true) && !musicDemo) return;
            musicHub = MusicHub.get(c);
            musicHub.add(musicChanged);
            if (musicHub.takeAirWanted()) AirControl.event(c, AirControl.EVENT_ASK, null);
            updateMusic();
            h.postDelayed(musicCheck, 1000);
        } catch (Throwable ignored) {
            // the clock screensaver carries on
        }
    }

    /** True while the music screen is the one shown. */
    boolean musicUp() { return music != null && music.getTag() == null; }

    private MusicHub.Now musicNow() {
        MusicHub.Now n = musicHub.now();
        if (n != null || !musicDemo) return n;
        if (demoSong == null) demoSong = MusicView.demo();
        return demoSong;
    }

    private void updateMusic() {
        if (!started || musicHub == null || waking || exit.active()) return;
        MusicHub.Now n = musicNow();
        boolean want = MusicGate.inSaver(true, n != null, sceneOn && !sceneLeaving, !preview && CodeBoard.showing(),
                CastState.NOW.on && !musicHub.airPlaying());
        if (want) {
            if (musicUp()) { music.show(n); return; }
            MusicView v = music;
            if (v == null) {
                v = new MusicView(getContext(), prefs);
                v.setAlpha(0f);
                addView(v, indexOfChild(hud) + 1, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
                music = v;
                v.start();
                logSaver("MUSIC SCREEN ON");
            }
            v.setTag(null);
            v.show(n);
            v.animate().cancel();
            v.animate().alpha(1f).setDuration(reduce ? MusicLook.REDUCE_MS : MusicLook.OPEN_MS).withEndAction(() -> background(false)).start();
        } else if (musicUp()) {
            final MusicView v = music;
            v.setTag(Boolean.TRUE);   // leaving
            background(true);
            v.animate().cancel();
            v.animate().alpha(0f).setDuration(reduce ? MusicLook.REDUCE_MS : MusicLook.CLOSE_MS).withEndAction(() -> {
                if (music != v || v.getTag() == null) return;
                v.stop();
                removeView(v);
                music = null;
                logSaver("MUSIC SCREEN OFF");
            }).start();
        }
    }

    /** The clock and the wallpaper rest while the music screen covers them. */
    private void background(boolean on) {
        if (!started) return;
        int vis = on ? VISIBLE : INVISIBLE;
        if (hud != null) hud.setVisibility(vis);
        if (pano != null) pano.setVisibility(vis);
        if (wall != null) { wall.setVisibility(vis); wall.setRunning(on && wall.getVisibility() == VISIBLE); }
        h.removeCallbacks(frame);
        if (on) {
            lastFrame = SystemClock.uptimeMillis();
            if (motion && (pano != null || wall != null)) h.postDelayed(frame, FRAME_MS);
        }
    }

    /**
     * A key while the music screen shows. @return true when the screen keeps it (play or pause, previous, next,
     * volume). Every other key goes on to wake the screensaver.
     */
    boolean musicKey(KeyEvent e) {
        if (!musicUp() || leaving()) return false;
        int code = e.getKeyCode();
        boolean menuKey = RemoteUi.enabled && RemoteCcKey.matchesKey(RemoteUi.menuKey, RemoteUi.learned, InputWatch.keyId(e));
        int a = MusicGate.key(code, menuKey);
        if (music.phone()) a = MusicGate.forPhone(a, code);
        if (!MusicGate.stays(a)) return false;
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean repeats = a == MusicGate.ACT_VOL_UP || a == MusicGate.ACT_VOL_DOWN || a == MusicGate.ACT_VOLUME_KEY;
        if (!down || e.getRepeatCount() > 0 && !repeats || DreamRules.grace(SystemClock.uptimeMillis() - startUptime)) return true;
        if (a == MusicGate.ACT_VOLUME_KEY) {
            // the dream has the key, so it turns the volume itself
            if (code == KeyEvent.KEYCODE_VOLUME_MUTE) MusicHub.toggleMute(getContext());
            else music.act(code == KeyEvent.KEYCODE_VOLUME_UP ? MusicGate.ACT_VOL_UP : MusicGate.ACT_VOL_DOWN);
        } else {
            music.act(a);
        }
        return true;
    }

    /** Frees everything: the callbacks, the decoded wallpaper, the skyline bitmaps and the worker thread. */
    void stop() {
        if (!started) return;
        started = false;
        gen++;
        h.removeCallbacksAndMessages(null);
        removeCallbacks(clockFadeTick);
        if (musicHub != null) musicHub.remove(musicChanged);
        musicHub = null;
        if (music != null) { music.animate().cancel(); music.stop(); }
        music = null;
        demoSong = null;
        animate().cancel();
        setAlpha(1f);
        exit.reset();
        waking = false;
        NoteHub nh = noteHub;
        noteHub = null;
        if (nh != null) {
            if (nh.dream == noteSurface) nh.dream = null;
            nh.dreamUp = false;
            nh.dreamKind = NoteDecision.DREAM_NONE;
        }
        if (notes != null) { try { notes.release(); } catch (Throwable ignored) {} }
        notes = null;
        if (wall != null) { wall.setRunning(false); wall.release(); }
        if (pano != null) pano.setPlain(true);
        removeAllViews();
        wall = null;
        pano = null;
        hud = null;
        ExecutorService w = work;
        work = null;
        if (w != null) w.shutdownNow();
        if (nh != null) nh.changed();   // cards still up carry on as toasts
    }

    private final NoteHub.Surface noteSurface = new NoteHub.Surface() {
        @Override public void refresh() { updateNotes(); }
        @Override public void hide() { updateNotes(); }
        @Override public void scene(boolean on) {}
    };

    /** 2.32: one LINK LOG line about the screensaver itself, so a missing scene can be told from a screensaver that never had cards. */
    private void logSaver(String what) {
        try { LinkLog.get(getContext()).add(LinkLogFmt.K_NOTE, (preview ? "SCREENSAVER PREVIEW " : "SCREENSAVER ") + what); } catch (Throwable ignored) {}
    }

    /**
     * Shows the NOTE SCENE (cards on the right, the filled clock on the left) while there are cards, and gives the normal clock back after.
     * 2.32: both changes are transitions now. The scene comes in over the screensaver in the TRANSITION style while the screensaver's
     * clock fades out, and when the cards are done it leaves in the TRANSITION OUT style while the clock fades back. A card that
     * is still being cleared keeps the scene up until its animation ends. Reduce effects makes both instant.
     */
    private void updateNotes() {
        NoteView v = notes;
        NoteHub nh = noteHub;
        if (!started || v == null || nh == null) return;
        boolean any = (nh.store.toastCount() > 0 || nh.clear.active(SystemClock.uptimeMillis())) && !nh.suppressed;
        if (any) {
            if (sceneLeaving) cancelSceneOut(v);
            if (!sceneOn) startSceneIn(v, nh);
            else v.refresh();
        } else if (sceneOn && !sceneLeaving) {
            startSceneOut(v, nh);
        }
    }

    private void startSceneIn(NoteView v, NoteHub nh) {
        sceneOn = true;
        v.setScene(true, SceneSource.solid(SceneSource.DREAM));
        v.setVisibility(VISIBLE);
        long ms = v.handoffIn();
        v.refresh();
        nh.logTransition("SCREENSAVER TO SCENE " + TransitionStyle.NAMES[v.lastHandoffStyle] + " " + ms + " MS");
        startClockFade(true, ms);
        updateMusic();
    }

    private void startSceneOut(final NoteView v, NoteHub nh) {
        sceneLeaving = true;
        final int my = gen;
        long ms = v.handoffOut(new Runnable() { @Override public void run() { if (gen == my) finishSceneOut(); } });
        nh.logTransition("SCENE BACK TO SCREENSAVER " + TransitionStyle.NAMES[v.lastHandoffStyle] + " " + ms + " MS");
        startClockFade(false, ms);
        if (ms <= 0) return;
        h.removeCallbacks(sceneOutGuard);
        h.postDelayed(sceneOutGuard, SceneHandoffPlan.guardMs(ms));   // the view calls back by time, this only catches a view that went away
    }

    private final Runnable sceneOutGuard = new Runnable() { @Override public void run() { if (sceneLeaving) finishSceneOut(); } };

    private void finishSceneOut() {
        h.removeCallbacks(sceneOutGuard);
        if (!sceneLeaving) return;
        sceneLeaving = false;
        sceneOn = false;
        NoteView v = notes;
        if (v != null) { v.setVisibility(GONE); v.setScene(false, false); }
        endClockFade();
        updateMusic();
    }

    /** A new note came while the scene was leaving: it stays. */
    private void cancelSceneOut(NoteView v) {
        h.removeCallbacks(sceneOutGuard);
        sceneLeaving = false;
        v.fadeCancel();
        long ms = v.handoffIn();   // plays the scene back in from the start, the clock fades away again from where it was
        startClockFade(true, ms);
    }

    /** The screensaver's own clock block fades out as the scene comes in (toScene) and back as it leaves. By time, one callback a frame. */
    private void startClockFade(boolean toScene, long ms) {
        DreamHud hd = hud;
        if (hd == null) return;
        clockFrom = clockFading ? hd.getAlpha() : (toScene ? 1f : 0f);
        clockToScene = toScene;
        clockFadeStart = SystemClock.uptimeMillis();
        clockFadeMs = ms;
        hd.suppress = false;
        if (ms <= 0) { endClockFade(); return; }
        clockFading = true;
        hd.setAlpha(clockFrom);
        removeCallbacks(clockFadeTick);
        postOnAnimation(clockFadeTick);
    }

    private final Runnable clockFadeTick = new Runnable() {
        @Override public void run() {
            DreamHud hd = hud;
            if (!clockFading || hd == null || !started) return;
            float p = TransitionMath.progress(SystemClock.uptimeMillis() - clockFadeStart, clockFadeMs);
            hd.setAlpha(SceneHandoffPlan.clockAlpha(clockFrom, p, clockToScene));
            if (p < 1f) postOnAnimation(this); else endClockFade();
        }
    };

    private void endClockFade() {
        clockFading = false;
        DreamHud hd = hud;
        if (hd == null) return;
        boolean away = sceneOn && !sceneLeaving;
        hd.setAlpha(away ? 0f : 1f);
        hd.suppress = away;
        hd.invalidate();
    }

    private void loadPack(final String name, final int dim) {
        final int my = gen;
        final File dir = packsDir();
        final boolean rd = reduce;
        final int viewW = Ui.W;
        work = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(() -> { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND); r.run(); }, "deck-dream-work");
            t.setDaemon(true);
            return t;
        });
        try {
            work.execute(() -> {
                WallpaperScene sc = null;
                AnimSpec opts = null;
                try {
                    File pd = Wallpapers.packDir(dir, name);
                    WallpaperSpec spec = Wallpapers.read(pd);
                    if (spec.error == null) {
                        opts = WallpaperOptions.build(name, spec);
                        opts.load(new PrefStore(prefs));
                        sc = WallpaperLoader.load(pd, spec, opts, viewW, rd);
                    }
                } catch (Throwable ignored) {
                    sc = null;
                }
                final WallpaperScene scene = sc;
                final AnimSpec o = opts;
                h.post(() -> {
                    if (gen != my || !started || wall == null) { if (scene != null) scene.release(); return; }
                    if (scene == null) { if (pano != null) pano.setPlain(false); return; }   // a bad pack: the skyline
                    wall.setScene(scene);
                    wall.setLook(o, Ui.T.a);
                    wall.setDimOverride(dim, Ui.T.a);
                    panPct = WallpaperOptions.pct(o, "pan", 100);
                    wall.setRunning(true);
                    if (hud != null) hud.dimPct = 0;   // the wallpaper draws the dim itself
                    if (motion) { h.removeCallbacks(frame); h.postDelayed(frame, FRAME_MS); }
                });
            });
        } catch (Throwable t) {
            if (pano != null) pano.setPlain(false);
        }
    }

    private File packsDir() {
        try {
            File ext = getContext().getExternalFilesDir(null);
            return ext == null ? null : new File(ext, "wallpapers");
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------ ticks

    private final Runnable clockTickR = new Runnable() { @Override public void run() { tickClock(); } };

    private void tickClock() {
        if (!started || hud == null) return;
        long now = System.currentTimeMillis();
        long off = TimeZone.getDefault().getOffset(now);
        hud.setTime(now, off, fmtDate.format(new Date(now)).toUpperCase(Locale.ROOT).replace(".", ""));
        h.removeCallbacks(clockTickR);
        h.postDelayed(clockTickR, ClockFmt.nextDelay(now, off, hud.seconds));
    }

    /** At each 60 seconds the clock block moves: make sure a frame is drawn then, even when nothing else moves. */
    private final Runnable slotTick = new Runnable() {
        @Override public void run() {
            if (!started) return;
            if (hud != null) hud.invalidate();
            long el = SystemClock.uptimeMillis() - startUptime;
            h.postDelayed(this, BurnIn.PERIOD_MS - (el % BurnIn.PERIOD_MS) + 20);
        }
    };

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!started) return;
            long now = SystemClock.uptimeMillis();
            double dt = Math.min(0.25, (now - lastFrame) / 1000.0);
            lastFrame = now;
            panX += PAN_PX_PER_S * Ui.u * (panPct / 100.0) * dt;
            panY = Math.sin((now - startUptime) / 17000.0) * 30.0 * Ui.u;
            if (pano != null && !pano.isPlain()) pano.setPan(panX, panY);
            if (wall != null) wall.setPan(panX, panY);
            // the block glides for 10 s after each 60 s mark
            if (hud != null && hud.glide) {
                long el = now - startUptime;
                if (el >= BurnIn.PERIOD_MS && el % BurnIn.PERIOD_MS < BurnIn.GLIDE_MS) hud.invalidate();
            }
            h.postDelayed(this, FRAME_MS);
        }
    };

    private final Runnable statsR = new Runnable() { @Override public void run() { tickStats(); } };

    private void tickStats() {
        if (!started || hud == null || !statsOn) return;
        StringBuilder b = new StringBuilder("LINK ");
        String link = "OFF";
        try {
            ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            if (nc != null) link = nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "ETH" : (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "WIFI" : "NET");
        } catch (Throwable ignored) {}
        b.append(link);
        try {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            if (am != null) {
                am.getMemoryInfo(mi);
                long total = mi.totalMem >> 20, used = (mi.totalMem - mi.availMem) >> 20;
                b.append("   RAM ").append(total > 0 ? used * 100 / total : 0).append("%  ").append(used).append('/').append(total).append(" MB");
            }
        } catch (Throwable ignored) {}
        hud.setStats(b.toString());
        h.postDelayed(statsR, 5000);
    }

    // ------------------------------------------------------------------ 2.32 the exit

    /**
     * Something woke the screensaver (a key, a touch, a stick). Plays the exit (the dream's own content leaves in the chosen
     * TRANSITION style, to black), then calls host.wake(). fresh is a key or touch DOWN that is not a repeat: a fresh press while
     * the exit runs finishes it at once. Reduce effects wakes at once. A timer ends the exit by time, a second timer is the hard limit.
     */
    void requestWake(boolean fresh) {
        long now = SystemClock.uptimeMillis();
        if (!started) { host.wake(); return; }
        if (waking) return;   // 2.33: the picture is taken and the wake is on its way
        if (exit.running()) {
            if (exit.pressFinishes(now, fresh)) finishExit();
            return;
        }
        if (exit.active()) return;   // already waking
        boolean r = prefs.getBoolean("reduce", false);
        // 2.33: CROSS FADE (default) draws the last picture to a bitmap and wakes at once, Deck fades the picture away over its own screen.
        // VIA BLACK is the 2.32 exit. CUT wakes at once. A picture that cannot be made falls back to VIA BLACK. Reduce effects cuts.
        int mode = DreamExitMode.clamp(prefs.getInt(DreamExitMode.PREF, DreamExitMode.CROSS));
        int plan = DreamExitMode.plan(mode, r, false);
        if (plan == DreamExitMode.A_SHOT) {
            if (crossWake(now)) return;
            plan = DreamExitMode.plan(mode, r, true);
        }
        if (plan == DreamExitMode.A_CUT) {
            logSaver("EXIT CUT");
            host.wake();
            return;
        }
        int st = TransitionStyle.PICKER.next(DreamExitPlan.choice(prefs.getInt(TransitionStyle.PREF_IN, TransitionStyle.FADE), prefs.getInt(TransitionStyle.PREF_OUT, 0)), r);
        long dur = DreamExitPlan.durationMs(st, r);
        if (dur <= 0) { host.wake(); return; }
        try {
            if (xdraw == null) xdraw = new TransitionDraw();
            exit.begin(now, st, dur, TransitionStyle.PICKER.seed());
        } catch (Throwable t) {
            exit.reset();
            host.wake();
            return;
        }
        logSaver("EXIT VIA BLACK " + TransitionStyle.NAMES[st] + " " + dur + " MS");
        h.removeCallbacks(exitTimer);
        h.removeCallbacks(exitGuard);
        h.postDelayed(exitTimer, DreamExitPlan.timerMs(dur));
        h.postDelayed(exitGuard, DreamExitPlan.guardMs(dur));
        invalidate();
    }

    /**
     * 2.33: draws the dream's last picture to one bitmap, publishes it for Deck and wakes at once. No black phase, no waiting.
     * @return false when no picture could be made (nothing was published, nothing woke), so the caller uses the 2.32 exit
     */
    private boolean crossWake(long now) {
        try {
            int st = TransitionStyle.PICKER.next(DreamExitPlan.choice(prefs.getInt(TransitionStyle.PREF_IN, TransitionStyle.FADE), prefs.getInt(TransitionStyle.PREF_OUT, 0)), false);
            long dur = DreamShotPlan.durationMs(st, false);
            long seed = TransitionStyle.PICKER.seed();
            long t0 = SystemClock.uptimeMillis();
            DreamShot.Shot s = DreamShot.capture(this, getAlpha(), st, dur, seed, now);
            if (s == null) {
                logSaver("EXIT CROSS FADE PICTURE FAILED, USING VIA BLACK");
                return false;
            }
            DreamShot.publish(s);
            waking = true;
            h.removeCallbacks(wakeGuard);
            h.postDelayed(wakeGuard, WAKE_GUARD_MS);
            logSaver("EXIT CROSS FADE " + TransitionStyle.NAMES[st] + " " + s.bmp.getWidth() + "X" + s.bmp.getHeight() + " TOOK " + (SystemClock.uptimeMillis() - t0) + " MS");
            host.wake();
            return true;
        } catch (Throwable t) {
            DreamShot.clear();
            return false;
        }
    }

    /** If the dream is somehow still up this long after wake(), input wakes it again. */
    static final long WAKE_GUARD_MS = 2500;
    private final Runnable wakeGuard = new Runnable() { @Override public void run() { waking = false; } };

    /** True from the first wake event until the dream is gone: the dream takes no new work (card keys, notes) in this time. */
    boolean leaving() { return exit.active() || waking; }

    private final Runnable exitTimer = new Runnable() { @Override public void run() { finishExit(); } };
    private final Runnable exitGuard = new Runnable() { @Override public void run() { finishExit(); } };

    private void finishExit() {
        h.removeCallbacks(exitTimer);
        h.removeCallbacks(exitGuard);
        long now = SystemClock.uptimeMillis();
        boolean was = exit.finish(now);
        if (!was) return;
        if (!preview) DreamHandoff.mark(now);   // Deck's home fades in from black when it comes to the front
        invalidate();
        host.wake();
    }

    @Override protected void dispatchDraw(Canvas c) {
        if (exit.active() && xdraw != null) {
            long now = SystemClock.uptimeMillis();
            float p = exit.progress(now);
            xdraw.draw(c, getWidth(), getHeight(), now, exit.run, p, false, xContent);
            if (exit.running()) postInvalidateOnAnimation();
            return;
        }
        super.dispatchDraw(c);
    }

    // ------------------------------------------------------------------ input (the wake rules)

    /** @return true when this key wakes the screensaver. Inside the first 600 ms nothing does. */
    boolean wakeKey(KeyEvent e) { return !DreamRules.grace(SystemClock.uptimeMillis() - startUptime); }

    boolean wakeTouch(MotionEvent e) { return !DreamRules.grace(SystemClock.uptimeMillis() - startUptime); }

    /** Gamepad sticks, triggers and the hat beyond the deadzone, pointer movement and scrolling. */
    boolean wakeMotion(MotionEvent e) {
        if (DreamRules.grace(SystemClock.uptimeMillis() - startUptime)) return false;
        int src = e.getSource();
        if ((src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) {
            if (musicUp() && !leaving()) {
                // the D-pad of a gamepad is often axes, not keys: it plays the part of the keys here
                float hx = e.getAxisValue(MotionEvent.AXIS_HAT_X), hy = e.getAxisValue(MotionEvent.AXIS_HAT_Y);
                int a = MusicGate.hat(hx, hy);
                if (a != hatHeld) {
                    hatHeld = a;
                    if (a != 0) music.act(a);
                }
                return DreamRules.stickWakes(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y),
                        e.getAxisValue(MotionEvent.AXIS_Z), e.getAxisValue(MotionEvent.AXIS_RZ), 0, 0,
                        e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_RTRIGGER));
            }
            return DreamRules.stickWakes(e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y),
                    e.getAxisValue(MotionEvent.AXIS_Z), e.getAxisValue(MotionEvent.AXIS_RZ),
                    e.getAxisValue(MotionEvent.AXIS_HAT_X), e.getAxisValue(MotionEvent.AXIS_HAT_Y),
                    e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_RTRIGGER));
        }
        if (e.getActionMasked() == MotionEvent.ACTION_SCROLL) return true;
        return pointer.moved(e.getX(), e.getY());
    }

    /** The system stopped showing this window (another app came to the front): finish after a short wait. */
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility != View.VISIBLE && started) {
            h.postDelayed(hiddenCheck, 1500);
        } else {
            h.removeCallbacks(hiddenCheck);
        }
    }

    private final Runnable hiddenCheck = new Runnable() {
        @Override public void run() {
            if (started && getWindowVisibility() != View.VISIBLE) host.wake();
        }
    };

    void themeChanged() {
        if (hud != null) hud.themeChanged();
        if (pano != null) pano.themeChanged();
    }
}
