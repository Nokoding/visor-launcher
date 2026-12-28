package com.nokoding.deck;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.View;

import java.io.File;
import java.io.InputStream;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * 2.55 SPOTIFY: the Android side of the tile. One SpotCore for the whole process (Deck's window and the overlay share it
 * and so share its pace), one of these per menu. Found by name (PageTile), kept by proguard-rules.pro. The public build
 * leaves every Spot file out. Not run on a TV.
 */
final class SpotTile extends PageTile {
    private static final int COVER_EDGE = 320;

    private static SpotCore core;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** The open menu, told when an answer arrived. */
    private static java.lang.ref.WeakReference<SpotTile> live = new java.lang.ref.WeakReference<>(null);

    static synchronized SpotCore core(Context c) {
        if (core == null) {
            Context app = c.getApplicationContext();
            ThreadPoolExecutor one = new ThreadPoolExecutor(1, 1, 20, TimeUnit.SECONDS, new LinkedBlockingQueue<Runnable>(), r -> {
                Thread t = new Thread(r, "deck-spot");
                t.setDaemon(true);
                return t;
            });
            one.allowCoreThreadTimeOut(true);
            core = new SpotCore(new SpotStore(new File(app.getNoBackupFilesDir(), "spot.sign")), new SpotWire.Http(SpotWire.SPOTIFY), one,
                    SystemClock::elapsedRealtime, new SpotCore.Host() {
                        @Override public void changed() { MAIN.post(() -> {
                            SpotTile t = live.get();
                            if (t != null) t.redraw();
                        }); }
                        @Override public void later(Runnable r, long ms) { MAIN.postDelayed(r, Math.max(1, ms)); }
                        @Override public Object decode(byte[] picture) { return picture(picture); }
                    });
        }
        return core;
    }

