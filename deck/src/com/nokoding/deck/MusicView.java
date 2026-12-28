package com.nokoding.deck;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;

import java.util.TimeZone;

/**
 * 2.49: the music screen, inside the screensaver (DreamRoot) or over another app (MusicScreen). Layers, so only what
 * moves is drawn again: the blurred background (drawn once per song and moved as a layer), the song (cover and words,
 * drawn once per song and while a long title scrolls), the live layer (bars, progress, hint) and the clock. A song
 * change makes a second background and song layer and fades between them.
 *
 * The frame loop runs at about 30 a second only while the music plays or something settles. Paused, only the clock
 * and the once a minute move remain.
 */
@SuppressLint("ViewConstructor")
final class MusicView extends FrameLayout {
    private final MusicPainter painter;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final boolean reduce;
    private final int style, barsMode, dimPct, barCount;
    private final boolean is24;
    private final FrameLayout back, shift;
    private Layer bg, card;
    /** The scene the bars and the line are drawn with: the old one until the old words have left. */
    private MusicPainter.Scene liveScene;
    private final LiveView live;
    private final ClockView clock;
    private MusicHub.Now now;
    private boolean started, ticking;

    private final float[] target, shown;
    private final MusicBars real = new MusicBars();
    private final MusicWave.Silence silence = new MusicWave.Silence();
    private boolean realTried;
    private float playMix;
    private long lastFrame, opened, hintAt = -1, startSlot;
    private int glitchN;
    private final double[] frac = new double[2];
    private final char[] timeChars = new char[ClockFmt.MAX_CHARS];
    private String clockText = "", at = "0:00", total = "";
    private long atSecond = -1, totalSecond = -1;
    private String hintText = MusicGate.HINT;

    MusicView(Context c, SharedPreferences prefs) {
        super(c);
        painter = new MusicPainter();
        reduce = prefs.getBoolean("reduce", false);
        style = MusicLook.clampStyle(prefs.getInt(MusicGate.P_STYLE, MusicLook.NEON));
        barsMode = MusicLook.clampBars(prefs.getInt(MusicGate.P_BARS, MusicLook.BARS_REAL));
        dimPct = DreamRules.clampDim(prefs.getInt("saverDim", DreamRules.DIM_DEFAULT));
        is24 = prefs.getBoolean("clock24", false);
        barCount = barsMode == MusicLook.BARS_OFF ? 0 : style == MusicLook.GLASS ? MusicLook.BARS_GLASS : MusicLook.BARS_NEON;
        target = new float[Math.max(1, barCount)];
        shown = new float[Math.max(1, barCount)];
        setBackgroundColor(0xFF000000);
        back = new FrameLayout(c);
        back.setClipChildren(false);
        addView(back);
        shift = new FrameLayout(c);
        shift.setClipChildren(false);
        addView(shift);
        live = new LiveView(c);
        shift.addView(live);
        clock = new ClockView(c);
        shift.addView(clock);
    }

