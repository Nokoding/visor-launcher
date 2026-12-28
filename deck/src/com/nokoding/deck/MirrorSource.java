package com.nokoding.deck;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Surface;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * What the two receivers in the ":cast" process share: the state MirrorActivity and AirPlayCard draw, the one turn
 * at the screen, the foreground notification, the locks and the log. The fields belong to the main thread.
 */
abstract class MirrorSource extends Service implements AirPlayVideo.Log {
    private static final int LOG_MAX = 48 * 1024;
    static final CastTurn TURN = new CastTurn();
    /** The receiver that has the screen now, for MirrorActivity. Main thread. */
    static MirrorSource live;
    /** How many receiver services exist: the process only ends with the last. Main thread. */
    private static int alive;

    final Handler main = new Handler(Looper.getMainLooper());
    final AirSession session = new AirSession();
    MirrorActivity screen;
    boolean reduce;
    String sender = "";
    AirMeta meta = new AirMeta();
    Bitmap cover;
    int trackAt, trackLength;
    long trackAtTime;
    boolean trackPaused;
    int videoW, videoH;
    /**
     * 2.46: PICTURE FIT and OVERSCAN, the same for both receivers, and whether the picture is between two shapes
     * (the screen goes black for it).
     */
    static int pictureFit = AirMath.FIT;
    static int over = AirMath.OVER_NORMAL, overW = AirMath.OVER_NORMAL, overH = AirMath.OVER_NORMAL;
    boolean turning;
    /** 2.48: look at the picture for movement (UNDIM ON MOVEMENT and IDLE DIM TIME, told by Deck). */
    static boolean look;
    private long movedTold = -LookPlan.TELL_EVERY_MS;
    /** MirrorActivity is what the user sees. */
    static boolean screenFront;
    /** What Deck was last told about this receiver's session, or null when it was told nothing is on. */
    private String told;
    private int nextW, nextH;
    /** If the decoder never says its new shape, the sender's word is taken after this. */
    private static final long TURN_MAX_MS = 1500;
    private final Runnable turnAnyway = () -> shapeKnown(nextW, nextH);

    private PowerManager.WakeLock cpu;
    private WifiManager.WifiLock wifi;

    abstract void surface(Surface s);

    /** Back on the remote: drop the sender and put everything away. */
    abstract void endSession();

    /** 2.48: frames the decoder has put on screen, or -1 when they are not counted. */
    int frames() {
        return -1;
    }

    /** OK on the remote. */
    void togglePlay() {
    }

    /** Where the song is now, in seconds. */
    int position() {
        return trackAt;
    }

    /** The picture settings of a start intent, applied to what is on screen now. */
    final void picture(Intent intent) {
        look = intent.getBooleanExtra(AirControl.X_LOOK, false);
        pictureFit = AirMath.clampFit(intent.getIntExtra(AirControl.X_FIT, AirMath.FIT));
        int[] o = intent.getIntArrayExtra(AirControl.X_OVER);
        if (o != null && o.length == 3) {
            over = AirMath.clampOver(o[0]);
            overW = AirMath.clampOver(o[1]);
            overH = AirMath.clampOver(o[2]);
        }
        if (live != null && live.screen != null) live.screen.render();
        else if (screen != null) screen.render();
    }

    /** 2.48: the picture moved. Deck is told at most once a second. */
    final void moved() {
        long now = android.os.SystemClock.uptimeMillis();
        if (!LookPlan.tell(true, now, movedTold)) return;
        movedTold = now;
        toDeck(AirControl.WHAT_MOTION, new Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
    }

    /** Tells Deck's main process who is connected, when that changed (or always, when Deck asked). */
    final void tellCast(boolean asked) {
        // once told, it stays on through the short grace in which a sender reconnects: release() is the end
        boolean on = live == this && (session.busy() || told != null);
        boolean mira = this instanceof MiceService;
        String now = on ? sender + "|" + videoW + "|" + videoH + "|" + screenFront : null;
        if (!asked && (now == null ? told == null : now.equals(told))) return;
        told = now;
        toDeck(AirControl.WHAT_CAST, new Intent().putExtra(AirControl.X_ON, on).putExtra(AirControl.X_MIRA, mira)
                .putExtra(AirControl.X_WHO, sender).putExtra(AirControl.X_W, videoW).putExtra(AirControl.X_H, videoH)
                .putExtra(AirControl.X_FRONT, screenFront));
    }

    /** While this receiver has the screen: names, sizes and ends are noticed within half a second. */
    private final Runnable teller = new Runnable() {
        @Override public void run() {
            tellCast(false);
            if (live == MirrorSource.this) main.postDelayed(this, 500);
        }
    };

    /**
     * The sender said how large its mirrored picture is. The first time that is the shape. A new shape (the sender
     * was turned) waits for the decoder, so the old frames are never stretched into it.
     */
    final void sizeSaid(int w, int h) {
        if (w <= 0 || h <= 0) return;
        if (screen == null || !AirMath.reshaped(videoW, videoH, w, h)) {
            if (turning) main.removeCallbacks(turnAnyway);
            turning = false;
            videoW = w;
            videoH = h;
        } else {
            turning = true;
            nextW = w;
            nextH = h;
            main.removeCallbacks(turnAnyway);
            main.postDelayed(turnAnyway, TURN_MAX_MS);
        }
        if (screen != null) screen.render();
    }

    /** The decoder's own output shape: it changes together with the frames. */
    final void shapeKnown(int w, int h) {
        if (w <= 0 || h <= 0 || session.screen() == AirSession.VIDEO) return;   // AirPlay video has its own size
        main.removeCallbacks(turnAnyway);
        turning = false;
        videoW = w;
        videoH = h;
        if (screen != null) screen.render();
    }

    /** Where the picture goes on a screen of this size. AirPlay video is always fitted whole. */
    final int[] place(int screenW, int screenH) {
        return AirMath.place(videoW, videoH, screenW, screenH, session.screen() == AirSession.MIRROR ? pictureFit : AirMath.FIT,
                over, overW, overH);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        alive++;
    }

    /** True when this receiver may use the screen and sound. */
    final boolean claim() {
        boolean had = TURN.holder() == this;
        if (!TURN.claim(this)) return false;
        live = this;
        if (!had) MiceService.hush(true);
        main.removeCallbacks(teller);
        main.post(teller);
        return true;
    }

    final void release() {
        boolean had = TURN.holder() == this;
        TURN.release(this);
        if (had) MiceService.hush(false);
        if (live == this) live = null;
        main.removeCallbacks(teller);
        tellCast(false);
    }

    /** The end of onDestroy: with no receiver left, the process goes too. */
    final void gone(Handler last) {
        release();
        alive--;
        last.postDelayed(() -> {
            if (alive == 0) android.os.Process.killProcess(android.os.Process.myPid());
        }, 1000);
    }

    final void theme(int[] c) {
        if (c == null || c.length != 7) return;
        Ui.T = new Ui.Theme("CAST", c[0], c[1], c[2], c[3], c[4], c[5], c[6]);
    }

    final void foreground(int id, String channel, String title) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        NotificationChannel ch = new NotificationChannel(channel, title, NotificationManager.IMPORTANCE_MIN);
        ch.setShowBadge(false);
        ch.setSound(null, null);
        nm.createNotificationChannel(ch);
        Notification n = new Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.ic_deck)
                .setContentTitle(title)
                .setContentText("Ready to receive")
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
        if (Build.VERSION.SDK_INT >= 34) startForeground(id, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(id, n);
    }

