package com.nokoding.deck;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.AudioManager;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.SystemClock;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;

/**
 * The AirPlay receiver. A foreground service in the ":cast" process (shared with Miracast): the native server (deck/native),
 * the announcement on the network, and the players. When AirPlay is off the service stops and its process
 * ends, so nothing runs. Declared only between the VISOR_NET markers of the manifest.
 *
 * Threads: the state below belongs to the main thread. The native callbacks arrive on the library's threads
 * and only post, except video and audio packets, which go straight to their players. The server is started,
 * reset and stopped on the "air-ctl" thread, never from a callback. Docs: docs/airplay.md.
 */
public final class AirPlayService extends MirrorSource implements AirNative.Callbacks, AirPlayHls.Host {
    private static final int NOTE_ID = 2440;
    private static final String CHANNEL = "deck_airplay";
    /** A mirror or audio stream sends a heartbeat every few seconds. */
    private static final long LOST_MS = 20_000;
    private static final int KEYS_MAX = 16;

    private HandlerThread ctlThread;
    private Handler ctl;

    // settings, from the start intent
    private String settingsKey = "";
    private boolean pinMode, debug;
    private String name = AirConfig.NAMES[0];

    // main thread state
    private int shownFor = AirSession.IDLE;
    /** 2.46: the code a sender is waiting on. It outlives the connections and the screen. */
    private final AirCode pending = new AirCode();

    private AirPlayVideo video;
    private AirPlayAudio audio;
    private AirPlayHls hls;
    private AirPlayNsd nsd;
    private volatile boolean smooth, withMirror;
    /** For report(), the mirror thread only. */
    private long reported, pictureAt, bytesIn, still;
    private int reports, pictures;
    private volatile double volumeNow;
    private volatile boolean audioLive;
    private volatile long heard;
    private boolean watching;
    private final LinkedHashSet<String> keys = new LinkedHashSet<>();
    private boolean serverUp;           // ctl thread

    @Override
    public void onCreate() {
        super.onCreate();
        ctlThread = new HandlerThread("air-ctl");
        ctlThread.start();
        ctl = new Handler(ctlThread.getLooper());
        hls = new AirPlayHls(this, this);
        audio = new AirPlayAudio((AudioManager) getSystemService(AUDIO_SERVICE), this);
        loadKeys();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.hasExtra(AirControl.X_EVENT)) {
            // 2.46: Deck's main process about the code. A plain start, so no notification is asked of it.
            String what = intent.getStringExtra(AirControl.X_EVENT);
            if (AirControl.EVENT_PICTURE.equals(what)) picture(intent);
            else event(what, intent.getIntExtra(AirControl.X_SERIAL, 0));
            if (settingsKey.isEmpty()) stopSelf(startId);
            return START_NOT_STICKY;
        }
        foreground(NOTE_ID, CHANNEL, "Visor AirPlay");
        if (intent == null || intent.getStringExtra(AirControl.X_ID) == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        final String newName = AirConfig.cleanName(intent.getStringExtra(AirControl.X_NAME));
        final boolean pin = intent.getBooleanExtra(AirControl.X_CODE, false);
        final boolean hd = intent.getBooleanExtra(AirControl.X_HD, false);
        final boolean sixty = intent.getBooleanExtra(AirControl.X_SIXTY, false);
        final boolean h265 = intent.getBooleanExtra(AirControl.X_H265, false);
        smooth = intent.getBooleanExtra(AirControl.X_SMOOTH, false);
        final int delay = intent.getIntExtra(AirControl.X_DELAY, AirConfig.DELAY_DEFAULT_MS);
        final boolean dbg = intent.getBooleanExtra(AirControl.X_DEBUG, false);
        final String id = intent.getStringExtra(AirControl.X_ID);
        reduce = intent.getBooleanExtra(AirControl.X_REDUCE, false);
        picture(intent);
        theme(intent.getIntArrayExtra(AirControl.X_COLORS));
        String key = newName + "|" + pin + "|" + hd + "|" + AirConfig.airFps(hd, sixty) + "|" + h265 + "|" + delay + "|" + dbg + "|" + id;
        if (key.equals(settingsKey)) {
            timing();
            return START_REDELIVER_INTENT;
        }
        if (!settingsKey.isEmpty()) endCode("the receiver restarted, so the code is withdrawn");
        settingsKey = key;
        name = newName;
        pinMode = pin;
        debug = dbg;
        endSession();
        if (video != null) video.destroy();
        video = new AirPlayVideo(AirConfig.width(hd), AirConfig.height(hd), this,
                (vw, vh) -> main.post(() -> shapeKnown(vw, vh)));
        timing();
        ctl.post(() -> startServer(newName, pin, hd, AirConfig.airFps(hd, sixty), h265, delay, dbg, AirConfig.hwAddress(id)));
        return START_REDELIVER_INTENT;
    }