    /** Decoded with bounds: the size is read first and a big picture is sampled down. */
    private static Bitmap picture(byte[] data) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (o.outWidth <= 0 || o.outHeight <= 0 || o.outWidth > 4096 || o.outHeight > 4096) return null;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / sample > COVER_EDGE * 2) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            o.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Throwable tooBig) {
            return null;
        }
    }

    private final Context ctx;
    private final SpotCore spot;
    private final SpotOpen opening = new SpotOpen();
    private final SpotNav nav = new SpotNav();
    private final SpotTvHost tv;
    private int tvWas;
    private final SpotArt art;
    private final PowerManager power;
    private View menu;
    private boolean shown, effects = true;
    private SpotFace face;
    private long faceAt;

    SpotTile(Context c) {
        ctx = c.getApplicationContext();
        spot = core(ctx);
        tv = SpotTvHost.get(ctx);
        power = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        Bitmap logo = null;
        try (InputStream in = ctx.getAssets().open("spotify/logo-white.png")) {
            logo = BitmapFactory.decodeStream(in);
        } catch (Throwable none) {
            // no file, the name is written as text
        }
        art = new SpotArt(Ui.u, Ui.COND_B, Ui.MONO, Ui.MONO_B, logo);
    }

    @Override boolean signedIn() { return spot.signedIn(); }

    @Override void signOut() { spot.signOut(); }

    @Override boolean wanted() { return ctx.getSharedPreferences("deck", Context.MODE_PRIVATE).getBoolean(PREF, true); }

    private int turned;

    @Override boolean holding() { return nav.grab.holding(); }

    @Override int takeTurn() {
        int t = turned;
        turned = 0;
        return t;
    }

    @Override String name() { return SpotFace.NAME; }

    @Override String help() {
        return "Shows what Spotify plays on your computer, phone or any other device. OK is play or pause, Down goes to the controls. Signed out, OK asks your phone.";
    }

    @Override void attach(View v) { menu = v; }

    /** PLAY ON THIS TV changed: the open menu draws it. */
    static void changedElsewhere() {
        SpotTile t = live.get();
        if (t != null) t.redraw();
    }

    private void redraw() {
        face = null;
        if (menu != null) menu.invalidate();
    }

    private int askShown;
    private String phoneId;

    /** Twice a second while on screen: ask when it is time, and move the progress line. */
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!shown || menu == null) return;
            if (power == null || power.isInteractive()) {
                spot.tick();
                int ask = KnockServe.get().state(phoneId);
                if (ask != askShown) {   // the words change as time passes, open or closed
                    askShown = ask;
                    menu.invalidate();
                }
                SpotFace before = face;
                face = null;
                // closed, only a changed answer moves anything, and that redraws by itself
                if (opening.focused() || before == null) menu.invalidate();
            }
            menu.postDelayed(this, 500);
        }
    };

    @Override void shown(boolean on) {
        if (on == shown) return;
        shown = on;
        if (on) {
            live = new java.lang.ref.WeakReference<>(this);
            spot.visible(true);
            tv.machine.arrived();
            face = null;
            if (menu != null) menu.post(tick);
        } else {
            if (menu != null) menu.removeCallbacks(tick);
            nav.reset();
            face = null;
            // the other window's menu may be up already
            if (live.get() == this) {
                live.clear();
                spot.visible(false);
            }
        }
    }

    @Override void focus(boolean on, boolean effects) {
        this.effects = effects;
        long now = SystemClock.uptimeMillis();
        boolean was = opening.focused();
        opening.focus(on, now, effects);
        if (was && !on) nav.reset();
        spot.open(on && opening.value(now) > 0f);
    }

    @Override float open() { return opening.value(SystemClock.uptimeMillis()); }

    @Override float bottom(RectF row) {
        float e = open(), full = Math.max(row.height(), SpotArt.OPEN_H * Ui.u);
        return row.top + row.height() + (full - row.height()) * e;
    }

    private SpotFace face() {
        long now = SystemClock.elapsedRealtime();
        if (face == null || now - faceAt >= 250) {
            SpotCore.View v = spot.view();
            KnockServe knock = KnockServe.get();
            if (v.signedIn) knock.done();
            PairBook.Device target = v.signedIn ? null : target();
            phoneId = target == null ? null : target.id;
            if (!v.signedIn) tv.machine.reset();
            face = SpotFace.of(v, now, knock.state(phoneId), knock.phone(), knock.version(phoneId))
                    .tv(tv.machine, tv.boxNames(), tv.app() == SpotTv.ON);
            // a new page starts at its first row
            if (face.tvState != tvWas) {
                tvWas = face.tvState;
                nav.row = 0;
                nav.top = 0;
            }
            faceAt = now;
            // a volume that can no longer be changed lets go by itself
            if (!face.whyVolume.isEmpty()) nav.grab.reset();
        }
        return face;
    }

    @Override void draw(Canvas c, RectF row, int glass, int glassEdge, boolean effects, boolean remote, float alpha) {
        long now = SystemClock.uptimeMillis();
        art.draw(c, row, opening.value(now), SpotArt.OPEN_H * Ui.u, face(), opening.focused(), nav, remote, glass, glassEdge, now, effects, alpha);
        if (menu == null) return;
        if (opening.running(now)) menu.postInvalidateOnAnimation();
        else if (art.moving()) menu.postInvalidateDelayed(33);
    }

    private int devices() { return face().rows(); }

    @Override boolean move(int dx, int dy) {
        SpotFace f = face();
        int what = nav.move(dx, dy, devices(), f.controls);
        if (what == SpotNav.LEAVE) return false;
        if (what == SpotNav.TURN) {
            turned = nav.turn;
            spot.volume(nav.turn * 5);
        }
        if (dy > 0) opening.hurry(SystemClock.uptimeMillis());
        redraw();
        return what == SpotNav.MOVED || what == SpotNav.TURN;
    }

    @Override boolean ok() {
        SpotFace f = face();
        if (!f.controls) {
            ringPhone();
            return true;
        }
        if (nav.list && f.tvState != SpotTv.IDLE) {
            tv.machine.ok(nav.row);
            redraw();
            return true;
        }
        switch (nav.ok(devices(), f.whyVolume.isEmpty())) {
            case SpotNav.TOGGLE:
                if (!f.whyPlay.isEmpty()) return false;
                spot.toggle();
                break;
            case SpotNav.SKIP_PREV:
                if (!f.whyPrev.isEmpty()) return false;
                spot.skip(false);
                break;
            case SpotNav.SKIP_NEXT:
                if (!f.whyNext.isEmpty()) return false;
                spot.skip(true);
                break;
            case SpotNav.GRAB:
            case SpotNav.RELEASE:
                break;
            case SpotNav.LIST:
                opening.hurry(SystemClock.uptimeMillis());
                spot.askDevices();
                break;
            case SpotNav.PICK: {
                if (nav.row == 0) {
                    // the first row is this TV; the page stays to show how it goes
                    if (f.mine != null && f.mine.restricted) return false;
                    if (f.mine != null && f.mine.active) nav.back(); else tv.machine.press();
                    break;
                }
                SpotModel.Device d = f.others.get(nav.row - 1);
                if (d.restricted) return false;
                if (!d.active) spot.moveTo(d.id);
                nav.back();
                break;
            }
            default:
                return false;
        }
        redraw();
        return true;
    }

    /** The phone heard from most recently. */
    private PairBook.Device target() {
        PairBook.Device best = null;
        boolean bestKnown = false;
        KnockServe knock = KnockServe.get();
        for (PairBook.Device d : NoteHub.get(ctx).devices()) {
            boolean known = knock.known(d.id);
            if (best == null || (known && !bestKnown) || (known == bestKnown && Math.max(d.lastSeen, d.pairedAt) > Math.max(best.lastSeen, best.pairedAt))) {
                best = d;
                bestKnown = known;
            }
        }
        return best;
    }

    /** OK while signed out: knock at it. Each OK starts over. */
    private void ringPhone() {
        PairBook.Device best = target();
        boolean on = ctx.getSharedPreferences("deck", Context.MODE_PRIVATE).getBoolean(NoteHub.P_LINK, false);
        KnockServe.get().press(on, best == null ? null : best.id, best == null ? "" : best.name);
        redraw();
    }

    @Override boolean back() {
        if (nav.list && tv.machine.cancel()) {
            redraw();
            return true;
        }
        if (!nav.back()) return false;
        redraw();
        return true;
    }

    @Override boolean inside() { return nav.inside(); }

    @Override boolean point(float x, float y, RectF row) {
        float e = open();
        if (x < row.left || x > row.right || y < row.top || y > bottom(row)) return false;
        if (e < 0.99f) return true;
        float u = Ui.u, dy = (y - row.top) / u, dx = (x - row.left) / u;
        if (nav.list) {
            int i = nav.top + (int) Math.floor((dy - 56) / 48);
            if (dy >= 56 && i < Math.min(devices(), nav.top + SpotNav.ROWS)) nav.row = i;
        } else {
            int to = SpotNav.TILE;
            float w = row.width() / u - SpotArt.TEXT_X - SpotArt.TEXT_END;
            if (face().controls && dy >= 190 && dy <= 240) {
                for (int at : SpotNav.ORDER) {
                    float from = SpotArt.TEXT_X + SpotNav.left(at, w), till = SpotArt.TEXT_X + SpotNav.right(at, w);
                    if (dx >= from && dx <= till) to = at;
                }
            }
            // pointing somewhere else lets go of the volume
            if (nav.grab.holding() && to == SpotNav.TILE) to = nav.at;
            if (to != nav.at) nav.grab.reset();
            nav.at = to;
        }
        redraw();
        return true;
    }
}
