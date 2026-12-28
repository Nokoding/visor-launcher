package com.nokoding.deck;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.ColorDrawable;
import android.media.AudioManager;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowManager;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.Locale;

/**
 * 2.52 CAST CHECK: decodes Deck's own test clips the way a cast would, flat out and at real speed, and saves what it
 * measured for the CAST CHECK screen in Setup. About 15 seconds. Back stops it, and so does anything that takes the
 * screen. The decoder is given back on every way out. Private build only. Docs: docs/miracast.md.
 */
public final class CastCheckActivity extends Activity implements SurfaceHolder.Callback {
    static final String PREF = "castCheck";
    private static final String[] CLIPS = { "castcheck/720p60.h264", "castcheck/1080p30.h264", "castcheck/1080p60.h264" };
    private static final long FLAT_NS = 1_500_000_000L, REAL_MOST_NS = 6_000_000_000L;
    private static final int REAL_SECONDS = 3, FLAT_MOST = 600;

    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile boolean stop;
    private Thread runner;
    private TextView status;
    private View bar;
    private boolean reduce, ran, leaving;
    private Surface surface;

    /** What one decoder run measured. */
    private static final class Run {
        double flat;
        int delayMs, late, of;
        String decoder = "", lowDelay = "";
    }

    @SuppressWarnings("deprecation")
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        reduce = getIntent().getBooleanExtra(AirControl.X_REDUCE, false);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.T.bg0));
        DisplayMetrics m = new DisplayMetrics();
        getWindowManager().getDefaultDisplay().getRealMetrics(m);
        int w = m.widthPixels, h = m.heightPixels;
        Ui.init(w, h);
        Ui.loadFonts(getAssets());

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER);
        col.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        TextView title = text("CAST CHECK", h * 0.05f, Ui.T.a);
        title.setTypeface(Ui.HEAD);
        col.addView(title, gap(w * 8 / 10, -2, 0));
        SurfaceView picture = new SurfaceView(this);
        picture.getHolder().addCallback(this);
        col.addView(picture, gap(h * 8 / 10, h * 45 / 100, h / 25));
        status = text("GETTING READY", h * 0.032f, Ui.T.text);
        col.addView(status, gap(w * 8 / 10, -2, h / 25));
        FrameLayout track = new FrameLayout(this);
        track.setBackgroundColor(Ui.T.panel);
        bar = new View(this);
        bar.setBackgroundColor(Ui.T.b);
        bar.setPivotX(0);
        bar.setScaleX(0);
        track.addView(bar, new FrameLayout.LayoutParams(-1, -1));
        col.addView(track, gap(w / 2, Math.max(4, h / 120), h / 40));
        col.addView(text("BACK STOPS", h * 0.022f, Ui.T.dim), gap(w * 8 / 10, -2, h / 30));
        setContentView(col);
        if (!reduce) {
            col.setAlpha(0);
            col.animate().alpha(1).setDuration(250).start();
        }
    }

    private TextView text(String s, float px, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        t.setTextColor(color);
        t.setTypeface(Ui.COND_B);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    private static LinearLayout.LayoutParams gap(int w, int h, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.topMargin = top;
        return p;
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        surface = holder.getSurface();
        // a moment for the click that opened this to die away before asking whether something plays
        main.postDelayed(begin, 800);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        // the decoder must let go of the surface before it dies
        halt();
        surface = null;
    }

    /** A cast that arrives needs the decoder. */
    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (runner == null || !runner.isAlive()) return;
            if (CastState.NOW.on) leave(RESULT_CANCELED);
            else main.postDelayed(this, 250);
        }
    };

    private final Runnable begin = () -> {
        if (ran || leaving || surface == null) return;
        ran = true;
        String no = busy();
        if (!no.isEmpty()) {
            status.setText(no);
            return;
        }
        final Surface to = surface;
        runner = new Thread(() -> check(to), "cast-check");
        runner.start();
        main.postDelayed(watch, 250);
    };

    private String busy() {
        if (CastState.NOW.on) return "NOT WHILE A CAST RUNS";
        AudioManager a = (AudioManager) getSystemService(AUDIO_SERVICE);
        return a != null && a.isMusicActive() ? "NOT WHILE MUSIC OR A VIDEO PLAYS" : "";
    }

    private void halt() {
        stop = true;
        main.removeCallbacks(begin);
        main.removeCallbacks(watch);
        Thread t = runner;
        if (t == null) return;
        try {
            t.join(1500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @SuppressWarnings("deprecation")
    private void leave(int result) {
        if (leaving) return;
        leaving = true;
        stop = true;
        setResult(result);
        finish();
        if (reduce) overridePendingTransition(0, 0);
        else overridePendingTransition(0, android.R.anim.fade_out);
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_BACK && k != KeyEvent.KEYCODE_BUTTON_B && k != KeyEvent.KEYCODE_ESCAPE) {
            return super.dispatchKeyEvent(e);
        }
        if (e.getAction() == KeyEvent.ACTION_UP) leave(RESULT_CANCELED);
        return true;
    }

    @Override
    protected void onStop() {
        super.onStop();
        halt();
        // Home, a cast or another app over the check: it ends, and starts again only when asked
        if (!isChangingConfigurations() && !leaving) leave(RESULT_CANCELED);
    }

    // ------------------------------------------------------------------ the check, on its own thread

    private void step(int number, String what, long ms) {
        main.post(() -> {
            status.setText(what);
            bar.animate().cancel();
            bar.setScaleX(number / 6f);
            if (!reduce) bar.animate().scaleX((number + 1) / 6f).setDuration(ms).setInterpolator(new LinearInterpolator()).start();
        });
    }

    private void check(Surface to) {
        Run[] runs = new Run[CLIPS.length];
        for (int mode = 0; mode < CLIPS.length && !stop; mode++) {
            Run r = runs[mode] = new Run();
            try {
                byte[] clip = read(CLIPS[mode]);
                int[] at = CastCheckClip.split(clip);
                step(mode * 2, "TESTING " + AirConfig.RES_NAMES[mode] + " FLAT OUT", FLAT_NS / 1_000_000);
                run(to, mode, clip, at, false, r);
                if (stop) break;
                step(mode * 2 + 1, "TESTING " + AirConfig.RES_NAMES[mode] + " AT REAL SPEED", REAL_SECONDS * 1000);
                run(to, mode, clip, at, true, r);
            } catch (Throwable t) {
                android.util.Log.w("DeckCastCheck", AirConfig.RES_NAMES[mode] + " would not run: " + t);
                r.flat = 0;
                r.of = 0;
            }
        }
        if (stop) return;
        main.post(() -> done(runs));
    }

    private byte[] read(String asset) throws IOException {
        try (InputStream in = getAssets().open(asset)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(300_000);
            byte[] b = new byte[16 * 1024];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return out.toByteArray();
        }
    }

    /** One decoder, set up as a cast sets it up. It is released however this ends. */
    private void run(Surface to, int mode, byte[] clip, int[] at, boolean real, Run r) throws Exception {
        String mime = MediaFormat.MIMETYPE_VIDEO_AVC;
        boolean hd = AirConfig.resHd(mode);
        int w = AirConfig.width(hd), h = AirConfig.height(hd), rate = CastCheckVerdict.RATE[mode];
        MediaCodec c = MediaCodec.createDecoderByType(mime);
        try {
            MediaFormat f = AirPlayVideo.format(mime, w, h, w, h);
            AirPlayVideo.quicken(c, f, mime);
            r.decoder = c.getName();
            r.lowDelay = lowDelay(c, mime);
            try {
                c.configure(f, to, null, 0);
            } catch (RuntimeException refused) {
                // as in a cast: without the low delay settings
                c.release();
                c = MediaCodec.createDecoderByType(mime);
                c.configure(AirPlayVideo.format(mime, w, h, w, h), to, null, 0);
                r.lowDelay = "IT REFUSED THE LOW DELAY SETTINGS";
            }
            c.start();
            if (real) realSpeed(c, clip, at, rate, r);
            else r.flat = flatOut(c, clip, at, rate);
        } finally {
            try {
                c.stop();
            } catch (RuntimeException broken) {
                // it never started, or has failed
            }
            c.release();
        }
    }

    private static String lowDelay(MediaCodec c, String mime) {
        if (Build.VERSION.SDK_INT >= 30 && c.getCodecInfo().getCapabilitiesForType(mime)
                .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)) return "HAS A LOW DELAY MODE";
        if (Build.VERSION.SDK_INT >= 31 && c.getSupportedVendorParameters().contains("vendor.low-latency.enable")) {
            return "HAS ITS MAKER'S LOW DELAY MODE";
        }
        return "NO LOW DELAY MODE";
    }

    private static boolean feed(MediaCodec c, byte[] clip, int[] at, int picture, long ptsUs, long waitUs) {
        int i = c.dequeueInputBuffer(waitUs);
        if (i < 0) return false;
        int k = picture % (at.length - 1);
        ByteBuffer in = c.getInputBuffer(i);
        in.clear();
        in.put(clip, at[k], at[k + 1] - at[k]);
        c.queueInputBuffer(i, 0, at[k + 1] - at[k], ptsUs, 0);
        return true;
    }

    /** Pictures a second with the decoder never waiting. Nothing is drawn, so the screen's rate does not cap it. */
    private double flatOut(MediaCodec c, byte[] clip, int[] at, int rate) {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long start = System.nanoTime(), first = 0, last = 0;
        int in = 0, out = 0;
        while (!stop && out < FLAT_MOST && System.nanoTime() - start < FLAT_NS + 500_000_000L) {
            if (first != 0 && last - first >= FLAT_NS) break;
            for (int i = 0; i < 16 && feed(c, clip, at, in, in * 1_000_000L / rate, 0); i++) in++;
            int o = c.dequeueOutputBuffer(info, 2000);
            if (o < 0) continue;
            c.releaseOutputBuffer(o, false);
            last = System.nanoTime();
            if (++out == CastCheckVerdict.WARM_UP) first = last;
        }
        return first == 0 || last == first ? 0 : (out - CastCheckVerdict.WARM_UP) * 1e9 / (last - first);
    }

    /** Pictures go in when a sender would send them, and each is timed on its way out. */
    private void realSpeed(MediaCodec c, byte[] clip, int[] at, int rate, Run r) {
        int n = REAL_SECONDS * rate, fed = 0, out = 0;
        long period = 1_000_000_000L / rate;
        long[] queued = new long[n], after = new long[n];
        java.util.Arrays.fill(after, Long.MIN_VALUE);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        long start = System.nanoTime(), delaySum = 0;
        boolean ended = false;
        while (!stop && out < n && System.nanoTime() - start < REAL_MOST_NS) {
            if (fed < n && System.nanoTime() >= start + fed * period) {
                long now = System.nanoTime();
                if (feed(c, clip, at, fed, fed * 1_000_000L / rate, 0)) queued[fed++] = now;
            } else if (fed == n && !ended) {
                // the end, so the last pictures are not kept back
                int i = c.dequeueInputBuffer(0);
                if (i >= 0) {
                    c.queueInputBuffer(i, 0, 0, n * 1_000_000L / rate, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    ended = true;
                }
            }
            int o = c.dequeueOutputBuffer(info, 1000);
            if (o < 0) continue;
            long now = System.nanoTime();
            boolean picture = info.size > 0;
            c.releaseOutputBuffer(o, picture);
            int k = (int) ((info.presentationTimeUs * rate + 500_000) / 1_000_000);
            if (picture && k >= 0 && k < fed && after[k] == Long.MIN_VALUE) {
                after[k] = now - (start + k * period);
                delaySum += now - queued[k];
                out++;
            }
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
        }
        r.delayMs = out == 0 ? 0 : (int) (delaySum / out / 1_000_000);
        r.of = n - CastCheckVerdict.WARM_UP;
        r.late = CastCheckVerdict.late(after, n, period);
    }

    // ------------------------------------------------------------------ the answer

    @SuppressWarnings("deprecation")
    private void done(Run[] runs) {
        if (leaving) return;
        Display d = getWindowManager().getDefaultDisplay();
        float refresh = d.getRefreshRate();
        int[] verdicts = new int[runs.length];
        String[] lines = new String[runs.length];
        String decoder = "", low = "";
        for (int i = 0; i < runs.length; i++) {
            Run r = runs[i];
            verdicts[i] = CastCheckVerdict.verdict(CastCheckVerdict.RATE[i], r.flat, r.late, r.of);
            lines[i] = CastCheckVerdict.modeLine(verdicts[i], r.flat, r.delayMs, r.late, r.of);
            if (!r.decoder.isEmpty()) {
                decoder = r.decoder;
                low = r.lowDelay;
            }
        }
        String tv = String.format(Locale.ROOT, "DECODER %s, %s, SCREEN %dX%d AT %.0f HZ", decoder.isEmpty() ? "NOT FOUND" : decoder,
                low, d.getMode().getPhysicalWidth(), d.getMode().getPhysicalHeight(), refresh);
        // one value on each line: CastCheck's screen in Setup reads them back by place
        String saved = CastCheckVerdict.best(verdicts, refresh) + "\n" + CastCheckVerdict.bestLine(verdicts, refresh) + "\n"
                + lines[0] + "\n" + lines[1] + "\n" + lines[2] + "\n" + tv.toUpperCase(Locale.ROOT) + "\n" + wifi();
        getSharedPreferences("deck", Context.MODE_PRIVATE).edit().putString(PREF, saved).apply();
        leave(RESULT_OK);
    }

    /** Band and link speed, where Android tells them to an app that only asks about the network's state. */
    @SuppressWarnings("deprecation")
    private String wifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc == null || !nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue;
                if (Build.VERSION.SDK_INT >= 29 && nc.getTransportInfo() instanceof WifiInfo) {
                    WifiInfo i = (WifiInfo) nc.getTransportInfo();
                    if (i.getFrequency() > 0) {
                        String band = i.getFrequency() > 5900 ? "6 GHZ" : i.getFrequency() > 4900 ? "5 GHZ" : "2.4 GHZ";
                        return band + (i.getLinkSpeed() > 0 ? ", LINK " + i.getLinkSpeed() + " MBIT" : "");
                    }
                }
                return "CONNECTED, ANDROID DOES NOT TELL VISOR THE BAND";
            }
        } catch (Throwable ignored) {
            // no answer is an answer
        }
        return "NOT ON WI-FI";
    }

    @Override
    protected void onDestroy() {
        halt();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