    /** 2.52.1 PICTURE TIMING, for mirroring: SMOOTH holds the picture and its sound back by the same little bit. */
    private void timing() {
        AirPlayVideo v = video;
        if (v != null) v.smooth(smooth);
        audio.hold(smooth && withMirror ? CastPacer.HOLD_MS : 0);
    }

    /** 2.52.1: how a mirror runs, in the LOG every ten seconds of the first minute and then once a minute. Mirror thread. */
    private void report(int length) {
        long now = SystemClock.elapsedRealtime();
        if (now - pictureAt > 5000) { // a new mirror, or one that stood still
            reported = now;
            reports = pictures = 0;
            bytesIn = still = 0;
            AirPlayVideo v = video;
            if (v != null) v.delay();
        } else {
            still = Math.max(still, now - pictureAt);
        }
        pictureAt = now;
        pictures++;
        bytesIn += length;
        long ms = now - reported;
        if (ms < (reports < 6 ? 10_000 : 60_000)) return;
        AirPlayVideo v = video;
        int[] d = v == null ? new int[3] : v.delay();
        line(MiceReport.air(ms, pictures, d[2], bytesIn, still, d[0], d[1]) + MiceReport.paced(v == null ? null : v.paced()));
        reported = now;
        reports++;
        pictures = 0;
        bytesIn = still = 0;
    }

    // ------------------------------------------------------------------ the server (ctl thread)

    private void startServer(String serverName, boolean pin, boolean hd, int fps, boolean h265, int delayMs, boolean dbg, byte[] hw) {
        stopServer();
        try {
            status("STARTING");
            AirNative.load();
            int port = AirNative.start(this, serverName.getBytes(StandardCharsets.UTF_8), hw,
                    new File(getFilesDir(), "airplay-key").getPath(), pin, AirConfig.width(hd), AirConfig.height(hd),
                    fps, delayMs * 1000, h265, !hasDecoder("audio/alac"), dbg);
            if (port < 0) {
                status("COULD NOT START (CODE " + port + ")");
                line("the server could not start, code " + port);
                return;
            }
            serverUp = true;
            nsd = new AirPlayNsd(this, this);
            Map<String, String> raop = AirMeta.txt(AirNative.txt(false));
            StringBuilder hex = new StringBuilder();
            for (byte b : hw) hex.append(String.format(Locale.ROOT, "%02X", b & 255));
            nsd.register(hex + "@" + serverName, "_raop._tcp", port, raop);
            nsd.register(serverName, "_airplay._tcp", port, AirMeta.txt(AirNative.txt(true)));
            line("listening on port " + port + " as " + serverName + (pin ? ", code required" : ""));
            status("READY AS " + serverName);
        } catch (Throwable t) {
            status("COULD NOT START (" + t.getClass().getSimpleName() + ")");
            line("start failed: " + t);
        }
    }

    private void stopServer() {
        if (nsd != null) nsd.unregisterAll();
        nsd = null;
        if (serverUp) AirNative.stop();
        serverUp = false;
    }