    /**
     * Android drops an activity start from the background without an error, so Deck's main process is asked at
     * once: there the PS menu service may start it over any app (2.46; before, this waited 1.5 s first).
     */
    final void openScreen() {
        screenHeld = false;
        toDeck(AirControl.WHAT_OPEN, new Intent());
        main.postDelayed(() -> {
            if (screen != null || !session.busy() || screenHeld) return;
            line("the screen did not open. Over other apps it needs the PS menu service to be on");
            try {
                startActivity(new Intent(this, MirrorActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Throwable t) {
                line("could not open the screen: " + t.getClass().getSimpleName());
            }
        }, 1500);
    }

    /** A message to Deck's main process. It names the receiving class, so nothing outside Deck can get it. */
    final void toDeck(String what, Intent extras) {
        try {
            sendBroadcast(extras.setClassName(this, AirControl.BRIDGE).putExtra(AirControl.X_WHAT, what));
        } catch (Throwable t) {
            line("could not reach Visor: " + t.getClass().getSimpleName());
        }
    }

    private boolean screenHeld;

    /** 2.47: Deck's control center is open in its own window: wait with the screen, the sound plays on. */
    final void screenWaits(boolean wait) {
        if (wait) {
            screenHeld = true;
        } else if (screenHeld) {
            screenHeld = false;
            if (screen == null && session.busy()) openScreen();
        }
    }

    final void closeScreen() {
        if (screen != null) screen.close();
        screen = null;
    }

    @SuppressWarnings("deprecation")
    final void hold(boolean on) {
        if (on) {
            if (cpu != null) return;
            cpu = ((PowerManager) getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "deck:cast");
            cpu.acquire(4 * 60 * 60 * 1000L);
            WifiManager w = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            if (w != null) {
                wifi = w.createWifiLock(Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                        : WifiManager.WIFI_MODE_FULL_HIGH_PERF, "deck:cast");
                wifi.acquire();
            }
        } else {
            if (cpu != null && cpu.isHeld()) cpu.release();
            if (wifi != null && wifi.isHeld()) wifi.release();
            cpu = null;
            wifi = null;
        }
    }

    final void writeStatus(String file, String text) {
        write(new File(getFilesDir(), file), text.getBytes(StandardCharsets.UTF_8), false);
    }

    /** One line in the casting log, which both receivers share. */
    final void append(Handler writer, String text) {
        final String stamped = new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(new Date()) + " " + text + "\n";
        writer.post(() -> {
            synchronized (MirrorSource.class) {
                File f = new File(getFilesDir(), AirControl.LOG_FILE);
                if (f.length() > LOG_MAX) {
                    byte[] all = readAll(f);
                    int from = all.length / 2;
                    while (from < all.length && all[from - 1] != '\n') from++;
                    write(f, java.util.Arrays.copyOfRange(all, from, all.length), false);
                }
                write(f, stamped.getBytes(StandardCharsets.UTF_8), true);
            }
        });
    }

    static void write(File f, byte[] data, boolean append) {
        try (FileOutputStream out = new FileOutputStream(f, append)) {
            out.write(data);
        } catch (Exception ignored) {
            // a full disk must not end the session
        }
    }

    static byte[] readAll(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), 1 << 20)];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            return java.util.Arrays.copyOf(b, n);
        } catch (Exception e) {
            return new byte[0];
        }
    }
}