    @Override public boolean hasOverlappingRendering() { return false; }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec), hh = MeasureSpec.getSize(hSpec);
        setMeasuredDimension(w, hh);
        int zw = Math.round(w * MusicLook.BG_ZOOM), zh = Math.round(hh * MusicLook.BG_ZOOM);
        back.measure(MeasureSpec.makeMeasureSpec(zw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(zh, MeasureSpec.EXACTLY));
        shift.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(hh, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int w = r - l, hh = b - t, zw = back.getMeasuredWidth(), zh = back.getMeasuredHeight();
        back.layout((w - zw) / 2, (hh - zh) / 2, (w - zw) / 2 + zw, (hh - zh) / 2 + zh);
        shift.layout(0, 0, w, hh);
    }

    /** The 1920 by 1080 design, centred in the view. */
    private void design(Canvas c, View v) {
        float u = Math.min(v.getWidth() / 1920f, v.getHeight() / 1080f);
        c.translate((v.getWidth() - 1920 * u) / 2, (v.getHeight() - 1080 * u) / 2);
        c.scale(u, u);
    }

    /** A background or a song layer with its own scene. */
    private final class Layer extends View {
        final MusicPainter.Scene scene;
        final boolean isBg;
        String song;
        int stamp;
        long born;

        Layer(MusicPainter.Scene s, boolean isBg) {
            super(MusicView.this.getContext());
            this.scene = s;
            this.isBg = isBg;
        }

        @Override public boolean hasOverlappingRendering() { return false; }

        @Override protected void onDraw(Canvas c) {
            if (isBg) { painter.background(c, scene, getWidth(), getHeight(), dimPct); return; }
            design(c, this);
            float sc = 0;
            if (scene.scrolls) sc = reduce ? -1 : MusicLook.scroll(SystemClock.uptimeMillis() - born, scene.titleW + MusicLook.SCROLL_GAP, MusicLook.SCROLL_PX_S / 1000f);
            painter.card(c, scene, style, sc);
        }
    }

    private final class LiveView extends View {
        LiveView(Context c) { super(c); }
        @Override public boolean hasOverlappingRendering() { return false; }
        @Override protected void onDraw(Canvas c) {
            MusicPainter.Scene k = liveScene;
            MusicHub.Now n = now;
            if (k == null || n == null) return;
            design(c, this);
            long t = SystemClock.uptimeMillis();
            float done = n.durMs > 0 ? n.position(t) / (float) n.durMs : -1;
            float ha = 0;
            if (hintAt >= 0) {
                long in = t - hintAt;
                if (in < MusicLook.HINT_MS) ha = Math.min(1f, in / (float) MusicLook.HINT_FADE_MS);
                else ha = 1f - (in - MusicLook.HINT_MS) / (float) MusicLook.HINT_FADE_MS;
            }
            float g = -1;
            if (!reduce && n.playing && style == MusicLook.NEON) {
                long since = t - opened - MusicLook.glitchAt(glitchN);
                if (since >= MusicLook.GLITCH_MS) glitchN++;
                else if (since >= 0) g = since / (float) MusicLook.GLITCH_MS;
            }
            painter.live(c, k, style, playMix, at, total, done, barCount > 0 ? shown : null, barCount, hintText, ha, g, glitchN + 1);
        }
    }

    private final class ClockView extends View {
        ClockView(Context c) { super(c); }
        @Override public boolean hasOverlappingRendering() { return false; }
        @Override protected void onDraw(Canvas c) {
            design(c, this);
            painter.clock(c, style, clockText);
        }
    }

    // ------------------------------------------------------------------ start, stop, what plays

    /** How many music screens exist now. */
    private static int screens;

    void start() {
        if (started) return;
        started = true;
        screens++;
        MusicHub.screenUp = true;
        DimHub dim = DimHub.peek();
        if (dim != null) dim.activity();   // an idle dim gives way: this screen sets its own dimness
        opened = lastFrame = SystemClock.uptimeMillis();
        startSlot = BurnIn.startSlot(System.currentTimeMillis());
        glitchN = 0;
        silence.reset();
        realTried = false;
        place(false);
        h.postDelayed(minute, BurnIn.PERIOD_MS);
        second.run();
        wake();
    }

    /** Frees the bitmaps and the Visualizer. The view is not used again. */
    void stop() {
        if (!started) return;
        started = false;
        MusicHub.screenUp = --screens > 0;
        ticking = false;
        h.removeCallbacksAndMessages(null);
        real.release();
        drop(bg);
        drop(card);
        bg = card = null;
        liveScene = null;
        for (int i = back.getChildCount() - 1; i >= 0; i--) drop((Layer) back.getChildAt(i));
        for (int i = shift.getChildCount() - 1; i >= 0; i--) if (shift.getChildAt(i) instanceof Layer) drop((Layer) shift.getChildAt(i));
        now = null;
    }

    private void drop(Layer l) {
        if (l == null) return;
        l.animate().cancel();
        if (l.getParent() instanceof android.view.ViewGroup) ((android.view.ViewGroup) l.getParent()).removeView(l);
        // a background layer and a song layer share one scene: the song layer frees it
        if (!l.isBg) l.scene.release();
    }

    /** What plays now. A new song or cover cross fades in, the same one only moves its progress and state. */
    void show(MusicHub.Now n) {
        if (!started || n == null) return;
        MusicHub.Now before = now;
        now = n;
        hintText = n.airplay ? MusicGate.HINT_AIRPLAY : n.phone ? MusicGate.HINT_PHONE : MusicGate.HINT;
        long dur = n.durMs / 1000;
        if (dur != totalSecond) { totalSecond = dur; total = dur > 0 ? AirMeta.clock((int) dur) : ""; }
        atSecond = -1;
        clockTimes();
        if (before == null) playMix = n.playing ? 1f : 0f;
        String song = n.song();
        if (card == null || !card.song.equals(song) || card.stamp != n.coverStamp) change(n, song);
        wake();
        live.invalidate();
    }

    private void change(MusicHub.Now n, String song) {
        MusicPainter.Scene s = painter.scene(n.cover, n.icon, n.title, n.artist, n.album, n.app, n.airplay, style);
        final Layer oldBg = bg, oldCard = card;
        Layer nb = new Layer(s, true), nc = new Layer(s, false);
        nc.song = song;
        nc.stamp = n.coverStamp;
        nc.born = SystemClock.uptimeMillis();
        bg = nb;
        card = nc;
        back.addView(nb);
        shift.addView(nc, shift.indexOfChild(live));
        if (oldCard == null) { liveScene = s; return; }   // the first one comes in with the whole screen
        long all = reduce ? MusicLook.REDUCE_MS : MusicLook.CHANGE_MS;
        long out = reduce ? all : (long) (all * MusicLook.OUT_SHARE), from = reduce ? 0 : (long) (all * MusicLook.IN_FROM);
        float slide = reduce ? 0 : MusicLook.CHANGE_SLIDE * Math.max(1, getHeight()) / 1080f;
        nb.setAlpha(0f);
        nb.animate().alpha(1f).setDuration(all).start();
        nc.setAlpha(0f);
        nc.setTranslationY(slide);
        nc.animate().alpha(1f).translationY(0f).setStartDelay(from).setDuration(all - from).start();
        oldCard.animate().cancel();
        oldCard.animate().alpha(0f).translationY(-slide).setStartDelay(0).setDuration(out).start();
        // the bars and the line take the new colours between the two
        live.animate().cancel();
        live.animate().alpha(0f).setDuration(out).withEndAction(() -> {
            liveScene = card == null ? null : card.scene;
            live.invalidate();
            live.animate().alpha(1f).setDuration(all - out).start();
        }).start();
        h.postDelayed(() -> { drop(oldBg); drop(oldCard); }, all + 80);
    }

    /** 2.54: the song on the screen plays on a phone. */
    boolean phone() { return now != null && now.phone; }

    /** A key that keeps the screen: MusicGate's play or pause, previous, next or volume. It also brings the hint up. */
    void act(int a) {
        MusicHub.Now n = now;
        if (n != null && n.demo && a == MusicGate.ACT_TOGGLE) {
            long t = SystemClock.uptimeMillis();
            n.posMs = n.position(t);
            n.posAt = t;
            n.playing = !n.playing;
        } else if (n == null || !n.demo || a == MusicGate.ACT_VOL_UP || a == MusicGate.ACT_VOL_DOWN) {
            MusicHub.get(getContext()).act(a);
        }
        hintAt = SystemClock.uptimeMillis();
        wake();
    }

    /** The made up song of PREVIEW MUSIC SCREEN, for when nothing plays. */
    static MusicHub.Now demo() {
        MusicHub.Now n = new MusicHub.Now();
        n.id = "demo";
        n.demo = true;
        n.title = "Neon Skyline";
        n.artist = "A made up song";
        n.album = "Visor preview";
        n.app = "Visor";
        n.durMs = 212000;
        n.posMs = 41000;
        n.posAt = SystemClock.uptimeMillis();
        n.playing = true;
        return n;
    }

    // ------------------------------------------------------------------ time and frames

    private void clockTimes() {
        MusicHub.Now n = now;
        if (n != null) {
            long p = n.position(SystemClock.uptimeMillis()) / 1000;
            if (p != atSecond) { atSecond = p; at = AirMeta.clock((int) p); }
        }
    }

    private final Runnable second = new Runnable() {
        @Override public void run() {
            if (!started) return;
            long wall = System.currentTimeMillis();
            long off = TimeZone.getDefault().getOffset(wall);
            int len = ClockFmt.format(timeChars, ClockFmt.hour(wall, off), ClockFmt.minute(wall, off), 0, is24, false);
            if (!same(timeChars, len, clockText)) {
                clockText = new String(timeChars, 0, len);
                clock.invalidate();
            }
            clockTimes();
            if (!ticking) live.invalidate();
            h.postDelayed(this, 1000 - wall % 1000 + 10);
        }
    };

    private static boolean same(char[] a, int len, String s) {
        if (s.length() != len) return false;
        for (int i = 0; i < len; i++) if (s.charAt(i) != a[i]) return false;
        return true;
    }

    /** Burn in: the layout's place for this minute. */
    private void place(boolean glide) {
        BurnIn.at(startSlot, SystemClock.uptimeMillis() - opened, false, frac);
        float u = Math.min(Ui.W / 1920f, Ui.H / 1080f);
        float x = (float) (frac[0] * 2 - 1) * MusicLook.SHIFT_X * u, y = (float) (frac[1] * 2 - 1) * MusicLook.SHIFT_Y * u;
        shift.animate().cancel();
        if (glide && !reduce) shift.animate().translationX(x).translationY(y).setDuration(MusicLook.SHIFT_MS).start();
        else { shift.setTranslationX(x); shift.setTranslationY(y); }
    }

    private final Runnable minute = new Runnable() {
        @Override public void run() {
            if (!started) return;
            place(true);
            h.postDelayed(this, BurnIn.PERIOD_MS);
        }
    };

    private void wake() {
        if (!started || ticking) return;
        ticking = true;
        lastFrame = SystemClock.uptimeMillis();
        h.post(frame);
    }

    private final Runnable frame = new Runnable() {
        @Override public void run() {
            if (!started) { ticking = false; return; }
            long t = SystemClock.uptimeMillis();
            float dt = Math.min(0.1f, Math.max(0, (t - lastFrame) / 1000f));
            lastFrame = t;
            MusicHub.Now n = now;
            boolean playing = n != null && n.playing;
            float to = playing ? 1f : 0f;
            float step = reduce ? 1f : dt * 1000f / MusicLook.STATE_MS;
            playMix = to > playMix ? Math.min(to, playMix + step) : Math.max(to, playMix - step);
            boolean moving = bars(t, playing);
            if (playing && !reduce && bg != null) {
                double s = (t - opened) / 1000.0;
                float u = Math.min(Ui.W / 1920f, Ui.H / 1080f);
                back.setTranslationX((float) Math.sin(s * 2 * Math.PI / MusicLook.DRIFT_PERIOD_X_S) * MusicLook.DRIFT_X * u);
                back.setTranslationY((float) Math.sin(s * 2 * Math.PI / MusicLook.DRIFT_PERIOD_Y_S) * MusicLook.DRIFT_Y * u);
            }
            if (playing && !reduce && card != null && card.scene.scrolls) card.invalidate();
            boolean hint = hintAt >= 0 && t - hintAt < MusicLook.HINT_MS + MusicLook.HINT_FADE_MS;
            boolean settling = playMix != to || moving || hint;
            live.invalidate();
            // under Reduce effects nothing but the progress moves while it plays, and the once a second tick draws that
            if (playing && (!reduce || real.isOpen()) || settling) h.postDelayed(this, MusicLook.FRAME_MS);
            else {
                ticking = false;
                if (!playing) real.release();
                if (!playing) realTried = false;
            }
        }
    };

    /** Moves the bars one frame. @return true while they have not settled */
    private boolean bars(long t, boolean playing) {
        if (barCount == 0) return false;
        boolean calm = barsMode == MusicLook.BARS_CALM;
        if (barsMode == MusicLook.BARS_REAL && playing) {
            if (!realTried) {
                realTried = true;
                silence.reset();
                real.open(getContext());
            }
            boolean heard = real.isOpen() && real.read(target, barCount);
            if (heard) MusicBars.say(getContext(), MusicBars.HEARD);
            if (!real.isOpen()) calm = true;
            else if (silence.calm(heard, true, t)) {
                calm = true;
                if (!silence.heardOnce()) MusicBars.say(getContext(), MusicBars.SILENT);
            }
        }
        if (!playing) {
            for (int i = 0; i < barCount; i++) target[i] = 0;
        } else if (calm) {
            MusicWave.calm(target, barCount, reduce ? 4.0 : (t - opened) / 1000.0);
        }
        if (reduce && calm) System.arraycopy(target, 0, shown, 0, barCount);
        else MusicWave.ease(shown, target, barCount, 0.033f);
        return !playing && !MusicWave.flat(shown, barCount);
    }
}