    private static boolean hasDecoder(String mime) {
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (i.isEncoder()) continue;
            for (String t : i.getSupportedTypes()) if (t.equalsIgnoreCase(mime)) return true;
        }
        return false;
    }

    private void resetServer() {
        ctl.post(() -> {
            if (serverUp) AirNative.reset();
        });
    }

    // ------------------------------------------------------------------ the code (main thread)

    private final Runnable codeTimeout = () -> {
        if (pending.expire(SystemClock.elapsedRealtime())) {
            line("code timed out after 2 minutes");
            codeOver(pending.serial());
        }
    };

    /** A sender asked for a code. Every step goes into the AirPlay log, the digits never do. */
    private void askCode(String digits) {
        if (!pending.show(digits, "", SystemClock.elapsedRealtime())) return;
        line("code asked");
        hold(true);
        status("SHOWING THE CODE");
        main.removeCallbacks(codeTimeout);
        main.postDelayed(codeTimeout, AirCode.LIFE_MS + 20);
        sendCode();
    }

    private void sendCode() {
        long left = pending.leftMs(SystemClock.elapsedRealtime());
        if (left <= 0) return;
        toDeck(AirControl.WHAT_CODE, new Intent().putExtra(AirControl.X_DIGITS, pending.digits())
                .putExtra(AirControl.X_WHO, pending.who()).putExtra(AirControl.X_LEFT, left)
                .putExtra(AirControl.X_SERIAL, pending.serial()));
    }

    private void endCode(String why) {
        int serial = pending.serial();
        if (!pending.end()) return;
        line(why);
        codeOver(serial);
    }

    private void codeOver(int serial) {
        main.removeCallbacks(codeTimeout);
        toDeck(AirControl.WHAT_CODE_DONE, new Intent().putExtra(AirControl.X_SERIAL, serial));
        if (!session.busy()) {
            hold(false);
            status("READY AS " + name);
        }
    }

    private void event(String what, int serial) {
        if (AirControl.EVENT_ASK.equals(what)) {
            tellMusic(true);   // 2.49
            sendCode();
            if (MirrorSource.live != null) MirrorSource.live.tellCast(true);
            else toDeck(AirControl.WHAT_CAST, new Intent().putExtra(AirControl.X_BOTH, true));   // nothing is on
        } else if (AirControl.EVENT_END.equals(what)) {
            // 2.46: DISCONNECT in the control center, for whichever receiver has the screen
            MirrorSource on = MirrorSource.live;
            if (on != null) {
                on.line("disconnected from the control center");
                on.endSession();
            } else {
                toDeck(AirControl.WHAT_CAST, new Intent().putExtra(AirControl.X_BOTH, true));
            }
        } else if (AirControl.EVENT_HOLD.equals(what) || AirControl.EVENT_SHOW.equals(what)) {
            MirrorSource on = MirrorSource.live;
            if (on != null) on.screenWaits(AirControl.EVENT_HOLD.equals(what));
        } else if (CodeBoard.DISMISSED.equals(what)) {
            if (pending.end(serial)) {
                line("code dismissed");
                codeOver(serial);
            }
        } else if (serial == pending.serial() && pending.pending(SystemClock.elapsedRealtime())) {
            if (CodeBoard.SHOWN_HOME.equals(what)) line("code shown on Visor's home screen");
            else if (CodeBoard.SHOWN_CARD.equals(what)) line("code card shown over the app");
            else if (CodeBoard.NO_SERVICE.equals(what)) line("code not shown: the PS menu service is off and Visor is not in front. Open Visor to see it");
            else if (CodeBoard.NO_WINDOW.equals(what)) line("code not shown: the card window could not be added");
        }
    }

    // ------------------------------------------------------------------ status and log

    private void status(String text) {
        ctl.post(() -> writeStatus(AirControl.STATUS_FILE, text));
    }

    @Override
    public void line(String text) {
        android.util.Log.i("DeckAirPlay", text);
        append(ctl, text);
    }

    // ------------------------------------------------------------------ paired senders

    private void loadKeys() {
        for (String k : new String(readAll(new File(getFilesDir(), "airplay-clients.txt")), StandardCharsets.UTF_8).split("\n")) {
            if (!k.isEmpty()) keys.add(k);
        }
    }

    // ------------------------------------------------------------------ what is on screen (main thread)

    private final Runnable endTask = () -> {
        if (session.busy()) return;
        closeAll();
        releasePlayers();
        release();
        status("READY AS " + name);
    };

    /** Opens, redraws or (after a short grace) closes the screen to match the session. */
    private void update() {
        int s = session.screen();
        if (s == AirSession.IDLE) {
            main.removeCallbacks(endTask);
            main.postDelayed(endTask, AirSession.END_GRACE_MS);
            if (screen != null) screen.render();
            return;
        }
        main.removeCallbacks(endTask);
        if (!claim()) {
            line("Miracast is in use, so this AirPlay sender was turned away");
            endSession();
            return;
        }
        hold(true);
        main.removeCallbacks(musicTeller);
        main.post(musicTeller);
        String who = sender.isEmpty() ? "A SENDER" : sender;
        status(s == AirSession.MIRROR ? "MIRRORING FROM " + who : s == AirSession.VIDEO ? "PLAYING VIDEO FROM " + who
                : "PLAYING AUDIO FROM " + who);
        if (screen != null) screen.render();
        // opened once for each new kind of session: if the user pressed Home, do not keep coming back
        else if (s != shownFor) openScreen();
        shownFor = s;
    }

    private void closeAll() {
        closeScreen();
        shownFor = AirSession.IDLE;
    }

    private void releasePlayers() {
        if (video != null) video.stop();
        audio.stop();
        audioLive = false;
        hls.release();
        turning = false;
        hold(pending.pending(SystemClock.elapsedRealtime()));
        cover = null;
        meta = new AirMeta();
        sender = "";
        trackAt = trackLength = videoW = videoH = 0;
        trackPaused = false;
        watching = false;
        main.removeCallbacks(watch);
        tellMusic(false);
    }

    // ------------------------------------------------------------------ 2.49 the music screen in Deck's main process

    private String musicTold;
    private Bitmap musicCover;
    private int musicStamp;
    private byte[] musicImage;

    /** While this receiver has the screen: what Deck was told is checked twice a second. */
    private final Runnable musicTeller = new Runnable() {
        @Override public void run() {
            tellMusic(false);
            if (MirrorSource.live == AirPlayService.this) main.postDelayed(this, 500);
        }
    };

    /** Says what plays as sound, when it changed (all of it, with the cover, when Deck asked). */
    private void tellMusic(boolean asked) {
        boolean on = MirrorSource.live == this && session.screen() == AirSession.AUDIO;
        if (!on && musicTold == null && !asked) return;
        boolean newCover = cover != musicCover;
        if (newCover) {
            musicCover = cover;
            musicStamp = cover == null ? 0 : musicStamp + 1;
            musicImage = null;
            if (cover != null) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                cover.compress(Bitmap.CompressFormat.JPEG, 90, out);
                if (out.size() < 500_000) musicImage = out.toByteArray();
                else musicStamp = 0;
            }
        }
        String now = !on ? null : meta.title + "\n" + meta.artist + "\n" + meta.album + "\n" + musicStamp + " " + trackPaused + " "
                + trackLength + " " + trackAt + " " + trackAtTime;
        if (!asked && !newCover && (now == null ? musicTold == null : now.equals(musicTold))) return;
        boolean first = musicTold == null;
        musicTold = now;
        Intent i = new Intent().putExtra(AirControl.X_ON, on);
        if (on) {
            i.putExtra(AirControl.X_WHO, sender).putExtra(AirControl.X_TITLE, meta.title).putExtra(AirControl.X_ARTIST, meta.artist)
                    .putExtra(AirControl.X_ALBUM, meta.album).putExtra(AirControl.X_STAMP, musicStamp)
                    .putExtra(AirControl.X_POS, position() * 1000L).putExtra(AirControl.X_DUR, trackLength * 1000L)
                    .putExtra(AirControl.X_PLAYING, !trackPaused);
            if (newCover || asked || first) i.putExtra(AirControl.X_COVER, musicImage == null ? new byte[0] : musicImage);
        }
        toDeck(AirControl.WHAT_MUSIC, i);
    }

    /** Back on the remote, or the settings changed: drop the sender and put everything away. */
    @Override
    void endSession() {
        boolean was = session.busy();
        session.reset();
        main.removeCallbacks(endTask);
        closeAll();
        releasePlayers();
        release();
        if (was) {
            resetServer();
            status("READY AS " + name);
        }
    }

    /** A sender that walks out of Wi-Fi range says no goodbye: its heartbeat stops. */
    private final Runnable watch = new Runnable() {
        @Override
        public void run() {
            if (!watching) return;
            long quiet = SystemClock.elapsedRealtime() - heard;
            if (quiet >= LOST_MS) {
                line("the sender went quiet, ending the session");
                endSession();
            } else {
                main.postDelayed(this, LOST_MS - quiet);
            }
        }
    };

    @Override
    void surface(Surface s) {
        if (video != null) video.surface(s);
        hls.surface(s);
    }

    /** 2.48: AirPlay video is drawn by Android's player, which does not count its frames here. */
    @Override
    int frames() {
        AirPlayVideo v = video;
        return v == null || hls.active() ? -1 : v.shown();
    }

    /** OK on the remote during AirPlay video. */
    @Override
    void togglePlay() {
        if (hls.active()) hls.toggle();
    }

    @Override
    public void videoSizeKnown(int width, int height) {
        videoW = width;
        videoH = height;
        if (screen != null) screen.render();
    }

    @Override
    public void videoEnded(boolean failed) {
        main.post(() -> {
            hls.release();
            session.videoStopped();
            update();
        });
    }

    // ------------------------------------------------------------------ callbacks from the native side

    @Override
    public void onLog(int level, String message) {
        if ((level <= 4 || debug) && !message.contains("PIN =")) line(message);
    }

    @Override
    public void onConnect() {
        main.post(session::connected);
    }

    @Override
    public void onDisconnect() {
        main.post(() -> {
            session.disconnected();
            if (session.connections() == 0) {
                if (video != null) video.stop();
                audio.stop();
                audioLive = false;
                hls.release();
                watching = false;
                update();
            }
        });
    }

    @Override
    public void onClient(String client, String model) {
        line("connected: " + client + " (" + model + ")");
        main.post(() -> {
            sender = client;
            endCode("code accepted");
            update();
        });
    }

    @Override
    public void onPin(String pin) {
        main.post(() -> askCode(pin));
    }

    @Override
    public boolean isRegistered(String publicKey) {
        synchronized (keys) {
            return keys.contains(publicKey);
        }
    }

    @Override
    public void onRegister(String publicKey) {
        final StringBuilder all = new StringBuilder();
        synchronized (keys) {
            keys.remove(publicKey);
            keys.add(publicKey);
            while (keys.size() > KEYS_MAX) keys.remove(keys.iterator().next());
            for (String k : keys) all.append(k).append('\n');
        }
        ctl.post(() -> write(new File(getFilesDir(), "airplay-clients.txt"), all.toString().getBytes(StandardCharsets.UTF_8), false));
        main.post(() -> endCode("code accepted"));
    }

    @Override
    public void onFeedback() {
        heard = SystemClock.elapsedRealtime();
        if (watching) return;
        main.post(() -> {
            if (watching) return;
            watching = true;
            main.postDelayed(watch, LOST_MS);
        });
    }

    @Override
    public void onReset(int reason) {
        line(reason == 2 ? "that video source is not supported" : "lost the connection to the sender");
        main.post(this::endSession);
    }

    @Override
    public void onVideoReset(int kind) {
        main.post(() -> {
            if (kind == AirNative.RESET_NOHOLD) {
                endSession();
                return;
            }
            if (kind == AirNative.RESET_RTP_SHUTDOWN || kind == AirNative.RESET_RTP_TO_HLS) {
                if (video != null) video.stop();
                session.mirrorStopped();
            }
            if (kind == AirNative.RESET_HLS_SHUTDOWN || kind == AirNative.RESET_HLS_EOS) {
                hls.release();
                session.videoStopped();
            }
            if (kind != AirNative.RESET_ON_VIDEO_PLAY) update();
        });
    }

    @Override
    public void onVideoSize(boolean h265, int sourceWidth, int sourceHeight, int width, int height) {
        int w = sourceWidth > 0 ? sourceWidth : width, h = sourceHeight > 0 ? sourceHeight : height;
        if (video != null) video.size(w, h);
        main.post(() -> {
            // a second size in one session is a turn of the sender: no new session, no new screen
            session.mirrorStarted();
            sizeSaid(w, h);
            update();
        });
    }

    @Override
    public void onVideoBuffer(ByteBuffer buffer) {
        if (video != null) video.buffer(buffer);
    }

    @Override
    public void onVideo(int length, boolean h265, long ptsUs) {
        AirPlayVideo v = video;
        if (v != null) v.frame(length, h265, ptsUs);
        report(length);
    }

    @Override
    public void onVideoPause() {
    }

    @Override
    public void onVideoResume() {
    }

    @Override
    public void onVideoFlush() {
    }

    @Override
    public void onMirrorRunning(boolean running) {
        main.post(() -> {
            if (running) {
                session.mirrorStarted();
            } else {
                if (video != null) video.stop();
                session.mirrorStopped();
            }
            update();
        });
    }

    @Override
    public void onAudioBuffer(ByteBuffer buffer) {
        audio.buffer(buffer);
    }

    @Override
    public void onAudioFormat(int ct, int samplesPerFrame, boolean usingScreen, boolean isMedia) {
        line("audio type " + ct + (usingScreen ? " with a mirror" : ""));
        withMirror = usingScreen;
        timing();
    }

    @Override
    public void onAudio(int length, int ct, long aheadNs) {
        audio.packet(length, ct, aheadNs);
        if (audioLive) return;
        audioLive = true;
        main.post(() -> {
            trackPaused = false;
            trackAtTime = SystemClock.elapsedRealtime();
            session.audioArrived();
            update();
        });
    }

    @Override
    public void onAudioFlush() {
        audio.flush();
        audioLive = false;
        main.post(() -> {
            if (!trackPaused) trackAt = position();
            trackPaused = true;
            if (screen != null) screen.render();
        });
    }

    /** Where the song is now, in seconds. */
    @Override
    int position() {
        if (trackPaused) return trackAt;
        int p = trackAt + (int) ((SystemClock.elapsedRealtime() - trackAtTime) / 1000);
        return trackLength > 0 ? Math.min(p, trackLength) : p;
    }

    @Override
    public void onVolume(float db) {
        volumeNow = db;
        audio.volume(db);
    }

    @Override
    public double clientVolume() {
        return volumeNow;
    }

    @Override
    public void onMetadata(byte[] dmap) {
        AirMeta m = AirMeta.parse(dmap);
        if (m.isEmpty()) return;
        main.post(() -> {
            if (!m.title.equals(meta.title) || !m.artist.equals(meta.artist)) cover = null; // the next cover follows
            meta = m;
            if (screen != null) screen.render();
        });
    }

    @Override
    public void onCover(byte[] image) {
        Bitmap decoded = decode(image, 512);
        main.post(() -> {
            cover = decoded;
            if (screen != null) screen.render();
        });
    }

    /** The picture at no more than about max pixels a side: covers can be large and the box is small. */
    private static Bitmap decode(byte[] data, int max) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            o.inSampleSize = 1;
            while (o.outWidth / o.inSampleSize > max * 2 || o.outHeight / o.inSampleSize > max * 2) o.inSampleSize *= 2;
            o.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Throwable t) {
            return null;
        }
    }

    @Override
    public void onCoverStop() {
        // the sender tore the audio stream down
        main.post(() -> {
            audio.stop();
            audioLive = false;
            session.audioStopped();
            update();
        });
    }

    @Override
    public void onProgress(long start, long current, long end) {
        main.post(() -> {
            trackAt = AirMeta.seconds(start, current);
            trackLength = AirMeta.seconds(start, end);
            trackAtTime = SystemClock.elapsedRealtime();
            trackPaused = false;
            if (screen != null) screen.render();
        });
    }

    @Override
    public void onPlay(String url, float startSeconds) {
        line("video from the sender, starting at " + (int) startSeconds + " s");
        main.post(() -> {
            if (video != null) video.stop();
            videoW = videoH = 0;
            session.videoStarted();
            hls.play(this, url, startSeconds);
            update();
        });
    }

    @Override
    public void onSeek(float seconds) {
        main.post(() -> {
            if (hls.active()) hls.seek(seconds);
        });
    }

    @Override
    public void onRate(float rate) {
        main.post(() -> {
            if (hls.active()) hls.rate(rate);
        });
    }

    @Override
    public void onStop() {
        main.post(() -> {
            hls.release();
            session.videoStopped();
            update();
        });
    }

    // ------------------------------------------------------------------ the end

    @Override
    public void onDestroy() {
        endCode("receiver stopped, so the code is withdrawn");
        session.reset();
        main.removeCallbacksAndMessages(null);
        closeAll();
        releasePlayers();
        ctl.post(() -> {
            stopServer();
            if (video != null) video.destroy();
            writeStatus(AirControl.STATUS_FILE, "OFF");
        });
        ctlThread.quitSafely();
        // with both receivers off there is no process at all
        gone(main);
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
